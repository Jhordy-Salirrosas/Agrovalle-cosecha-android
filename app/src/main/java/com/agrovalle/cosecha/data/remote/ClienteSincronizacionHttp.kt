package com.agrovalle.cosecha.data.remote

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Resultado de intentar enviar un registro de `cola_sincronizacion` al servidor remoto.
 */
data class RespuestaEnvioSincronizacion(
    val codigoHttp: Int,
    val exitoso: Boolean,
    val resultado: String,
    val detalle: String
)

/**
 * Contrato de envío HTTP/JSON para desacoplar la red del Worker y facilitar pruebas unitarias.
 */
interface ClienteSincronizacion {
    suspend fun enviarRegistro(
        endpointUrl: String,
        tokenJwt: String?,
        tipoEntidad: String,
        payloadJson: String
    ): RespuestaEnvioSincronizacion
}

/**
 * Configuración local del endpoint de sincronización (sin credenciales ni tokens reales en código).
 */
object ConfiguracionSincronizacion {
    private const val PREFS_NOMBRE = "agrovalle_config_sync"
    private const val CLAVE_ENDPOINT = "endpoint_sincronizacion"
    private const val CLAVE_TOKEN_JWT = "token_jwt_sesion"

    /** Endpoint base configurable por entorno; no contiene credenciales reales. */
    const val ENDPOINT_POR_DEFECTO = "https://api.agrovalle.local/v1/cosecha/sincronizacion"

    fun obtenerEndpoint(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NOMBRE, Context.MODE_PRIVATE)
        return prefs.getString(CLAVE_ENDPOINT, ENDPOINT_POR_DEFECTO)
            ?.trim()
            .orEmpty()
            .ifBlank { ENDPOINT_POR_DEFECTO }
    }

    fun guardarEndpoint(context: Context, endpointUrl: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NOMBRE, Context.MODE_PRIVATE)
        prefs.edit().putString(CLAVE_ENDPOINT, endpointUrl.trim()).apply()
    }

    fun obtenerTokenSesion(context: Context): String? {
        return com.agrovalle.cosecha.data.local.AlmacenTokenJwtSeguro(context).obtenerToken()
    }

    fun guardarTokenSesion(context: Context, tokenJwt: String?) {
        val almacen = com.agrovalle.cosecha.data.local.AlmacenTokenJwtSeguro(context)
        if (tokenJwt.isNullOrBlank()) {
            almacen.limpiarToken()
        } else {
            almacen.guardarToken(tokenJwt)
        }
    }
}

/**
 * Implementación HTTP estándar usando [HttpURLConnection] (JSON + Bearer opcional).
 */
class ClienteSincronizacionHttp(
    private val timeoutConexionMs: Int = 10_000,
    private val timeoutLecturaMs: Int = 15_000
) : ClienteSincronizacion {

    override suspend fun enviarRegistro(
        endpointUrl: String,
        tokenJwt: String?,
        tipoEntidad: String,
        payloadJson: String
    ): RespuestaEnvioSincronizacion = withContext(Dispatchers.IO) {
        if (endpointUrl.isBlank()) {
            return@withContext RespuestaEnvioSincronizacion(
                codigoHttp = 0,
                exitoso = false,
                resultado = RESULTADO_ERROR_RED,
                detalle = "Endpoint de sincronización no configurado"
            )
        }

        val validacion = ContratoSincronizacionErp.validarPayload(tipoEntidad, payloadJson)
        if (validacion is ResultadoValidacionContrato.Invalido) {
            return@withContext RespuestaEnvioSincronizacion(
                codigoHttp = 0,
                exitoso = false,
                resultado = RESULTADO_ERROR_CONTRATO,
                detalle = validacion.mensajeResumen
            )
        }

        var conexion: HttpURLConnection? = null
        try {
            val url = URL(endpointUrl)
            conexion = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutConexionMs
                readTimeout = timeoutLecturaMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty(ContratoSincronizacionErp.CABECERA_TIPO_ENTIDAD, tipoEntidad)
                setRequestProperty(
                    ContratoSincronizacionErp.CABECERA_VERSION_CONTRATO,
                    ContratoSincronizacionErp.VERSION_CONTRATO
                )
                if (!tokenJwt.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $tokenJwt")
                }
            }

            val cuerpo = ContratoSincronizacionErp.construirSobreEnvio(tipoEntidad, payloadJson)
            conexion.outputStream.use { salida ->
                salida.write(cuerpo.toByteArray(Charsets.UTF_8))
                salida.flush()
            }

            val codigo = conexion.responseCode
            val mensaje = conexion.responseMessage.orEmpty().ifBlank { "HTTP $codigo" }
            val retryAfter = conexion.getHeaderField("Retry-After")?.trim()
            when {
                codigo in 200..299 -> RespuestaEnvioSincronizacion(
                    codigoHttp = codigo,
                    exitoso = true,
                    resultado = RESULTADO_EXITO,
                    detalle = "Sincronizado correctamente ($codigo)"
                )
                codigo == 401 || codigo == 403 -> RespuestaEnvioSincronizacion(
                    codigoHttp = codigo,
                    exitoso = false,
                    resultado = RESULTADO_ERROR_AUTH,
                    detalle = "Error de autorización ($codigo): $mensaje"
                )
                codigo == 429 -> {
                    val sufijoRetry = if (!retryAfter.isNullOrBlank()) " (Retry-After: ${retryAfter}s)" else ""
                    RespuestaEnvioSincronizacion(
                        codigoHttp = codigo,
                        exitoso = false,
                        resultado = RESULTADO_ERROR_LIMITE,
                        detalle = "Límite de peticiones excedido (429)$sufijoRetry: $mensaje"
                    )
                }
                codigo == 400 || codigo == 422 -> RespuestaEnvioSincronizacion(
                    codigoHttp = codigo,
                    exitoso = false,
                    resultado = RESULTADO_ERROR_CONTRATO,
                    detalle = "Payload rechazado por el ERP ($codigo): $mensaje"
                )
                else -> RespuestaEnvioSincronizacion(
                    codigoHttp = codigo,
                    exitoso = false,
                    resultado = RESULTADO_ERROR_SERVIDOR,
                    detalle = "Error del servidor ($codigo): $mensaje"
                )
            }
        } catch (ex: IOException) {
            RespuestaEnvioSincronizacion(
                codigoHttp = 0,
                exitoso = false,
                resultado = RESULTADO_ERROR_RED,
                detalle = "Error de red al conectar con el servidor: ${ex.message ?: "sin conexión"}"
            )
        } finally {
            conexion?.disconnect()
        }
    }

    companion object {
        const val RESULTADO_EXITO = "EXITO"
        const val RESULTADO_ERROR_RED = "ERROR_RED"
        const val RESULTADO_ERROR_AUTH = "ERROR_AUTH"
        const val RESULTADO_ERROR_LIMITE = "ERROR_LIMITE"
        const val RESULTADO_ERROR_CONTRATO = "ERROR_CONTRATO"
        const val RESULTADO_ERROR_SERVIDOR = "ERROR_SERVIDOR"
    }
}
