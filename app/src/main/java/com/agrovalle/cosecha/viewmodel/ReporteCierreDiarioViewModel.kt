package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.savedstate.SavedStateRegistryOwner
import com.agrovalle.cosecha.data.repository.CierreDiarioRepositorio
import com.agrovalle.cosecha.data.repository.ReporteCierreDiario
import com.agrovalle.cosecha.data.repository.ResumenVariedadCuartel
import com.agrovalle.cosecha.util.FilaDestajoOperador
import com.agrovalle.cosecha.util.GeneradorCsvCierreDiario
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Estado observable de la pantalla de Reporte de Cierre Diario (AGV-014).
 */
data class EstadoReporteCierreUi(
    val fechaCierre: String = "",
    val fundo: String = "",
    val jornada: String = "",
    val operador: String = "",
    val tarifaPorKilo: Double = ReporteCierreDiarioViewModel.TARIFA_POR_DEFECTO,
    val filasDestajo: List<FilaDestajoOperador> = emptyList(),
    val resumenVariedadCuartel: List<ResumenVariedadCuartel> = emptyList(),
    val totalJabas: Int = 0,
    val totalKilosNetos: Double = 0.0,
    val totalParihuelas: Int = 0,
    val totalMontoDestajo: Double = 0.0,
    val contenidoCsv: String = "",
    val cierreGuardado: Boolean = false,
    val mensajeEstado: String = "Cargando reporte de cierre diario..."
)

/**
 * ViewModel del Reporte de Cierre Diario y Exportación CSV (AGV-014).
 *
 * Sigue el patrón del curso:
 * - StateFlow inmutable expuesto desde MutableStateFlow privado.
 * - Actualizaciones mediante `update { anterior -> ... }`.
 * - Persistencia de contexto y tarifa en [SavedStateHandle].
 */
class ReporteCierreDiarioViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val repositorio: CierreDiarioRepositorio
) : ViewModel() {

    private val _estadoReporte: MutableStateFlow<EstadoReporteCierreUi> = MutableStateFlow(
        EstadoReporteCierreUi(
            fechaCierre = savedStateHandle.get<String>(CLAVE_FECHA_CIERRE) ?: fechaHoyIso(),
            fundo = savedStateHandle.get<String>(CLAVE_FUNDO).orEmpty(),
            jornada = savedStateHandle.get<String>(CLAVE_JORNADA).orEmpty(),
            operador = savedStateHandle.get<String>(CLAVE_OPERADOR).orEmpty(),
            tarifaPorKilo = savedStateHandle.get<Double>(CLAVE_TARIFA_KG) ?: TARIFA_POR_DEFECTO
        )
    )
    val estadoReporte: StateFlow<EstadoReporteCierreUi>
        get() = _estadoReporte.asStateFlow()

    fun configurarContexto(operador: String, jornada: String, fundo: String, fechaCierre: String? = null) {
        val fechaFinal = fechaCierre?.trim()?.ifBlank { fechaHoyIso() } ?: _estadoReporte.value.fechaCierre
        savedStateHandle[CLAVE_OPERADOR] = operador.trim()
        savedStateHandle[CLAVE_JORNADA] = jornada.trim()
        savedStateHandle[CLAVE_FUNDO] = fundo.trim()
        savedStateHandle[CLAVE_FECHA_CIERRE] = fechaFinal
        _estadoReporte.update { anterior ->
            anterior.copy(
                operador = operador.trim(),
                jornada = jornada.trim(),
                fundo = fundo.trim(),
                fechaCierre = fechaFinal
            )
        }
    }

    fun actualizarTarifaPorKilo(textoTarifa: String) {
        val valor = textoTarifa.trim().replace(",", ".").toDoubleOrNull() ?: return
        if (valor < 0.0) return
        savedStateHandle[CLAVE_TARIFA_KG] = valor
        _estadoReporte.update { anterior ->
            val filasActualizadas = anterior.filasDestajo.map { it.copy(tarifaPorKilo = valor) }
            val montoTotal = filasActualizadas.sumOf { it.montoDestajo }
            val csvActualizado = GeneradorCsvCierreDiario.generarCsvCierreDiario(
                anterior.fechaCierre,
                filasActualizadas
            )
            anterior.copy(
                tarifaPorKilo = valor,
                filasDestajo = filasActualizadas,
                totalMontoDestajo = montoTotal,
                contenidoCsv = csvActualizado
            )
        }
    }

    fun cargarReporteDiario(inicioDiaMs: Long? = null, finDiaMs: Long? = null) {
        viewModelScope.launch {
            val rango = if (inicioDiaMs != null && finDiaMs != null) {
                inicioDiaMs to finDiaMs
            } else {
                calcularRangoDiaActual()
            }
            procesarCargaReporte(rango.first, rango.second)
        }
    }

    suspend fun procesarCargaReporte(inicioDiaMs: Long, finDiaMs: Long): ReporteCierreDiario {
        val actual = _estadoReporte.value
        val reporte = repositorio.consultarReporteDelDia(
            fechaCierre = actual.fechaCierre.ifBlank { fechaHoyIso() },
            inicioDiaMs = inicioDiaMs,
            finDiaMs = finDiaMs,
            tarifaPorKilo = actual.tarifaPorKilo
        )

        val mensaje = if (reporte.filasDestajo.isEmpty()) {
            "Sin pesajes registrados para ${reporte.fechaCierre}. El CSV contendrá totales en 0."
        } else {
            "Reporte listo: ${reporte.filasDestajo.size} operador(es), ${reporte.totalJabas} jabas, ${"%.2f".format(Locale.US, reporte.totalKilosNetos)} kg."
        }

        _estadoReporte.update { anterior ->
            anterior.copy(
                filasDestajo = reporte.filasDestajo,
                resumenVariedadCuartel = reporte.resumenVariedadCuartel,
                totalJabas = reporte.totalJabas,
                totalKilosNetos = reporte.totalKilosNetos,
                totalParihuelas = reporte.totalParihuelas,
                totalMontoDestajo = reporte.totalMontoDestajo,
                contenidoCsv = reporte.contenidoCsv,
                mensajeEstado = mensaje
            )
        }
        return reporte
    }

    fun guardarCierreEnBd() {
        viewModelScope.launch {
            procesarGuardarCierre()
        }
    }

    suspend fun procesarGuardarCierre(ahora: Date = Date()): Long {
        val actual = _estadoReporte.value
        val csv = actual.contenidoCsv.ifBlank {
            GeneradorCsvCierreDiario.generarCsvCierreDiario(actual.fechaCierre, actual.filasDestajo)
        }
        val reporte = ReporteCierreDiario(
            fechaCierre = actual.fechaCierre,
            tarifaPorKilo = actual.tarifaPorKilo,
            filasDestajo = actual.filasDestajo,
            resumenVariedadCuartel = actual.resumenVariedadCuartel,
            totalJabas = actual.totalJabas,
            totalKilosNetos = actual.totalKilosNetos,
            totalParihuelas = actual.totalParihuelas,
            totalMontoDestajo = actual.totalMontoDestajo,
            contenidoCsv = csv
        )
        val cierreId = repositorio.guardarCierreDiario(
            reporte = reporte,
            fundo = actual.fundo,
            jornada = actual.jornada,
            operadorCierre = actual.operador,
            ahora = ahora
        )
        _estadoReporte.update { anterior ->
            anterior.copy(
                cierreGuardado = true,
                contenidoCsv = csv,
                mensajeEstado = "Cierre diario ${actual.fechaCierre} guardado y encolado para sincronización."
            )
        }
        return cierreId
    }

    fun obtenerCsvParaExportar(): String {
        val actual = _estadoReporte.value
        return actual.contenidoCsv.ifBlank {
            GeneradorCsvCierreDiario.generarCsvCierreDiario(actual.fechaCierre, actual.filasDestajo)
        }
    }

    private fun calcularRangoDiaActual(): Pair<Long, Long> {
        val inicio = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val fin = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
        return inicio to fin
    }

    private fun fechaHoyIso(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    companion object {
        const val TARIFA_POR_DEFECTO = 1.50
        const val CLAVE_FECHA_CIERRE = "reporte_fecha_cierre"
        const val CLAVE_FUNDO = "reporte_fundo"
        const val CLAVE_JORNADA = "reporte_jornada"
        const val CLAVE_OPERADOR = "reporte_operador"
        const val CLAVE_TARIFA_KG = "reporte_tarifa_kg"
    }
}

/**
 * Factory para crear [ReporteCierreDiarioViewModel] con [SavedStateHandle] y [CierreDiarioRepositorio].
 */
class ReporteCierreDiarioViewModelFactory(
    owner: SavedStateRegistryOwner,
    private val repositorio: CierreDiarioRepositorio
) : AbstractSavedStateViewModelFactory(owner, null) {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        key: String,
        modelClass: Class<T>,
        handle: SavedStateHandle
    ): T {
        if (modelClass.isAssignableFrom(ReporteCierreDiarioViewModel::class.java)) {
            return ReporteCierreDiarioViewModel(handle, repositorio) as T
        }
        throw IllegalArgumentException("Clase ViewModel desconocida: ${modelClass.name}")
    }
}
