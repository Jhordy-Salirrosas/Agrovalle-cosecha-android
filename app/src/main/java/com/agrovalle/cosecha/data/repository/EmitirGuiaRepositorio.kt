package com.agrovalle.cosecha.data.repository

import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.local.dao.ConformidadDespachoDao
import com.agrovalle.cosecha.data.local.dao.ControlTermicoDao
import com.agrovalle.cosecha.data.local.dao.DespachoDao
import com.agrovalle.cosecha.data.local.dao.GuiaDespachoDao
import com.agrovalle.cosecha.data.local.dao.SincronizacionDao
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.DespachoEntity
import com.agrovalle.cosecha.data.local.entity.GuiaDespachoEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Guía electrónica de despacho con número de precinto y constancia interna (AGV-017).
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
    val firmaBase64: String? = null,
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
 * Implementación real sobre Room de [EmitirGuiaRepositorio].
 */
class EmitirGuiaRepositorioRoom(
    private val guiaDao: GuiaDespachoDao,
    private val controlTermicoDao: ControlTermicoDao,
    private val conformidadDao: ConformidadDespachoDao,
    private val despachoDao: DespachoDao,
    private val sincronizacionDao: SincronizacionDao
) : EmitirGuiaRepositorio {

    override suspend fun obtenerUltimaMedicionTermica(placaFurgon: String): MedicionTermica? {
        val entidad = controlTermicoDao
            .obtenerMedicionesPorFurgon(placaFurgon.trim())
            .lastOrNull() ?: return null
        return MedicionTermica(
            placaFurgon = entidad.placaFurgon,
            codigoParihuela = entidad.codigoParihuela,
            operador = entidad.operador,
            temperaturaPunto1 = entidad.tempPunto1,
            temperaturaPunto2 = entidad.tempPunto2,
            temperaturaPunto3 = entidad.tempPunto3,
            temperaturaPromedio = entidad.tempPromedio,
            fechaHoraRegistro = entidad.fechaHoraRegistro
        )
    }

    override suspend fun obtenerUltimaConformidad(placaFurgon: String): RegistroConformidadDespacho? {
        val entidad = conformidadDao.obtenerUltimaConformidad(placaFurgon.trim()) ?: return null
        val tipo = TipoConformidad.values().firstOrNull { it.name == entidad.tipoConformidad }
            ?: TipoConformidad.CONFORME_NORMAL
        return RegistroConformidadDespacho(
            placaFurgon = entidad.placaFurgon,
            operador = entidad.operador,
            conteoParihuelas = entidad.conteoParihuelas,
            temperaturaPromedio = entidad.tempPromedio,
            tipoConformidad = tipo,
            motivoExcepcion = entidad.motivoExcepcion,
            firmaResponsable = entidad.firmaResponsable,
            firmaBase64 = entidad.firmaBase64,
            fechaHoraConformidad = entidad.fechaHoraConformidad
        )
    }

    override suspend fun generarSiguienteNumeroGuia(fecha: Date): String {
        val formatoFecha = SimpleDateFormat("yyyyMMdd", Locale.US)
        val correlativo = guiaDao.contarGuiasEmitidas() + 1
        return "GR-AV-${formatoFecha.format(fecha)}-${correlativo.toString().padStart(4, '0')}"
    }

    override suspend fun guardarGuiaEmitida(guia: GuiaElectronicaDespacho) {
        val placaLimpia = guia.placaFurgon.trim()
        val despachoActivo = despachoDao.obtenerDespachoPorPlacaYEstado(placaLimpia)
        val entidad = GuiaDespachoEntity(
            despachoId = despachoActivo?.id,
            numeroGuia = guia.numeroGuia.trim(),
            numeroPrecinto = guia.numeroPrecinto.trim(),
            placaFurgon = placaLimpia,
            operador = guia.operador.trim(),
            conteoParihuelas = guia.conteoParihuelas,
            tempPromedio = guia.temperaturaPromedio,
            tipoConformidad = guia.tipoConformidad.name,
            motivoExcepcion = guia.motivoExcepcion,
            firmaResponsable = guia.firmaResponsable.trim(),
            firmaBase64 = guia.firmaBase64,
            fechaHoraEmision = guia.fechaHoraEmision,
            sincronizado = false
        )
        val guiaId = guiaDao.insertarGuia(entidad)
        if (despachoActivo != null) {
            despachoDao.actualizarEstadoDespacho(
                despachoId = despachoActivo.id,
                estado = DespachoEntity.ESTADO_EMITIDO,
                fechaCierre = guia.fechaHoraEmision
            )
        }
        sincronizacionDao.encolarRegistro(
            ColaSincronizacionEntity(
                tipoEntidad = ColaSincronizacionEntity.TIPO_GUIA_DESPACHO,
                entidadId = guiaId,
                referenciaLegible = "${entidad.numeroGuia} • Precinto ${entidad.numeroPrecinto}",
                payloadJson = com.agrovalle.cosecha.data.remote.ContratoSincronizacionErp.construirPayloadGuiaDespacho(
                    guiaId = guiaId,
                    numeroGuia = entidad.numeroGuia,
                    numeroPrecinto = entidad.numeroPrecinto,
                    placaFurgon = entidad.placaFurgon,
                    operador = entidad.operador,
                    conteoParihuelas = entidad.conteoParihuelas,
                    tempPromedio = entidad.tempPromedio,
                    tipoConformidad = entidad.tipoConformidad,
                    tieneFirmaManuscrita = !entidad.firmaBase64.isNullOrBlank()
                ),
                estado = ColaSincronizacionEntity.ESTADO_PENDIENTE,
                fechaCreacion = guia.fechaHoraEmision,
                fechaActualizacion = guia.fechaHoraEmision
            )
        )
    }

    override suspend fun obtenerGuiasEmitidas(): List<GuiaElectronicaDespacho> {
        return guiaDao.obtenerGuiasEmitidas().map { entidad ->
            val tipo = TipoConformidad.values().firstOrNull { it.name == entidad.tipoConformidad }
                ?: TipoConformidad.CONFORME_NORMAL
            GuiaElectronicaDespacho(
                numeroGuia = entidad.numeroGuia,
                numeroPrecinto = entidad.numeroPrecinto,
                placaFurgon = entidad.placaFurgon,
                operador = entidad.operador,
                conteoParihuelas = entidad.conteoParihuelas,
                temperaturaPromedio = entidad.tempPromedio,
                tipoConformidad = tipo,
                motivoExcepcion = entidad.motivoExcepcion,
                firmaResponsable = entidad.firmaResponsable,
                firmaBase64 = entidad.firmaBase64,
                fechaHoraEmision = entidad.fechaHoraEmision
            )
        }
    }
}

