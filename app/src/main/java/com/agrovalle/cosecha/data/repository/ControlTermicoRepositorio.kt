package com.agrovalle.cosecha.data.repository

import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.local.dao.ControlTermicoDao
import com.agrovalle.cosecha.data.local.dao.DespachoDao
import com.agrovalle.cosecha.data.local.dao.SincronizacionDao
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.MedicionTermicaEntity
import java.util.Date

/**
 * Medición de temperatura de pulpa en 3 puntos por parihuela/despacho (AGV-011).
 */
data class MedicionTermica(
    val placaFurgon: String,
    val codigoParihuela: String,
    val operador: String,
    val temperaturaPunto1: Double,
    val temperaturaPunto2: Double,
    val temperaturaPunto3: Double,
    val temperaturaPromedio: Double,
    val temperaturaMaxima: Double = maxOf(temperaturaPunto1, temperaturaPunto2, temperaturaPunto3),
    val alertaTermica: Boolean = false,
    val observacion: String? = null,
    val fechaHoraRegistro: Date = Date()
)

/**
 * Interfaz de persistencia para el control térmico de pulpa (AGV-011).
 */
interface ControlTermicoRepositorio {
    suspend fun guardarMedicionTermica(medicion: MedicionTermica)
    suspend fun obtenerUltimaMedicion(placaFurgon: String, codigoParihuela: String): MedicionTermica?
    suspend fun obtenerMedicionesPorFurgon(placaFurgon: String): List<MedicionTermica>
}

/**
 * Implementación real sobre Room de [ControlTermicoRepositorio].
 */
class ControlTermicoRepositorioRoom(
    private val controlTermicoDao: ControlTermicoDao,
    private val despachoDao: DespachoDao,
    private val sincronizacionDao: SincronizacionDao
) : ControlTermicoRepositorio {

    override suspend fun guardarMedicionTermica(medicion: MedicionTermica) {
        val placaLimpia = medicion.placaFurgon.trim()
        val despachoId = despachoDao.obtenerDespachoPorPlacaYEstado(placaLimpia)?.id
        val entidad = MedicionTermicaEntity(
            despachoId = despachoId,
            placaFurgon = placaLimpia,
            codigoParihuela = medicion.codigoParihuela.trim(),
            operador = medicion.operador.trim(),
            tempPunto1 = medicion.temperaturaPunto1,
            tempPunto2 = medicion.temperaturaPunto2,
            tempPunto3 = medicion.temperaturaPunto3,
            tempPromedio = medicion.temperaturaPromedio,
            tempMaximaC = medicion.temperaturaMaxima,
            alertaTermica = medicion.alertaTermica,
            observacion = medicion.observacion?.trim()?.ifBlank { null },
            fechaHoraRegistro = medicion.fechaHoraRegistro,
            sincronizado = false
        )
        val medicionId = controlTermicoDao.insertarMedicion(entidad)
        val sufijoAlerta = if (entidad.alertaTermica) " ⚠" else ""
        sincronizacionDao.encolarRegistro(
            ColaSincronizacionEntity(
                tipoEntidad = ColaSincronizacionEntity.TIPO_MEDICION_TERMICA,
                entidadId = medicionId,
                referenciaLegible = "${entidad.placaFurgon} • ${entidad.codigoParihuela} (${"%.1f".format(entidad.tempPromedio)} °C$sufijoAlerta)",
                payloadJson = com.agrovalle.cosecha.data.remote.ContratoSincronizacionErp.construirPayloadMedicionTermica(
                    medicionId = medicionId,
                    placaFurgon = entidad.placaFurgon,
                    codigoParihuela = entidad.codigoParihuela,
                    operador = entidad.operador,
                    tempPunto1 = entidad.tempPunto1,
                    tempPunto2 = entidad.tempPunto2,
                    tempPunto3 = entidad.tempPunto3,
                    tempPromedio = entidad.tempPromedio
                ),
                estado = ColaSincronizacionEntity.ESTADO_PENDIENTE,
                fechaCreacion = medicion.fechaHoraRegistro,
                fechaActualizacion = medicion.fechaHoraRegistro
            )
        )
    }

    override suspend fun obtenerUltimaMedicion(
        placaFurgon: String,
        codigoParihuela: String
    ): MedicionTermica? {
        return controlTermicoDao
            .obtenerUltimaMedicion(placaFurgon.trim(), codigoParihuela.trim())
            ?.aModelo()
    }

    override suspend fun obtenerMedicionesPorFurgon(placaFurgon: String): List<MedicionTermica> {
        return controlTermicoDao
            .obtenerMedicionesPorFurgon(placaFurgon.trim())
            .map { it.aModelo() }
    }

    private fun MedicionTermicaEntity.aModelo(): MedicionTermica {
        return MedicionTermica(
            placaFurgon = placaFurgon,
            codigoParihuela = codigoParihuela,
            operador = operador,
            temperaturaPunto1 = tempPunto1,
            temperaturaPunto2 = tempPunto2,
            temperaturaPunto3 = tempPunto3,
            temperaturaPromedio = tempPromedio,
            temperaturaMaxima = if (tempMaximaC > 0.0) tempMaximaC else maxOf(tempPunto1, tempPunto2, tempPunto3),
            alertaTermica = alertaTermica,
            observacion = observacion,
            fechaHoraRegistro = fechaHoraRegistro
        )
    }
}

/**
 * Fachada compatible con las Activity existentes que delega directamente en Room
 * a través del singleton [AgroValleDatabase] (patrón S09 del curso).
 */
class ControlTermicoRepositorioMemoria : ControlTermicoRepositorio {

    private fun obtenerRoom(): ControlTermicoRepositorioRoom {
        return AgroValleDatabase.obtenerInstanciaInicializada().crearControlTermicoRepositorio()
    }

    override suspend fun guardarMedicionTermica(medicion: MedicionTermica) =
        obtenerRoom().guardarMedicionTermica(medicion)

    override suspend fun obtenerUltimaMedicion(
        placaFurgon: String,
        codigoParihuela: String
    ): MedicionTermica? = obtenerRoom().obtenerUltimaMedicion(placaFurgon, codigoParihuela)

    override suspend fun obtenerMedicionesPorFurgon(placaFurgon: String): List<MedicionTermica> =
        obtenerRoom().obtenerMedicionesPorFurgon(placaFurgon)
}
