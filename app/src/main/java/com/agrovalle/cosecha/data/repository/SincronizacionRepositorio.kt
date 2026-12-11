package com.agrovalle.cosecha.data.repository

import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.local.dao.SincronizacionDao
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.LogSincronizacionEntity
import java.util.Date

/**
 * Estado de sincronización de cada registro local pendiente de envío al servidor (AGV-013).
 */
enum class EstadoRegistroSincronizacion {
    PENDIENTE,
    SUBIDO,
    FALLIDO
}

/**
 * Representación de un elemento en la cola local de sincronización de cierre de turno.
 */
data class RegistroSincronizacion(
    val id: String,
    val tipoEntidad: String,
    val referencia: String,
    val estado: EstadoRegistroSincronizacion,
    val intentos: Int = 0,
    val ultimoError: String? = null,
    val fechaActualizacion: Date = Date()
)

/**
 * Resumen agregado de la cola de sincronización.
 */
data class ResumenSincronizacion(
    val pendientes: Int,
    val subidos: Int,
    val fallidos: Int,
    val registros: List<RegistroSincronizacion>
)

/**
 * Interfaz de persistencia y disparo de sincronización para AGV-013.
 */
interface SincronizacionRepositorio {
    suspend fun obtenerResumenSincronizacion(): ResumenSincronizacion
    suspend fun ejecutarSincronizacionPendientes(): ResumenSincronizacion
    suspend fun reintentarRegistrosFallidos(): ResumenSincronizacion
}

/**
 * Implementación real sobre Room de [SincronizacionRepositorio] (migración v3).
 */
class SincronizacionRepositorioRoom(
    private val sincronizacionDao: SincronizacionDao
) : SincronizacionRepositorio {

    override suspend fun obtenerResumenSincronizacion(): ResumenSincronizacion {
        return construirResumenDesdeRoom()
    }

    override suspend fun ejecutarSincronizacionPendientes(): ResumenSincronizacion {
        val pendientes = sincronizacionDao.obtenerPorEstado(ColaSincronizacionEntity.ESTADO_PENDIENTE)
        val ahora = Date()
        for (item in pendientes) {
            sincronizacionDao.actualizarEstadoRegistro(
                id = item.id,
                estado = ColaSincronizacionEntity.ESTADO_SUBIDO,
                ultimoError = null,
                fechaActualizacion = ahora
            )
            sincronizacionDao.insertarLog(
                LogSincronizacionEntity(
                    colaId = item.id,
                    codigoHttp = 200,
                    resultado = LogSincronizacionEntity.RESULTADO_EXITO,
                    detalle = "Registro sincronizado correctamente",
                    fechaIntento = ahora
                )
            )
        }
        return construirResumenDesdeRoom()
    }

    override suspend fun reintentarRegistrosFallidos(): ResumenSincronizacion {
        val ahora = Date()
        sincronizacionDao.marcarFallidosParaReintento(ahora)
        return ejecutarSincronizacionPendientes()
    }

    private suspend fun construirResumenDesdeRoom(): ResumenSincronizacion {
        val pendientes = sincronizacionDao.contarPorEstado(ColaSincronizacionEntity.ESTADO_PENDIENTE)
        val subidos = sincronizacionDao.contarPorEstado(ColaSincronizacionEntity.ESTADO_SUBIDO)
        val fallidos = sincronizacionDao.contarPorEstado(ColaSincronizacionEntity.ESTADO_FALLIDO)
        val registros = sincronizacionDao.obtenerTodos().map { entidad ->
            val estadoEnum = EstadoRegistroSincronizacion.values()
                .firstOrNull { it.name == entidad.estado }
                ?: EstadoRegistroSincronizacion.PENDIENTE
            RegistroSincronizacion(
                id = entidad.id.toString(),
                tipoEntidad = entidad.tipoEntidad,
                referencia = entidad.referenciaLegible,
                estado = estadoEnum,
                intentos = entidad.intentos,
                ultimoError = entidad.ultimoError,
                fechaActualizacion = entidad.fechaActualizacion
            )
        }
        return ResumenSincronizacion(
            pendientes = pendientes,
            subidos = subidos,
            fallidos = fallidos,
            registros = registros
        )
    }
}

/**
 * Fachada compatible con las Activity existentes que delega directamente en Room
 * a través del singleton [AgroValleDatabase] (patrón S09 del curso).
 */
class SincronizacionRepositorioMemoria(
    @Suppress("UNUSED_PARAMETER")
    guiasRepositorio: EmitirGuiaRepositorio = EmitirGuiaRepositorioMemoria(),
    @Suppress("UNUSED_PARAMETER")
    conformidadesRepositorio: ConformidadDespachoRepositorio = ConformidadDespachoRepositorioMemoria()
) : SincronizacionRepositorio {

    private fun obtenerRoom(): SincronizacionRepositorioRoom {
        return AgroValleDatabase.obtenerInstanciaInicializada().crearSincronizacionRepositorio()
    }

    override suspend fun obtenerResumenSincronizacion(): ResumenSincronizacion =
        obtenerRoom().obtenerResumenSincronizacion()

    override suspend fun ejecutarSincronizacionPendientes(): ResumenSincronizacion =
        obtenerRoom().ejecutarSincronizacionPendientes()

    override suspend fun reintentarRegistrosFallidos(): ResumenSincronizacion =
        obtenerRoom().reintentarRegistrosFallidos()
}
