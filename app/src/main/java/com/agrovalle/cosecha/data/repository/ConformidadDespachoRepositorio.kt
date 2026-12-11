package com.agrovalle.cosecha.data.repository

import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.local.dao.ConformidadDespachoDao
import com.agrovalle.cosecha.data.local.dao.DespachoDao
import com.agrovalle.cosecha.data.local.dao.SincronizacionDao
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.ConformidadDespachoEntity
import java.util.Date

/**
 * Tipo de conformidad registrada al cierre del despacho (AGV-012).
 */
enum class TipoConformidad {
    CONFORME_NORMAL,
    CONFORME_EXCEPCION
}

/**
 * Registro de conformidad y firma del despacho al furgón (AGV-012).
 */
data class RegistroConformidadDespacho(
    val placaFurgon: String,
    val operador: String,
    val conteoParihuelas: Int,
    val temperaturaPromedio: Double?,
    val tipoConformidad: TipoConformidad,
    val motivoExcepcion: String?,
    val firmaResponsable: String,
    val firmaBase64: String? = null,
    val fechaHoraConformidad: Date = Date()
)

/**
 * Interfaz de persistencia para la conformidad del despacho (AGV-012).
 */
interface ConformidadDespachoRepositorio {
    suspend fun guardarConformidad(registro: RegistroConformidadDespacho)
    suspend fun obtenerUltimaConformidad(placaFurgon: String): RegistroConformidadDespacho?
    suspend fun obtenerConformidades(): List<RegistroConformidadDespacho>
}

/**
 * Implementación real sobre Room de [ConformidadDespachoRepositorio].
 */
class ConformidadDespachoRepositorioRoom(
    private val conformidadDao: ConformidadDespachoDao,
    private val despachoDao: DespachoDao,
    private val sincronizacionDao: SincronizacionDao
) : ConformidadDespachoRepositorio {

    override suspend fun guardarConformidad(registro: RegistroConformidadDespacho) {
        val placaLimpia = registro.placaFurgon.trim()
        val despachoId = despachoDao.obtenerDespachoPorPlacaYEstado(placaLimpia)?.id
        val entidad = ConformidadDespachoEntity(
            despachoId = despachoId,
            placaFurgon = placaLimpia,
            operador = registro.operador.trim(),
            conteoParihuelas = registro.conteoParihuelas,
            tempPromedio = registro.temperaturaPromedio,
            tipoConformidad = registro.tipoConformidad.name,
            motivoExcepcion = registro.motivoExcepcion,
            firmaResponsable = registro.firmaResponsable.trim(),
            firmaBase64 = registro.firmaBase64,
            fechaHoraConformidad = registro.fechaHoraConformidad,
            sincronizado = false
        )
        val conformidadId = conformidadDao.insertarConformidad(entidad)
        sincronizacionDao.encolarRegistro(
            ColaSincronizacionEntity(
                tipoEntidad = ColaSincronizacionEntity.TIPO_CONFORMIDAD,
                entidadId = conformidadId,
                referenciaLegible = "${entidad.placaFurgon} • ${entidad.tipoConformidad}",
                payloadJson = com.agrovalle.cosecha.data.remote.ContratoSincronizacionErp.construirPayloadConformidad(
                    conformidadId = conformidadId,
                    placaFurgon = entidad.placaFurgon,
                    operador = entidad.operador,
                    conteoParihuelas = entidad.conteoParihuelas,
                    tipoConformidad = entidad.tipoConformidad,
                    motivoExcepcion = entidad.motivoExcepcion,
                    firmaResponsable = entidad.firmaResponsable,
                    tieneFirmaManuscrita = !entidad.firmaBase64.isNullOrBlank()
                ),
                estado = ColaSincronizacionEntity.ESTADO_PENDIENTE,
                fechaCreacion = registro.fechaHoraConformidad,
                fechaActualizacion = registro.fechaHoraConformidad
            )
        )
    }

    override suspend fun obtenerUltimaConformidad(placaFurgon: String): RegistroConformidadDespacho? {
        return conformidadDao
            .obtenerUltimaConformidad(placaFurgon.trim())
            ?.aModelo()
    }

    override suspend fun obtenerConformidades(): List<RegistroConformidadDespacho> {
        return conformidadDao.obtenerConformidades().map { it.aModelo() }
    }

    private fun ConformidadDespachoEntity.aModelo(): RegistroConformidadDespacho {
        val tipo = TipoConformidad.values().firstOrNull { it.name == tipoConformidad }
            ?: TipoConformidad.CONFORME_NORMAL
        return RegistroConformidadDespacho(
            placaFurgon = placaFurgon,
            operador = operador,
            conteoParihuelas = conteoParihuelas,
            temperaturaPromedio = tempPromedio,
            tipoConformidad = tipo,
            motivoExcepcion = motivoExcepcion,
            firmaResponsable = firmaResponsable,
            firmaBase64 = firmaBase64,
            fechaHoraConformidad = fechaHoraConformidad
        )
    }
}

/**
 * Fachada compatible con las Activity existentes que delega directamente en Room
 * a través del singleton [AgroValleDatabase] (patrón S09 del curso).
 */
class ConformidadDespachoRepositorioMemoria : ConformidadDespachoRepositorio {

    private fun obtenerRoom(): ConformidadDespachoRepositorioRoom {
        return AgroValleDatabase.obtenerInstanciaInicializada().crearConformidadDespachoRepositorio()
    }

    override suspend fun guardarConformidad(registro: RegistroConformidadDespacho) =
        obtenerRoom().guardarConformidad(registro)

    override suspend fun obtenerUltimaConformidad(placaFurgon: String): RegistroConformidadDespacho? =
        obtenerRoom().obtenerUltimaConformidad(placaFurgon)

    override suspend fun obtenerConformidades(): List<RegistroConformidadDespacho> =
        obtenerRoom().obtenerConformidades()
}
