package com.agrovalle.cosecha.data.repository

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Guía electrónica de despacho con número de precinto y constancia interna (AGV-017).
 * No es una entidad Room; se mantiene detrás de [EmitirGuiaRepositorio]
 * hasta integrar la migración de base de datos.
 */
data class GuiaElectronicaDespacho(
    val numeroGuia: String,
    val numeroPrecinto: String,
    val placaFurgon: String,
    val operador: String,
    val conteoParihuelas: Int,
    val temperaturaPromedio: Double,
    val tipoConformidad: TipoConformidad,
    val motivoExcepcion: String?,
    val firmaResponsable: String,
    val fechaHoraEmision: Date = Date()
)

/**
 * Interfaz de persistencia para la emisión de guía electrónica y precinto (AGV-017).
 */
interface EmitirGuiaRepositorio {
    suspend fun obtenerUltimaMedicionTermica(placaFurgon: String): MedicionTermica?
    suspend fun obtenerUltimaConformidad(placaFurgon: String): RegistroConformidadDespacho?
    suspend fun generarSiguienteNumeroGuia(fecha: Date = Date()): String
    suspend fun guardarGuiaEmitida(guia: GuiaElectronicaDespacho)
    suspend fun obtenerGuiasEmitidas(): List<GuiaElectronicaDespacho>
}

/**
 * Implementación temporal en memoria de [EmitirGuiaRepositorio] que consulta los
 * repositorios en memoria de control térmico y conformidad hasta integrar Room v2.
 */
class EmitirGuiaRepositorioMemoria(
    private val controlTermicoRepositorio: ControlTermicoRepositorio = ControlTermicoRepositorioMemoria(),
    private val conformidadRepositorio: ConformidadDespachoRepositorio = ConformidadDespachoRepositorioMemoria()
) : EmitirGuiaRepositorio {

    override suspend fun obtenerUltimaMedicionTermica(placaFurgon: String): MedicionTermica? {
        return controlTermicoRepositorio.obtenerMedicionesPorFurgon(placaFurgon).lastOrNull()
    }

    override suspend fun obtenerUltimaConformidad(placaFurgon: String): RegistroConformidadDespacho? {
        return conformidadRepositorio.obtenerUltimaConformidad(placaFurgon)
    }

    override suspend fun generarSiguienteNumeroGuia(fecha: Date): String {
        val formatoFecha = SimpleDateFormat("yyyyMMdd", Locale.US)
        val correlativo = synchronized(guiasEnMemoria) { guiasEnMemoria.size + 1 }
        return "GR-AV-${formatoFecha.format(fecha)}-${correlativo.toString().padStart(4, '0')}"
    }

    override suspend fun guardarGuiaEmitida(guia: GuiaElectronicaDespacho) {
        synchronized(guiasEnMemoria) {
            guiasEnMemoria.add(guia)
        }
    }

    override suspend fun obtenerGuiasEmitidas(): List<GuiaElectronicaDespacho> {
        return synchronized(guiasEnMemoria) {
            guiasEnMemoria.toList()
        }
    }

    companion object {
        private val guiasEnMemoria = mutableListOf<GuiaElectronicaDespacho>()
    }
}
