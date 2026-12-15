package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.savedstate.SavedStateRegistryOwner
import com.agrovalle.cosecha.data.repository.EmitirGuiaRepositorio
import com.agrovalle.cosecha.data.repository.GuiaElectronicaDespacho
import com.agrovalle.cosecha.data.repository.MedicionTermica
import com.agrovalle.cosecha.data.repository.RegistroConformidadDespacho
import com.agrovalle.cosecha.data.repository.TipoConformidad
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Resultado de intentar emitir la guía electrónica con precinto (AGV-017).
 */
sealed class ResultadoEmisionGuia {
    abstract val mensaje: String
    abstract val esExitoso: Boolean

    data class Emitida(
        val guia: GuiaElectronicaDespacho,
        val constanciaTexto: String,
        override val mensaje: String
    ) : ResultadoEmisionGuia() {
        override val esExitoso: Boolean = true
    }

    data class BloqueadaSinTermico(
        override val mensaje: String
    ) : ResultadoEmisionGuia() {
        override val esExitoso: Boolean = false
    }

    data class BloqueadaSinConformidad(
        override val mensaje: String
    ) : ResultadoEmisionGuia() {
        override val esExitoso: Boolean = false
    }

    data class BloqueadaSinPrecinto(
        override val mensaje: String
    ) : ResultadoEmisionGuia() {
        override val esExitoso: Boolean = false
    }
}

/**
 * Estado observable de la pantalla Emitir Guía Electrónica (AGV-017).
 */
data class EstadoEmitirGuiaUi(
    val placaFurgon: String = "",
    val operador: String = "",
    val conteoParihuelas: Int = 0,
    val numeroPrecinto: String = "",
    val errorPrecinto: String? = null,
    val medicionTermica: MedicionTermica? = null,
    val conformidad: RegistroConformidadDespacho? = null,
    val guiaEmitida: GuiaElectronicaDespacho? = null,
    val constanciaTexto: String = "",
    val ultimoResultado: ResultadoEmisionGuia? = null
) {
    val tieneTermicoCompleto: Boolean
        get() = medicionTermica != null

    val tieneConformidad: Boolean
        get() = conformidad != null

    val puedeEmitir: Boolean
        get() = tieneTermicoCompleto && tieneConformidad && numeroPrecinto.trim().isNotEmpty()
}

/**
 * ViewModel para la emisión de guía electrónica con precinto y constancia interna (AGV-017).
 *
 * Sigue el patrón del curso:
 * - StateFlow inmutable expuesto desde MutableStateFlow privado.
 * - Actualizaciones mediante `update { anterior -> ... }`.
 * - Persistencia de datos clave en [SavedStateHandle].
 */
class EmitirGuiaViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val repositorio: EmitirGuiaRepositorio
) : ViewModel() {

    private val _estadoGuia: MutableStateFlow<EstadoEmitirGuiaUi> = MutableStateFlow(
        EstadoEmitirGuiaUi(
            placaFurgon = savedStateHandle.get<String>(CLAVE_PLACA_FURGON).orEmpty(),
            operador = savedStateHandle.get<String>(CLAVE_OPERADOR).orEmpty(),
            conteoParihuelas = savedStateHandle.get<Int>(CLAVE_CONTEO_PARIHUELAS) ?: 0,
            numeroPrecinto = savedStateHandle.get<String>(CLAVE_NUMERO_PRECINTO).orEmpty(),
            constanciaTexto = savedStateHandle.get<String>(CLAVE_CONSTANCIA_TEXTO).orEmpty()
        )
    )
    val estadoGuia: StateFlow<EstadoEmitirGuiaUi>
        get() = _estadoGuia.asStateFlow()

    fun configurarContextoGuia(
        placaFurgon: String,
        operador: String,
        conteoParihuelas: Int
    ) {
        val placaLimpia = placaFurgon.trim().ifEmpty { DespachoViewModel.PLACA_POR_DEFECTO }
        val operadorLimpio = operador.trim()
        savedStateHandle[CLAVE_PLACA_FURGON] = placaLimpia
        savedStateHandle[CLAVE_OPERADOR] = operadorLimpio
        savedStateHandle[CLAVE_CONTEO_PARIHUELAS] = conteoParihuelas.coerceAtLeast(0)
        _estadoGuia.update { anterior ->
            anterior.copy(
                placaFurgon = placaLimpia,
                operador = operadorLimpio,
                conteoParihuelas = conteoParihuelas.coerceAtLeast(0)
            )
        }
    }

    fun cargarRequisitosDespacho() {
        viewModelScope.launch {
            procesarCargaRequisitos()
        }
    }

    suspend fun procesarCargaRequisitos() {
        val actual = _estadoGuia.value
        val placa = actual.placaFurgon.ifBlank { DespachoViewModel.PLACA_POR_DEFECTO }
        val medicion = repositorio.obtenerUltimaMedicionTermica(placa)
        val conformidad = repositorio.obtenerUltimaConformidad(placa)
        val conteoEfectivo = if (actual.conteoParihuelas > 0) {
            actual.conteoParihuelas
        } else {
            conformidad?.conteoParihuelas ?: 0
        }
        savedStateHandle[CLAVE_CONTEO_PARIHUELAS] = conteoEfectivo
        _estadoGuia.update { anterior ->
            anterior.copy(
                conteoParihuelas = conteoEfectivo,
                medicionTermica = medicion,
                conformidad = conformidad
            )
        }
    }

    fun actualizarNumeroPrecinto(precinto: String) {
        savedStateHandle[CLAVE_NUMERO_PRECINTO] = precinto
        _estadoGuia.update { anterior ->
            anterior.copy(
                numeroPrecinto = precinto,
                errorPrecinto = if (precinto.trim().isNotEmpty()) null else anterior.errorPrecinto
            )
        }
    }

    fun emitirGuiaElectronica() {
        viewModelScope.launch {
            procesarEmisionGuia()
        }
    }

    suspend fun procesarEmisionGuia(ahora: Date = Date()): ResultadoEmisionGuia {
        val actual = _estadoGuia.value
        val placa = actual.placaFurgon.ifBlank { DespachoViewModel.PLACA_POR_DEFECTO }

        // Refresca requisitos desde repositorio antes de validar el bloqueo
        val medicion = actual.medicionTermica ?: repositorio.obtenerUltimaMedicionTermica(placa)
        val conformidad = actual.conformidad ?: repositorio.obtenerUltimaConformidad(placa)

        if (medicion == null) {
            val resultado = ResultadoEmisionGuia.BloqueadaSinTermico(
                mensaje = "Emisión bloqueada: falta completar el control térmico de pulpa (3 puntos) para el furgón $placa."
            )
            _estadoGuia.update { anterior ->
                anterior.copy(
                    medicionTermica = null,
                    conformidad = conformidad,
                    ultimoResultado = resultado
                )
            }
            return resultado
        }

        if (conformidad == null) {
            val resultado = ResultadoEmisionGuia.BloqueadaSinConformidad(
                mensaje = "Emisión bloqueada: falta registrar la conformidad del despacho para el furgón $placa."
            )
            _estadoGuia.update { anterior ->
                anterior.copy(
                    medicionTermica = medicion,
                    conformidad = null,
                    ultimoResultado = resultado
                )
            }
            return resultado
        }

        val precintoLimpio = actual.numeroPrecinto.trim()
        if (precintoLimpio.isEmpty()) {
            val mensajeError = "Debe ingresar el número de precinto del furgón para emitir la guía electrónica."
            val resultado = ResultadoEmisionGuia.BloqueadaSinPrecinto(mensajeError)
            _estadoGuia.update { anterior ->
                anterior.copy(
                    medicionTermica = medicion,
                    conformidad = conformidad,
                    errorPrecinto = mensajeError,
                    ultimoResultado = resultado
                )
            }
            return resultado
        }

        val numeroGuia = repositorio.generarSiguienteNumeroGuia(ahora)
        val conteoFinal = if (actual.conteoParihuelas > 0) {
            actual.conteoParihuelas
        } else {
            conformidad.conteoParihuelas
        }
        val operadorFinal = actual.operador.ifBlank { conformidad.operador }

        val guia = GuiaElectronicaDespacho(
            numeroGuia = numeroGuia,
            numeroPrecinto = precintoLimpio,
            placaFurgon = placa,
            operador = operadorFinal,
            conteoParihuelas = conteoFinal,
            temperaturaPromedio = medicion.temperaturaPromedio,
            tipoConformidad = conformidad.tipoConformidad,
            motivoExcepcion = conformidad.motivoExcepcion,
            firmaResponsable = conformidad.firmaResponsable,
            firmaBase64 = conformidad.firmaBase64,
            fechaHoraEmision = ahora
        )
        repositorio.guardarGuiaEmitida(guia)

        val constancia = generarConstanciaDespacho(guia)
        savedStateHandle[CLAVE_NUMERO_GUIA] = numeroGuia
        savedStateHandle[CLAVE_CONSTANCIA_TEXTO] = constancia

        val resultado = ResultadoEmisionGuia.Emitida(
            guia = guia,
            constanciaTexto = constancia,
            mensaje = "Guía electrónica $numeroGuia emitida con precinto $precintoLimpio."
        )
        _estadoGuia.update { anterior ->
            anterior.copy(
                conteoParihuelas = conteoFinal,
                medicionTermica = medicion,
                conformidad = conformidad,
                errorPrecinto = null,
                guiaEmitida = guia,
                constanciaTexto = constancia,
                ultimoResultado = resultado
            )
        }
        return resultado
    }

    fun consumirUltimoResultado() {
        _estadoGuia.update { anterior ->
            anterior.copy(ultimoResultado = null)
        }
    }

    fun generarConstanciaDespacho(guia: GuiaElectronicaDespacho): String {
        val formatoFecha = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        val textoConformidad = if (guia.tipoConformidad == TipoConformidad.CONFORME_EXCEPCION) {
            "CONFORME POR EXCEPCIÓN (${guia.motivoExcepcion.orEmpty()})"
        } else {
            "CONFORME NORMAL"
        }
        val estadoFirma = if (!guia.firmaBase64.isNullOrBlank()) {
            "${guia.firmaResponsable} (firma manuscrita adjunta)"
        } else {
            guia.firmaResponsable
        }
        return buildString {
            appendLine("CONSTANCIA DE DESPACHO INTERNO — AGROVALLE")
            appendLine("Guía Electrónica: ${guia.numeroGuia}")
            appendLine("N° de Precinto: ${guia.numeroPrecinto}")
            appendLine("Furgón: ${guia.placaFurgon}")
            appendLine("Parihuelas cargadas: ${guia.conteoParihuelas}")
            appendLine("Temperatura promedio de pulpa: ${"%.1f".format(guia.temperaturaPromedio)} °C")
            appendLine("Conformidad: $textoConformidad")
            appendLine("Responsable / Firma: $estadoFirma")
            append("Emisión: ${formatoFecha.format(guia.fechaHoraEmision)}")
        }
    }

    companion object {
        const val CLAVE_PLACA_FURGON = "guia_placa_furgon"
        const val CLAVE_OPERADOR = "guia_operador"
        const val CLAVE_CONTEO_PARIHUELAS = "guia_conteo_parihuelas"
        const val CLAVE_NUMERO_PRECINTO = "guia_numero_precinto"
        const val CLAVE_NUMERO_GUIA = "guia_numero_emitida"
        const val CLAVE_CONSTANCIA_TEXTO = "guia_constancia_texto"
    }
}

/**
 * Factory para crear [EmitirGuiaViewModel] con [SavedStateHandle] y [EmitirGuiaRepositorio].
 */
class EmitirGuiaViewModelFactory(
    owner: SavedStateRegistryOwner,
    private val repositorio: EmitirGuiaRepositorio
) : AbstractSavedStateViewModelFactory(owner, null) {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        key: String,
        modelClass: Class<T>,
        handle: SavedStateHandle
    ): T {
        if (modelClass.isAssignableFrom(EmitirGuiaViewModel::class.java)) {
            return EmitirGuiaViewModel(handle, repositorio) as T
        }
        throw IllegalArgumentException("Clase ViewModel desconocida: ${modelClass.name}")
    }
}
