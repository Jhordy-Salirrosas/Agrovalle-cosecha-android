package com.agrovalle.cosecha.data.repository

import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.local.dao.SincronizacionDao
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.remote.ClienteSincronizacion
import com.agrovalle.cosecha.data.remote.ClienteSincronizacionHttp
import com.agrovalle.cosecha.data.remote.ConfiguracionSincronizacion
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
 * Implementación real sobre Room + [ProcesadorColaSincronizacion] de [SincronizacionRepositorio].
 */
class SincronizacionRepositorioRoom(
    private val sincronizacionDao: SincronizacionDao,
    private val clienteSincronizacion: ClienteSincronizacion = ClienteSincronizacionHttp(),
    private val endpointUrl: String = ConfiguracionSincronizacion.ENDPOINT_POR_DEFECTO,
    private val tokenJwt: String? = null
) : SincronizacionRepositorio {

    override suspend fun obtenerResumenSincronizacion(): ResumenSincronizacion {
        return construirResumenDesdeRoom()
    }

    override suspend fun ejecutarSincronizacionPendientes(): ResumenSincronizacion {
        val procesador = ProcesadorColaSincronizacion(sincronizacionDao, clienteSincronizacion)
        procesador.procesarPendientes(
            endpointUrl = endpointUrl,
            tokenJwt = tokenJwt,
            ahora = Date()
        )
        return construirResumenDesdeRoom()
    }

    override suspend fun reintentarRegistrosFallidos(): ResumenSincronizacion {
        sincronizacionDao.marcarFallidosParaReintento(Date())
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
 * Fachada compatible que delega directamente en Room a través del singleton [AgroValleDatabase].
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