/**
 * Fachada compatible con las Activity existentes que delega directamente en Room
 * a través del singleton [AgroValleDatabase] (patrón S09 del curso).
 */
class EmitirGuiaRepositorioMemoria(
    @Suppress("UNUSED_PARAMETER")
    controlTermicoRepositorio: ControlTermicoRepositorio = ControlTermicoRepositorioMemoria(),
    @Suppress("UNUSED_PARAMETER")
    conformidadRepositorio: ConformidadDespachoRepositorio = ConformidadDespachoRepositorioMemoria()
) : EmitirGuiaRepositorio {

    private fun obtenerRoom(): EmitirGuiaRepositorioRoom {
        return AgroValleDatabase.obtenerInstanciaInicializada().crearEmitirGuiaRepositorio()
    }

    override suspend fun obtenerUltimaMedicionTermica(placaFurgon: String): MedicionTermica? =
        obtenerRoom().obtenerUltimaMedicionTermica(placaFurgon)

    override suspend fun obtenerUltimaConformidad(placaFurgon: String): RegistroConformidadDespacho? =
        obtenerRoom().obtenerUltimaConformidad(placaFurgon)

    override suspend fun generarSiguienteNumeroGuia(fecha: Date): String =
        obtenerRoom().generarSiguienteNumeroGuia(fecha)

    override suspend fun guardarGuiaEmitida(guia: GuiaElectronicaDespacho) =
        obtenerRoom().guardarGuiaEmitida(guia)

    override suspend fun obtenerGuiasEmitidas(): List<GuiaElectronicaDespacho> =
        obtenerRoom().obtenerGuiasEmitidas()
}
