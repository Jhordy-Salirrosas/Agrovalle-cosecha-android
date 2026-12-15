package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.savedstate.SavedStateRegistryOwner
import com.agrovalle.cosecha.data.repository.ControlTermicoRepositorio
import com.agrovalle.cosecha.data.repository.MedicionTermica
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Date

/**
 * Resultado de intentar registrar o avanzar en el control térmico (AGV-011).
 */
sealed class ResultadoControlTermico {
    abstract val mensaje: String
    abstract val esExitoso: Boolean

    data class GuardadoExitoso(
        val medicion: MedicionTermica,
        override val mensaje: String
    ) : ResultadoControlTermico() {
        override val esExitoso: Boolean = true
    }

    data class BloqueadoPuntosFaltantes(
        val puntosFaltantes: List<Int>,
        override val mensaje: String
    ) : ResultadoControlTermico() {
        override val esExitoso: Boolean = false
    }

    data class RechazadoFueraDeRango(
        val numeroPunto: Int,
        val valorIngresado: String,
        override val mensaje: String
    ) : ResultadoControlTermico() {
        override val esExitoso: Boolean = false
    }

    /**
     * Bloqueado porque algún punto es ≥ 28 °C (temperatura crítica, AGV-011 escenario 2)
     * y no se ingresó una observación obligatoria que lo justifique.
     */
    data class BloqueadoSinObservacionCritica(
        val temperaturaMaxima: Double,
        override val mensaje: String
    ) : ResultadoControlTermico() {
        override val esExitoso: Boolean = false
    }
}

/**
 * Estado observable del formulario térmico de 3 puntos (AGV-011).
 */
data class EstadoControlTermicoUi(
    val placaFurgon: String = "",
    val codigoParihuela: String = "",
    val operador: String = "",
    val temperaturaPunto1: Double? = null,
    val temperaturaPunto2: Double? = null,
    val temperaturaPunto3: Double? = null,
    val errorPunto1: String? = null,
    val errorPunto2: String? = null,
    val errorPunto3: String? = null,
    val observacion: String = "",
    val errorObservacion: String? = null,
    val ultimoResultado: ResultadoControlTermico? = null
) {
    val puntosCompletados: Int
        get() = listOf(temperaturaPunto1, temperaturaPunto2, temperaturaPunto3).count { it != null }

    val puedeAvanzar: Boolean
        get() = temperaturaPunto1 != null &&
            temperaturaPunto2 != null &&
            temperaturaPunto3 != null &&
            errorPunto1 == null &&
            errorPunto2 == null &&
            errorPunto3 == null

    val temperaturaPromedio: Double?
        get() {
            val p1 = temperaturaPunto1 ?: return null
            val p2 = temperaturaPunto2 ?: return null
            val p3 = temperaturaPunto3 ?: return null
            return (p1 + p2 + p3) / 3.0
        }

    /** Máximo de los 3 puntos (null si falta alguno). */
    val temperaturaMaxima: Double?
        get() {
            val p1 = temperaturaPunto1 ?: return null
            val p2 = temperaturaPunto2 ?: return null
            val p3 = temperaturaPunto3 ?: return null
            return maxOf(p1, p2, p3)
        }

    /** `true` cuando el máximo alcanza el umbral crítico de 28 °C (AGV-011 esc. 2). */
    val tieneAlertaCritica: Boolean
        get() = (temperaturaMaxima ?: Double.NEGATIVE_INFINITY) >=
            ControlTermicoViewModel.TEMPERATURA_CRITICA_C
}

/**
 * ViewModel para el registro de temperatura de pulpa en 3 puntos (AGV-011).
 *
 * Sigue el patrón del curso:
 * - StateFlow inmutable expuesto desde MutableStateFlow privado.
 * - Actualizaciones mediante `update { anterior -> ... }`.
 * - Persistencia del estado de los 3 puntos en [SavedStateHandle].
 */
class ControlTermicoViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val repositorio: ControlTermicoRepositorio
) : ViewModel() {

    private val _estadoTermico: MutableStateFlow<EstadoControlTermicoUi> = MutableStateFlow(
        EstadoControlTermicoUi(
            placaFurgon = savedStateHandle.get<String>(CLAVE_PLACA_FURGON).orEmpty(),
            codigoParihuela = savedStateHandle.get<String>(CLAVE_CODIGO_PARIHUELA).orEmpty(),
            operador = savedStateHandle.get<String>(CLAVE_OPERADOR).orEmpty(),
            temperaturaPunto1 = savedStateHandle.get<Double>(CLAVE_TEMP_PUNTO_1),
            temperaturaPunto2 = savedStateHandle.get<Double>(CLAVE_TEMP_PUNTO_2),
            temperaturaPunto3 = savedStateHandle.get<Double>(CLAVE_TEMP_PUNTO_3),
            observacion = savedStateHandle.get<String>(CLAVE_OBSERVACION).orEmpty()
        )
    )
    val estadoTermico: StateFlow<EstadoControlTermicoUi>
        get() = _estadoTermico.asStateFlow()

    fun configurarContextoTermico(
        placaFurgon: String,
        codigoParihuela: String,
        operador: String
    ) {
        val placaLimpia = placaFurgon.trim().ifEmpty { DespachoViewModel.PLACA_POR_DEFECTO }
        val codigoLimpio = codigoParihuela.trim()
        val operadorLimpio = operador.trim()
        savedStateHandle[CLAVE_PLACA_FURGON] = placaLimpia
        savedStateHandle[CLAVE_CODIGO_PARIHUELA] = codigoLimpio
        savedStateHandle[CLAVE_OPERADOR] = operadorLimpio
        _estadoTermico.update { anterior ->
            anterior.copy(
                placaFurgon = placaLimpia,
                codigoParihuela = codigoLimpio,
                operador = operadorLimpio
            )
        }
    }

    fun actualizarCodigoParihuela(codigoParihuela: String) {
        val codigoLimpio = codigoParihuela.trim()
        savedStateHandle[CLAVE_CODIGO_PARIHUELA] = codigoLimpio
        _estadoTermico.update { anterior ->
            anterior.copy(codigoParihuela = codigoLimpio)
        }
    }

    /**
     * Guarda la observación que justifica una temperatura crítica (≥ 28 °C) o una
     * anotación general del operador (AGV-011 escenario 2).
     */
    fun actualizarObservacion(observacion: String) {
        savedStateHandle[CLAVE_OBSERVACION] = observacion
        _estadoTermico.update { anterior ->
            anterior.copy(
                observacion = observacion,
                errorObservacion = if (observacion.trim().isNotEmpty()) null else anterior.errorObservacion
            )
        }
    }

    /**
     * Valida y registra la temperatura ingresada para el punto [numeroPunto] (1, 2 o 3).
     * Si el texto está vacío limpia el punto; si no es numérico o está fuera del rango
     * del termómetro ([TEMPERATURA_MINIMA_C] .. [TEMPERATURA_MAXIMA_C]), registra el error
     * y no guarda el valor como válido.
     */
    fun registrarTemperaturaPunto(numeroPunto: Int, textoTemperatura: String): ResultadoControlTermico? {
        require(numeroPunto in 1..3) { "El número de punto debe estar entre 1 y 3" }
        val textoLimpio = textoTemperatura.trim().replace(",", ".")

        if (textoLimpio.isEmpty()) {
            guardarPuntoEnEstado(numeroPunto, valor = null, error = null)
            return null
        }

        val valor = textoLimpio.toDoubleOrNull()
        if (valor == null || valor.isNaN() || valor.isInfinite()) {
            val mensajeError = "Punto $numeroPunto inválido: ingrese un número en °C (ej. 14.5)."
            guardarPuntoEnEstado(numeroPunto, valor = null, error = mensajeError)
            val resultado = ResultadoControlTermico.RechazadoFueraDeRango(
                numeroPunto = numeroPunto,
                valorIngresado = textoLimpio,
                mensaje = mensajeError
            )
            actualizarUltimoResultado(resultado)
            return resultado
        }

        if (valor < TEMPERATURA_MINIMA_C || valor > TEMPERATURA_MAXIMA_C) {
            val mensajeError =
                "Punto $numeroPunto fuera de rango ($valor °C). El termómetro admite entre $TEMPERATURA_MINIMA_C °C y $TEMPERATURA_MAXIMA_C °C."
            guardarPuntoEnEstado(numeroPunto, valor = null, error = mensajeError)
            val resultado = ResultadoControlTermico.RechazadoFueraDeRango(
                numeroPunto = numeroPunto,
                valorIngresado = textoLimpio,
                mensaje = mensajeError
            )
            actualizarUltimoResultado(resultado)
            return resultado
        }

        guardarPuntoEnEstado(numeroPunto, valor = valor, error = null)
        return null
    }

    fun guardarYAvanzar() {
        viewModelScope.launch {
            procesarGuardarYAvanzar()
        }
    }

    suspend fun procesarGuardarYAvanzar(ahora: Date = Date()): ResultadoControlTermico {
        val actual = _estadoTermico.value

        val primerErrorPunto = when {
            actual.errorPunto1 != null -> 1 to actual.errorPunto1
            actual.errorPunto2 != null -> 2 to actual.errorPunto2
            actual.errorPunto3 != null -> 3 to actual.errorPunto3
            else -> null
        }
        if (primerErrorPunto != null) {
            val resultado = ResultadoControlTermico.RechazadoFueraDeRango(
                numeroPunto = primerErrorPunto.first,
                valorIngresado = "",
                mensaje = primerErrorPunto.second
            )
            actualizarUltimoResultado(resultado)
            return resultado
        }

        val faltantes = mutableListOf<Int>()
        if (actual.temperaturaPunto1 == null) faltantes.add(1)
        if (actual.temperaturaPunto2 == null) faltantes.add(2)
        if (actual.temperaturaPunto3 == null) faltantes.add(3)

        if (faltantes.isNotEmpty()) {
            val etiquetas = faltantes.joinToString(", ") { "Punto $it" }
            val resultado = ResultadoControlTermico.BloqueadoPuntosFaltantes(
                puntosFaltantes = faltantes,
                mensaje = "No se puede avanzar: faltan lecturas en $etiquetas. Debe registrar los 3 puntos de temperatura de pulpa."
            )
            actualizarUltimoResultado(resultado)
            return resultado
        }

        val p1 = actual.temperaturaPunto1!!
        val p2 = actual.temperaturaPunto2!!
        val p3 = actual.temperaturaPunto3!!
        val promedio = (p1 + p2 + p3) / 3.0
        val maximo = maxOf(p1, p2, p3)
        val tieneAlerta = maximo >= TEMPERATURA_CRITICA_C
        val observacionLimpia = actual.observacion.trim()

        if (tieneAlerta && observacionLimpia.isEmpty()) {
            val mensajeError = "Temperatura crítica detectada (${"%.1f".format(maximo)} °C ≥ " +
                "${"%.1f".format(TEMPERATURA_CRITICA_C)} °C). Ingrese una observación obligatoria antes de avanzar."
            val resultado = ResultadoControlTermico.BloqueadoSinObservacionCritica(
                temperaturaMaxima = maximo,
                mensaje = mensajeError
            )
            _estadoTermico.update { anterior ->
                anterior.copy(
                    errorObservacion = mensajeError,
                    ultimoResultado = resultado
                )
            }
            return resultado
        }

        val placa = actual.placaFurgon.ifBlank { DespachoViewModel.PLACA_POR_DEFECTO }
        val codigoRef = actual.codigoParihuela.ifBlank { placa }

        val medicion = MedicionTermica(
            placaFurgon = placa,
            codigoParihuela = codigoRef,
            operador = actual.operador,
            temperaturaPunto1 = p1,
            temperaturaPunto2 = p2,
            temperaturaPunto3 = p3,
            temperaturaPromedio = promedio,
            temperaturaMaxima = maximo,
            alertaTermica = tieneAlerta,
            observacion = observacionLimpia.ifBlank { null },
            fechaHoraRegistro = ahora
        )
        repositorio.guardarMedicionTermica(medicion)

        val sufijoAlerta = if (tieneAlerta) {
            " ⚠ Alerta térmica: máximo ${"%.1f".format(maximo)} °C ≥ ${"%.1f".format(TEMPERATURA_CRITICA_C)} °C " +
                "(observación: $observacionLimpia)."
        } else {
            ""
        }
        val resultado = ResultadoControlTermico.GuardadoExitoso(
            medicion = medicion,
            mensaje = "Control térmico registrado (3/3 puntos). Promedio de pulpa: ${"%.1f".format(promedio)} °C.$sufijoAlerta"
        )
        _estadoTermico.update { anterior ->
            anterior.copy(
                errorObservacion = null,
                ultimoResultado = resultado
            )
        }
        return resultado
    }

    fun limpiarMediciones() {
        savedStateHandle.remove<Double>(CLAVE_TEMP_PUNTO_1)
        savedStateHandle.remove<Double>(CLAVE_TEMP_PUNTO_2)
        savedStateHandle.remove<Double>(CLAVE_TEMP_PUNTO_3)
        savedStateHandle.remove<String>(CLAVE_OBSERVACION)
        _estadoTermico.update { anterior ->
            anterior.copy(
                temperaturaPunto1 = null,
                temperaturaPunto2 = null,
                temperaturaPunto3 = null,
                errorPunto1 = null,
                errorPunto2 = null,
                errorPunto3 = null,
                observacion = "",
                errorObservacion = null,
                ultimoResultado = null
            )
        }
    }

    fun consumirUltimoResultado() {
        _estadoTermico.update { anterior ->
            anterior.copy(ultimoResultado = null)
        }
    }

    private fun guardarPuntoEnEstado(numeroPunto: Int, valor: Double?, error: String?) {
        val clave = when (numeroPunto) {
            1 -> CLAVE_TEMP_PUNTO_1
            2 -> CLAVE_TEMP_PUNTO_2
            else -> CLAVE_TEMP_PUNTO_3
        }
        if (valor == null) {
            savedStateHandle.remove<Double>(clave)
        } else {
            savedStateHandle[clave] = valor
        }

        _estadoTermico.update { anterior ->
            when (numeroPunto) {
                1 -> anterior.copy(temperaturaPunto1 = valor, errorPunto1 = error)
                2 -> anterior.copy(temperaturaPunto2 = valor, errorPunto2 = error)
                else -> anterior.copy(temperaturaPunto3 = valor, errorPunto3 = error)
            }
        }
    }

    private fun actualizarUltimoResultado(resultado: ResultadoControlTermico) {
        _estadoTermico.update { anterior ->
            anterior.copy(ultimoResultado = resultado)
        }
    }

    companion object {
        const val TEMPERATURA_MINIMA_C = -5.0
        const val TEMPERATURA_MAXIMA_C = 45.0

        /** Umbral de temperatura crítica (AGV-011 escenario 2). */
        const val TEMPERATURA_CRITICA_C = 28.0

        const val CLAVE_PLACA_FURGON = "termico_placa_furgon"
        const val CLAVE_CODIGO_PARIHUELA = "termico_codigo_parihuela"
        const val CLAVE_OPERADOR = "termico_operador"
        const val CLAVE_TEMP_PUNTO_1 = "termico_punto_1"
        const val CLAVE_TEMP_PUNTO_2 = "termico_punto_2"
        const val CLAVE_TEMP_PUNTO_3 = "termico_punto_3"
        const val CLAVE_OBSERVACION = "termico_observacion"
    }
}

/**
 * Factory para crear [ControlTermicoViewModel] con [SavedStateHandle] y [ControlTermicoRepositorio].
 */
class ControlTermicoViewModelFactory(
    owner: SavedStateRegistryOwner,
    private val repositorio: ControlTermicoRepositorio
) : AbstractSavedStateViewModelFactory(owner, null) {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        key: String,
        modelClass: Class<T>,
        handle: SavedStateHandle
    ): T {
        if (modelClass.isAssignableFrom(ControlTermicoViewModel::class.java)) {
            return ControlTermicoViewModel(handle, repositorio) as T
        }
        throw IllegalArgumentException("Clase ViewModel desconocida: ${modelClass.name}")
    }
}
