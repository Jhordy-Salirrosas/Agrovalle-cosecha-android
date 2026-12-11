package com.agrovalle.cosecha.data.remote

import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.repository.TipoConformidad
import org.json.JSONException
import org.json.JSONObject

/**
 * Resultado de validar un payload contra el contrato JSON oficial del ERP AgroValle.
 */
sealed class ResultadoValidacionContrato {
    data object Valido : ResultadoValidacionContrato()

    data class Invalido(
        val errores: List<String>
    ) : ResultadoValidacionContrato() {
        val mensajeResumen: String
            get() = "Payload inválido según contrato ERP: ${errores.joinToString("; ")}"
    }
}

/**
 * Contrato JSON de sincronización entre AgroValle Android y el ERP corporativo (AGV-013).
 *
 * - Define versión del contrato, cabeceras estándar y estructura del sobre JSON.
 * - Construye payloads válidos con [JSONObject] (escape seguro, sin concatenación manual).
 * - Valida cada payload por tipo de entidad antes de abrir una conexión HTTP.
 */
object ContratoSincronizacionErp {

    const val VERSION_CONTRATO = "1.0"
    const val CABECERA_TIPO_ENTIDAD = "X-Tipo-Entidad"
    const val CABECERA_VERSION_CONTRATO = "X-Version-Contrato"

    private const val TEMP_MINIMA_CONTRATO = -5.0
    private const val TEMP_MAXIMA_CONTRATO = 45.0
    private val PATRON_FECHA_ISO = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    val TIPOS_ENTIDAD_SOPORTADOS: Set<String> = setOf(
        ColaSincronizacionEntity.TIPO_DESPACHO,
        ColaSincronizacionEntity.TIPO_MEDICION_TERMICA,
        ColaSincronizacionEntity.TIPO_CONFORMIDAD,
        ColaSincronizacionEntity.TIPO_GUIA_DESPACHO,
        ColaSincronizacionEntity.TIPO_CIERRE_DIARIO
    )

    /**
     * Construye el sobre JSON completo que recibe el endpoint `POST /v1/cosecha/sincronizacion`.
     */
    fun construirSobreEnvio(tipoEntidad: String, payloadJson: String): String {
        val sobre = JSONObject()
        sobre.put("versionContrato", VERSION_CONTRATO)
        sobre.put("tipoEntidad", tipoEntidad.trim())
        sobre.put("payload", JSONObject(payloadJson))
        return sobre.toString()
    }

    fun construirPayloadDespacho(
        despachoId: Long,
        placaFurgon: String,
        operador: String,
        estado: String,
        conteoParihuelas: Int
    ): String {
        return JSONObject().apply {
            put("despachoId", despachoId)
            put("placaFurgon", placaFurgon.trim())
            put("operador", operador.trim())
            put("estado", estado.trim())
            put("conteoParihuelas", conteoParihuelas)
        }.toString()
    }

    fun construirPayloadMedicionTermica(
        medicionId: Long,
        placaFurgon: String,
        codigoParihuela: String,
        operador: String,
        tempPunto1: Double,
        tempPunto2: Double,
        tempPunto3: Double,
        tempPromedio: Double
    ): String {
        return JSONObject().apply {
            put("medicionId", medicionId)
            put("placa", placaFurgon.trim())
            put("codigoParihuela", codigoParihuela.trim())
            put("operador", operador.trim())
            put("tempPunto1", tempPunto1)
            put("tempPunto2", tempPunto2)
            put("tempPunto3", tempPunto3)
            put("promedio", tempPromedio)
        }.toString()
    }

    fun construirPayloadConformidad(
        conformidadId: Long,
        placaFurgon: String,
        operador: String,
        conteoParihuelas: Int,
        tipoConformidad: String,
        motivoExcepcion: String?,
        firmaResponsable: String,
        tieneFirmaManuscrita: Boolean
    ): String {
        return JSONObject().apply {
            put("conformidadId", conformidadId)
            put("placa", placaFurgon.trim())
            put("operador", operador.trim())
            put("conteoParihuelas", conteoParihuelas)
            put("tipo", tipoConformidad.trim())
            if (!motivoExcepcion.isNullOrBlank()) {
                put("motivoExcepcion", motivoExcepcion.trim())
            }
            put("firmaResponsable", firmaResponsable.trim())
            put("tieneFirma", tieneFirmaManuscrita)
        }.toString()
    }

