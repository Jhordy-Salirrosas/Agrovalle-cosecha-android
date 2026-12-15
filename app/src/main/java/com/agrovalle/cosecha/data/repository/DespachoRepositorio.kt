package com.agrovalle.cosecha.data.repository

import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.local.dao.DespachoDao
import com.agrovalle.cosecha.data.local.dao.ParihuelaDao
import com.agrovalle.cosecha.data.local.entity.DespachoEntity
import com.agrovalle.cosecha.data.local.entity.DespachoParihuelaEntity
import com.agrovalle.cosecha.data.local.entity.EstadoParihuela
import java.util.Date

/**
 * Datos de una parihuela relevantes para la validación de carga al furgón (AGV-010).
 * Se proyecta desde la tabla `parihuelas` de Room.
 */
data class ParihuelaDespacho(
    val id: Long,
    val codigo: String,
    val estado: EstadoParihuela,
    val variedad: String,
    val cuartel: String,
    val clp: String,
    val cuadrilla: String,
    val conteoJabas: Int,
    val horaSellado: Date?
)

/**
 * Registro de una parihuela validada y cargada en un furgón.
 */
data class RegistroCargaParihuela(
    val codigoParihuela: String,
    val placaFurgon: String,
    val operador: String,
    val variedad: String,
    val cuartel: String,
    val conteoJabas: Int,
    val estadoOriginal: EstadoParihuela = EstadoParihuela.SELLADA,
    val fechaHoraCarga: Date = Date()
)

/**
 * Interfaz de persistencia para el módulo de despacho al furgón (AGV-010 y AGV-018).
 */
interface DespachoRepositorio {
    suspend fun obtenerParihuelaPorCodigo(codigo: String): ParihuelaDespacho?
    suspend fun estaParihuelaCargada(codigo: String): Boolean
    suspend fun registrarCargaParihuela(registro: RegistroCargaParihuela)
    suspend fun quitarCargaParihuela(codigoParihuela: String, placaFurgon: String): Boolean
    suspend fun obtenerParihuelasCargadas(placaFurgon: String): List<RegistroCargaParihuela>
    suspend fun limpiarCargasEnCurso(placaFurgon: String)
}

/**
 * Implementación real sobre Room de [DespachoRepositorio] (Sprint 3 - migración v2).
 */
