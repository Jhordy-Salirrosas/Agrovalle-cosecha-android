package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.savedstate.SavedStateRegistryOwner
import com.agrovalle.cosecha.data.repository.RegistroSincronizacion
import com.agrovalle.cosecha.data.repository.ResumenSincronizacion
import com.agrovalle.cosecha.data.repository.SincronizacionRepositorio
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Estado general del proceso de sincronización en el cierre de turno (AGV-013).
 */
enum class EstadoProcesoSincronizacion {
    INACTIVO,
    SINCRONIZANDO,
    COMPLETADO,
    CON_ERRORES
}

/**
 * Estado observable de la pantalla de cierre de turno y sincronización (AGV-013).
 */
data class EstadoSincronizacionUi(
    val operador: String = "",
    val jornada: String = "",
    val fundo: String = "",
    val conteoPendientes: Int = 0,
    val conteoSubidos: Int = 0,
    val conteoFallidos: Int = 0,
    val estadoProceso: EstadoProcesoSincronizacion = EstadoProcesoSincronizacion.INACTIVO,
    val registros: List<RegistroSincronizacion> = emptyList(),
    val mensajeEstado: String = "Listo para sincronizar los registros del turno."
) {
    val hayPendientes: Boolean
        get() = conteoPendientes > 0

    val hayFallidos: Boolean
        get() = conteoFallidos > 0

    val totalRegistros: Int
        get() = conteoPendientes + conteoSubidos + conteoFallidos
}

/**
 * ViewModel para la pantalla de cierre de turno y sincronización (AGV-013).
 *
 * Sigue el patrón del curso:
 * - StateFlow inmutable expuesto desde MutableStateFlow privado.
 * - Actualizaciones mediante `update { anterior -> ... }`.
 * - Persistencia de conteos (pendientes, subidos, fallidos) y estado en [SavedStateHandle].
 */
class CierreSincronizacionViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val repositorio: SincronizacionRepositorio
) : ViewModel() {

    private val _estadoSincronizacion: MutableStateFlow<EstadoSincronizacionUi> = MutableStateFlow(
        EstadoSincronizacionUi(
            operador = savedStateHandle.get<String>(CLAVE_OPERADOR).orEmpty(),
            jornada = savedStateHandle.get<String>(CLAVE_JORNADA).orEmpty(),
            fundo = savedStateHandle.get<String>(CLAVE_FUNDO).orEmpty(),
            conteoPendientes = savedStateHandle.get<Int>(CLAVE_PENDIENTES) ?: 0,
            conteoSubidos = savedStateHandle.get<Int>(CLAVE_SUBIDOS) ?: 0,
            conteoFallidos = savedStateHandle.get<Int>(CLAVE_FALLIDOS) ?: 0,
            estadoProceso = savedStateHandle.get<String>(CLAVE_ESTADO_PROCESO)
                ?.let { nombre ->
                    EstadoProcesoSincronizacion.values().firstOrNull { it.name == nombre }
                }
                ?: EstadoProcesoSincronizacion.INACTIVO
        )
    )
    val estadoSincronizacion: StateFlow<EstadoSincronizacionUi>
        get() = _estadoSincronizacion.asStateFlow()

    fun configurarContextoTurno(operador: String, jornada: String, fundo: String) {
        val operadorLimpio = operador.trim()
        val jornadaLimpia = jornada.trim()
        val fundoLimpio = fundo.trim()
        savedStateHandle[CLAVE_OPERADOR] = operadorLimpio
        savedStateHandle[CLAVE_JORNADA] = jornadaLimpia
        savedStateHandle[CLAVE_FUNDO] = fundoLimpio
        _estadoSincronizacion.update { anterior ->
            anterior.copy(
                operador = operadorLimpio,
                jornada = jornadaLimpia,
                fundo = fundoLimpio
            )
        }
    }

    fun cargarResumen() {
        viewModelScope.launch {
            procesarCargaResumen()
        }
    }

    suspend fun procesarCargaResumen(): ResumenSincronizacion {
        val resumen = repositorio.obtenerResumenSincronizacion()
        val estado = when {
            resumen.fallidos > 0 -> EstadoProcesoSincronizacion.CON_ERRORES
            resumen.pendientes == 0 && resumen.subidos > 0 -> EstadoProcesoSincronizacion.COMPLETADO
            else -> EstadoProcesoSincronizacion.INACTIVO
        }
        val mensaje = when {
            resumen.fallidos > 0 ->
                "Hay ${resumen.fallidos} registro(s) fallido(s) que requieren reintento."
            resumen.pendientes > 0 ->
                "Hay ${resumen.pendientes} registro(s) pendiente(s) por sincronizar."
            resumen.subidos > 0 ->
                "Todos los registros del turno (${resumen.subidos}) están sincronizados."
            else -> "No hay registros pendientes de sincronización en este turno."
        }
        aplicarResumen(resumen, estado, mensaje)
        return resumen
    }

    fun sincronizarAhora() {
        viewModelScope.launch {
            procesarSincronizacion()
        }
    }

    suspend fun procesarSincronizacion(): ResumenSincronizacion {
        actualizarEstadoProceso(
            EstadoProcesoSincronizacion.SINCRONIZANDO,
            "Sincronizando registros pendientes..."
        )
        val resumen = repositorio.ejecutarSincronizacionPendientes()
        val estadoFinal = if (resumen.fallidos > 0) {
            EstadoProcesoSincronizacion.CON_ERRORES
        } else {
            EstadoProcesoSincronizacion.COMPLETADO
        }
        val mensaje = if (resumen.fallidos > 0) {
            "Sincronización finalizada con ${resumen.fallidos} fallo(s). Puede reintentar los fallidos."
        } else {
            "Sincronización completada: ${resumen.subidos} subido(s), 0 pendientes."
        }
        aplicarResumen(resumen, estadoFinal, mensaje)
        return resumen
    }

    fun reintentarFallidos() {
        viewModelScope.launch {
            procesarReintentoFallidos()
        }
    }

    suspend fun procesarReintentoFallidos(): ResumenSincronizacion {
        actualizarEstadoProceso(
            EstadoProcesoSincronizacion.SINCRONIZANDO,
            "Reintentando registros fallidos..."
        )
        val resumen = repositorio.reintentarRegistrosFallidos()
        val estadoFinal = if (resumen.fallidos > 0) {
            EstadoProcesoSincronizacion.CON_ERRORES
        } else {
            EstadoProcesoSincronizacion.COMPLETADO
        }
        val mensaje = if (resumen.fallidos > 0) {
            "Aún quedan ${resumen.fallidos} registro(s) con error tras el reintento."
        } else {
            "Reintento exitoso: todos los registros fallidos fueron subidos (${resumen.subidos} en total)."
        }
        aplicarResumen(resumen, estadoFinal, mensaje)
        return resumen
    }

    /**
     * Actualiza el estado visible desde los eventos reales de [androidx.work.WorkInfo].
     */
    fun notificarEstadoWorker(estado: EstadoProcesoSincronizacion, mensaje: String) {
        actualizarEstadoProceso(estado, mensaje)
    }

    private fun actualizarEstadoProceso(
        estado: EstadoProcesoSincronizacion,
        mensaje: String
    ) {
        savedStateHandle[CLAVE_ESTADO_PROCESO] = estado.name
        _estadoSincronizacion.update { anterior ->
            anterior.copy(
                estadoProceso = estado,
                mensajeEstado = mensaje
            )
        }
    }

    private fun aplicarResumen(
        resumen: ResumenSincronizacion,
        estado: EstadoProcesoSincronizacion,
        mensaje: String
    ) {
        savedStateHandle[CLAVE_PENDIENTES] = resumen.pendientes
        savedStateHandle[CLAVE_SUBIDOS] = resumen.subidos
        savedStateHandle[CLAVE_FALLIDOS] = resumen.fallidos
        savedStateHandle[CLAVE_ESTADO_PROCESO] = estado.name
        _estadoSincronizacion.update { anterior ->
            anterior.copy(
                conteoPendientes = resumen.pendientes,
                conteoSubidos = resumen.subidos,
                conteoFallidos = resumen.fallidos,
                estadoProceso = estado,
                registros = resumen.registros,
                mensajeEstado = mensaje
            )
        }
    }

    companion object {
        const val CLAVE_OPERADOR = "sync_operador"
        const val CLAVE_JORNADA = "sync_jornada"
        const val CLAVE_FUNDO = "sync_fundo"
        const val CLAVE_PENDIENTES = "sync_conteo_pendientes"
        const val CLAVE_SUBIDOS = "sync_conteo_subidos"
        const val CLAVE_FALLIDOS = "sync_conteo_fallidos"
        const val CLAVE_ESTADO_PROCESO = "sync_estado_proceso"
    }
}

/**
 * Factory para crear [CierreSincronizacionViewModel] con [SavedStateHandle] y [SincronizacionRepositorio].
 */
class CierreSincronizacionViewModelFactory(
    owner: SavedStateRegistryOwner,
    private val repositorio: SincronizacionRepositorio
) : AbstractSavedStateViewModelFactory(owner, null) {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        key: String,
        modelClass: Class<T>,
        handle: SavedStateHandle
    ): T {
        if (modelClass.isAssignableFrom(CierreSincronizacionViewModel::class.java)) {
            return CierreSincronizacionViewModel(handle, repositorio) as T
        }
        throw IllegalArgumentException("Clase ViewModel desconocida: ${modelClass.name}")
    }
}