    fun construirPayloadGuiaDespacho(
        guiaId: Long,
        numeroGuia: String,
        numeroPrecinto: String,
        placaFurgon: String,
        operador: String,
        conteoParihuelas: Int,
        tempPromedio: Double,
        tipoConformidad: String,
        tieneFirmaManuscrita: Boolean
    ): String {
        return JSONObject().apply {
            put("guiaId", guiaId)
            put("numeroGuia", numeroGuia.trim())
            put("precinto", numeroPrecinto.trim())
            put("placa", placaFurgon.trim())
            put("operador", operador.trim())
            put("conteoParihuelas", conteoParihuelas)
            put("tempPromedio", tempPromedio)
            put("tipoConformidad", tipoConformidad.trim())
            put("tieneFirma", tieneFirmaManuscrita)
        }.toString()
    }

    fun construirPayloadCierreDiario(
        cierreId: Long,
        fechaCierre: String,
        fundo: String,
        jornada: String,
        totalJabas: Int,
        totalKilosNetos: Double,
        totalParihuelas: Int,
        totalMontoDestajo: Double
    ): String {
        return JSONObject().apply {
            put("cierreId", cierreId)
            put("fecha", fechaCierre.trim())
            put("fundo", fundo.trim())
            put("jornada", jornada.trim())
            put("totalJabas", totalJabas)
            put("kilos", totalKilosNetos)
            put("totalParihuelas", totalParihuelas)
            put("destajo", totalMontoDestajo)
        }.toString()
    }

    /**
     * Valida [tipoEntidad] y [payloadJson] contra el contrato JSON antes de enviar al ERP.
     */
    fun validarPayload(tipoEntidad: String, payloadJson: String): ResultadoValidacionContrato {
        val tipoLimpio = tipoEntidad.trim()
        if (tipoLimpio !in TIPOS_ENTIDAD_SOPORTADOS) {
            return ResultadoValidacionContrato.Invalido(
                listOf("tipoEntidad '$tipoLimpio' no está soportado por el contrato ERP")
            )
        }

        val json = try {
            JSONObject(payloadJson.trim())
        } catch (_: JSONException) {
            return ResultadoValidacionContrato.Invalido(
                listOf("payloadJson no es un objeto JSON válido")
            )
        }

        val errores = mutableListOf<String>()
        when (tipoLimpio) {
            ColaSincronizacionEntity.TIPO_DESPACHO -> validarDespacho(json, errores)
            ColaSincronizacionEntity.TIPO_MEDICION_TERMICA -> validarMedicionTermica(json, errores)
            ColaSincronizacionEntity.TIPO_CONFORMIDAD -> validarConformidad(json, errores)
            ColaSincronizacionEntity.TIPO_GUIA_DESPACHO -> validarGuiaDespacho(json, errores)
            ColaSincronizacionEntity.TIPO_CIERRE_DIARIO -> validarCierreDiario(json, errores)
        }

        return if (errores.isEmpty()) {
            ResultadoValidacionContrato.Valido
        } else {
            ResultadoValidacionContrato.Invalido(errores)
        }
    }

    private fun validarDespacho(json: JSONObject, errores: MutableList<String>) {
        exigirEnteroPositivo(json, "despachoId", errores)
        exigirTextoNoVacio(json, "placaFurgon", errores)
        exigirTextoNoVacio(json, "operador", errores)
        exigirTextoNoVacio(json, "estado", errores)
        exigirEnteroNoNegativo(json, "conteoParihuelas", errores)
    }

    private fun validarMedicionTermica(json: JSONObject, errores: MutableList<String>) {
        exigirEnteroPositivo(json, "medicionId", errores)
        exigirTextoNoVacio(json, "placa", errores)
        exigirTextoNoVacio(json, "codigoParihuela", errores)
        exigirNumeroEnRango(json, "tempPunto1", TEMP_MINIMA_CONTRATO, TEMP_MAXIMA_CONTRATO, errores)
        exigirNumeroEnRango(json, "tempPunto2", TEMP_MINIMA_CONTRATO, TEMP_MAXIMA_CONTRATO, errores)
        exigirNumeroEnRango(json, "tempPunto3", TEMP_MINIMA_CONTRATO, TEMP_MAXIMA_CONTRATO, errores)
        exigirNumeroEnRango(json, "promedio", TEMP_MINIMA_CONTRATO, TEMP_MAXIMA_CONTRATO, errores)
    }

