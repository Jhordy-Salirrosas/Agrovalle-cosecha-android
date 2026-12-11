package com.agrovalle.cosecha.data.repository

import com.agrovalle.cosecha.data.local.dao.SincronizacionDao
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.LogSincronizacionEntity
import com.agrovalle.cosecha.data.remote.ClienteSincronizacion
import java.util.Date

/**
 * Resumen de ejecución de un lote sobre `cola_sincronizacion`.
 */
data class ResultadoLoteSincronizacion(
    val procesados: Int,
    val subidos: Int,
    val fallidos: Int,
    val requiereReintento: Boolean,
    val sesionExpirada: Boolean = false
)

/**
 * Procesa los registros `PENDIENTE` de `cola_sincronizacion`, los envía mediante
 * [ClienteSincronizacion], actualiza su estado a `SUBIDO` o `FALLIDO` y registra
 * cada intento en `log_sincronizacion`.
 */
class ProcesadorColaSincronizacion(
    private val sincronizacionDao: SincronizacionDao,
    private val clienteSincronizacion: ClienteSincronizacion
) {

    suspend fun procesarPendientes(
        endpointUrl: String,
        tokenJwt: String?,
        ahora: Date = Date()
    ): ResultadoLoteSincronizacion {
        val pendientes = sincronizacionDao.obtenerPorEstado(ColaSincronizacionEntity.ESTADO_PENDIENTE)
        var subidos = 0
        var fallidos = 0
        var hayFalloRecuperable = false
        var haySesionExpirada = false

        for (registro in pendientes) {
            val validacion = com.agrovalle.cosecha.data.remote.ContratoSincronizacionErp.validarPayload(
                tipoEntidad = registro.tipoEntidad,
                payloadJson = registro.payloadJson
            )
            val respuesta = if (validacion is com.agrovalle.cosecha.data.remote.ResultadoValidacionContrato.Invalido) {
                com.agrovalle.cosecha.data.remote.RespuestaEnvioSincronizacion(
                    codigoHttp = 0,
                    exitoso = false,
                    resultado = LogSincronizacionEntity.RESULTADO_ERROR_CONTRATO,
                    detalle = validacion.mensajeResumen
                )
            } else {
                clienteSincronizacion.enviarRegistro(
                    endpointUrl = endpointUrl,
                    tokenJwt = tokenJwt,
                    tipoEntidad = registro.tipoEntidad,
                    payloadJson = registro.payloadJson
                )
            }

            val nuevoEstado = if (respuesta.exitoso) {
                subidos++
                ColaSincronizacionEntity.ESTADO_SUBIDO
            } else {
                fallidos++
                if (respuesta.codigoHttp == 401) {
                    haySesionExpirada = true
                } else if (esErrorRecuperable(respuesta.codigoHttp, respuesta.resultado)) {
                    hayFalloRecuperable = true
                }
                ColaSincronizacionEntity.ESTADO_FALLIDO
            }

            sincronizacionDao.actualizarEstadoRegistro(
                id = registro.id,
                estado = nuevoEstado,
                ultimoError = if (respuesta.exitoso) null else respuesta.detalle,
                fechaActualizacion = ahora
            )

            sincronizacionDao.insertarLog(
                LogSincronizacionEntity(
                    colaId = registro.id,
                    codigoHttp = respuesta.codigoHttp,
                    resultado = respuesta.resultado,
                    detalle = respuesta.detalle,
                    fechaIntento = ahora
                )
            )
        }

        return ResultadoLoteSincronizacion(
            procesados = pendientes.size,
            subidos = subidos,
            fallidos = fallidos,
            requiereReintento = hayFalloRecuperable && !haySesionExpirada,
            sesionExpirada = haySesionExpirada
        )
    }

    private fun esErrorRecuperable(codigoHttp: Int, resultado: String): Boolean {
        if (resultado == LogSincronizacionEntity.RESULTADO_ERROR_AUTH) return false
        if (resultado == LogSincronizacionEntity.RESULTADO_ERROR_CONTRATO) return false
        if (resultado == LogSincronizacionEntity.RESULTADO_ERROR_RED) return true
        if (resultado == LogSincronizacionEntity.RESULTADO_ERROR_LIMITE) return true
        return codigoHttp == 429 || codigoHttp >= 500 || codigoHttp == 0
    }
}