class DespachoRepositorioRoom(
    private val parihuelaDao: ParihuelaDao,
    private val despachoDao: DespachoDao
) : DespachoRepositorio {

    override suspend fun obtenerParihuelaPorCodigo(codigo: String): ParihuelaDespacho? {
        val codigoLimpio = codigo.trim()
        val entidad = parihuelaDao.getByCodigo(codigoLimpio) ?: return null
        val estadoReportado = if (entidad.estado == EstadoParihuela.DESPACHADA) {
            despachoDao.obtenerCargaPorCodigo(codigoLimpio)?.estadoOriginal
                ?: EstadoParihuela.SELLADA
        } else {
            entidad.estado
        }
        return ParihuelaDespacho(
            id = entidad.id,
            codigo = entidad.codigo,
            estado = estadoReportado,
            variedad = entidad.variedad,
            cuartel = entidad.cuartel,
            clp = entidad.clp,
            cuadrilla = entidad.cuadrilla,
            conteoJabas = entidad.conteoJabas,
            horaSellado = entidad.horaSellado
        )
    }

    override suspend fun estaParihuelaCargada(codigo: String): Boolean {
        val codigoLimpio = codigo.trim()
        return despachoDao.obtenerCargaPorCodigo(codigoLimpio) != null
    }

    override suspend fun registrarCargaParihuela(registro: RegistroCargaParihuela) {
        val placaLimpia = registro.placaFurgon.trim()
        val parihuela = parihuelaDao.getByCodigo(registro.codigoParihuela.trim())
            ?: throw IllegalArgumentException(
                "No existe la parihuela ${registro.codigoParihuela} en Room"
            )

        val despachoActivo = despachoDao.obtenerDespachoPorPlacaYEstado(placaLimpia)
        val despachoId = despachoActivo?.id ?: despachoDao.insertarDespacho(
            DespachoEntity(
                placaFurgon = placaLimpia,
                operador = registro.operador.trim(),
                estado = DespachoEntity.ESTADO_EN_CARGA,
                fechaInicio = registro.fechaHoraCarga
            )
        )

        val carga = DespachoParihuelaEntity(
            despachoId = despachoId,
            parihuelaId = parihuela.id,
            codigoParihuela = parihuela.codigo,
            variedad = registro.variedad,
            cuartel = registro.cuartel,
            conteoJabas = registro.conteoJabas,
            estadoOriginal = registro.estadoOriginal,
            fechaHoraCarga = registro.fechaHoraCarga
        )
        despachoDao.registrarCargaYMarcarDespachada(carga)
    }

    override suspend fun quitarCargaParihuela(codigoParihuela: String, placaFurgon: String): Boolean {
        val codigoLimpio = codigoParihuela.trim()
        val placaLimpia = placaFurgon.trim()
        val despachoActivo = despachoDao.obtenerDespachoPorPlacaYEstado(placaLimpia)
        val despachoId = despachoActivo?.id
            ?: despachoDao.obtenerCargaPorCodigo(codigoLimpio)?.despachoId
            ?: return false
        return despachoDao.quitarCargaYRestaurarSellada(codigoLimpio, despachoId)
    }

    override suspend fun obtenerParihuelasCargadas(placaFurgon: String): List<RegistroCargaParihuela> {
        val placaLimpia = placaFurgon.trim()
        val despachoActivo = despachoDao.obtenerDespachoPorPlacaYEstado(placaLimpia)
        val operador = despachoActivo?.operador.orEmpty()
        return despachoDao.obtenerCargasActivasPorPlaca(placaLimpia).map { entidad ->
            RegistroCargaParihuela(
                codigoParihuela = entidad.codigoParihuela,
                placaFurgon = placaLimpia,
                operador = operador,
                variedad = entidad.variedad,
                cuartel = entidad.cuartel,
                conteoJabas = entidad.conteoJabas,
                estadoOriginal = entidad.estadoOriginal,
                fechaHoraCarga = entidad.fechaHoraCarga
            )
        }
    }

    override suspend fun limpiarCargasEnCurso(placaFurgon: String) {
        despachoDao.limpiarCargasYRestaurarSelladas(placaFurgon.trim())
    }
}

/**
 * Fachada compatible con las Activity existentes que delega directamente en Room
 * a través del singleton [AgroValleDatabase] (patrón S09 del curso).
 */
class DespachoRepositorioLocal(
    private val parihuelaDao: ParihuelaDao
) : DespachoRepositorio {

    private fun obtenerRoom(): DespachoRepositorioRoom {
        val db = AgroValleDatabase.obtenerInstanciaInicializada()
        return DespachoRepositorioRoom(parihuelaDao, db.despachoDao())
    }

    override suspend fun obtenerParihuelaPorCodigo(codigo: String): ParihuelaDespacho? =
        obtenerRoom().obtenerParihuelaPorCodigo(codigo)

    override suspend fun estaParihuelaCargada(codigo: String): Boolean =
        obtenerRoom().estaParihuelaCargada(codigo)

    override suspend fun registrarCargaParihuela(registro: RegistroCargaParihuela) =
        obtenerRoom().registrarCargaParihuela(registro)

    override suspend fun quitarCargaParihuela(codigoParihuela: String, placaFurgon: String): Boolean =
        obtenerRoom().quitarCargaParihuela(codigoParihuela, placaFurgon)

    override suspend fun obtenerParihuelasCargadas(placaFurgon: String): List<RegistroCargaParihuela> =
        obtenerRoom().obtenerParihuelasCargadas(placaFurgon)

    override suspend fun limpiarCargasEnCurso(placaFurgon: String) =
        obtenerRoom().limpiarCargasEnCurso(placaFurgon)
}