    private fun validarConformidad(json: JSONObject, errores: MutableList<String>) {
        exigirEnteroPositivo(json, "conformidadId", errores)
        exigirTextoNoVacio(json, "placa", errores)
        exigirTextoNoVacio(json, "firmaResponsable", errores)
        exigirBooleano(json, "tieneFirma", errores)
        val tipo = json.optString("tipo", "").trim()
        val tiposValidos = setOf(
            TipoConformidad.CONFORME_NORMAL.name,
            TipoConformidad.CONFORME_EXCEPCION.name
        )
        if (tipo !in tiposValidos) {
            errores.add("campo 'tipo' debe ser CONFORME_NORMAL o CONFORME_EXCEPCION")
        } else if (tipo == TipoConformidad.CONFORME_EXCEPCION.name &&
            json.optString("motivoExcepcion", "").trim().isEmpty()
        ) {
            errores.add("campo 'motivoExcepcion' es obligatorio cuando tipo=CONFORME_EXCEPCION")
        }
    }

    private fun validarGuiaDespacho(json: JSONObject, errores: MutableList<String>) {
        exigirEnteroPositivo(json, "guiaId", errores)
        exigirTextoNoVacio(json, "numeroGuia", errores)
        exigirTextoNoVacio(json, "precinto", errores)
        exigirTextoNoVacio(json, "placa", errores)
        exigirEnteroNoNegativo(json, "conteoParihuelas", errores)
        exigirNumeroEnRango(json, "tempPromedio", TEMP_MINIMA_CONTRATO, TEMP_MAXIMA_CONTRATO, errores)
        exigirBooleano(json, "tieneFirma", errores)
    }

    private fun validarCierreDiario(json: JSONObject, errores: MutableList<String>) {
        exigirEnteroPositivo(json, "cierreId", errores)
        val fecha = json.optString("fecha", "").trim()
        if (!PATRON_FECHA_ISO.matches(fecha)) {
            errores.add("campo 'fecha' debe tener formato YYYY-MM-DD")
        }
        exigirEnteroNoNegativo(json, "totalJabas", errores)
        exigirNumeroNoNegativo(json, "kilos", errores)
        exigirNumeroNoNegativo(json, "destajo", errores)
    }

    private fun exigirTextoNoVacio(json: JSONObject, campo: String, errores: MutableList<String>) {
        if (!json.has(campo) || json.isNull(campo) || json.optString(campo, "").trim().isEmpty()) {
            errores.add("campo obligatorio '$campo' faltante o vacío")
        }
    }

    private fun exigirEnteroPositivo(json: JSONObject, campo: String, errores: MutableList<String>) {
        val valor = json.opt(campo)
        val numero = (valor as? Number)?.toLong()
        if (numero == null || numero <= 0L) {
            errores.add("campo obligatorio '$campo' debe ser entero positivo")
        }
    }

    private fun exigirEnteroNoNegativo(json: JSONObject, campo: String, errores: MutableList<String>) {
        val valor = json.opt(campo)
        val numero = (valor as? Number)?.toInt()
        if (numero == null || numero < 0) {
            errores.add("campo obligatorio '$campo' debe ser entero >= 0")
        }
    }

    private fun exigirNumeroNoNegativo(json: JSONObject, campo: String, errores: MutableList<String>) {
        val valor = json.opt(campo)
        val numero = (valor as? Number)?.toDouble()
        if (numero == null || numero.isNaN() || numero < 0.0) {
            errores.add("campo obligatorio '$campo' debe ser numérico >= 0")
        }
    }

    private fun exigirNumeroEnRango(
        json: JSONObject,
        campo: String,
        minimo: Double,
        maximo: Double,
        errores: MutableList<String>
    ) {
        val valor = json.opt(campo)
        val numero = (valor as? Number)?.toDouble()
        if (numero == null || numero.isNaN() || numero < minimo || numero > maximo) {
            errores.add("campo '$campo' fuera de rango [$minimo, $maximo]")
        }
    }

    private fun exigirBooleano(json: JSONObject, campo: String, errores: MutableList<String>) {
        if (!json.has(campo) || json.opt(campo) !is Boolean) {
            errores.add("campo obligatorio '$campo' debe ser booleano")
        }
    }
}
