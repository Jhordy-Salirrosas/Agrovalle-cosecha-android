package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.savedstate.SavedStateRegistryOwner
import com.agrovalle.cosecha.data.repository.ConformidadDespachoRepositorio
import com.agrovalle.cosecha.data.repository.RegistroConformidadDespacho
import com.agrovalle.cosecha.data.repository.TipoConformidad
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Date

/**
 * Resultado de validar o registrar la conformidad de un despacho (AGV-012).
 */
sealed class ResultadoConformidad {
    abstract val mensaje: String
    abstract val esExitoso: Boolean

    data class ListaParaConfirmar(
        val tipoConformidad: TipoConformidad,
        val motivoExcepcion: String?,
        override val mensaje: String
    ) : ResultadoConformidad() {
        override val esExitoso: Boolean = true
    }

    data class Registrada(
        val registro: RegistroConformidadDespacho,
        override val mensaje: String
    ) : ResultadoConformidad() {
        override val esExitoso: Boolean = true
    }

    data class BloqueadaSinMotivo(
        override val mensaje: String
    ) : ResultadoConformidad() {
        override val esExitoso: Boolean = false
    }

    /**
     * Bloqueado porque la conformidad NORMAL no incluye firma manuscrita
     * dibujada en el lienzo Canvas (AGV-012 criterio de aceptación).
     */
    data class BloqueadaSinFirma(
        override val mensaje: String
    ) : ResultadoConformidad() {
        override val esExitoso: Boolean = false
    }
}

/**
 * Estado observable del flujo de conformidad del despacho (AGV-012).
 */
data class EstadoConformidadUi(
    val placaFurgon: String = "",
    val operador: String = "",
    val conteoParihuelas: Int = 0,
    val temperaturaPromedio: Double? = null,
    val tipoConformidad: TipoConformidad = TipoConformidad.CONFORME_NORMAL,
    val motivoExcepcion: String = "",
    val firmaResponsable: String = "",
    val firmaBase64: String? = null,
    val errorMotivo: String? = null,
    val ultimoResultado: ResultadoConformidad? = null
) {
    val requiereMotivo: Boolean
        get() = tipoConformidad == TipoConformidad.CONFORME_EXCEPCION

    val tieneFirmaDibujada: Boolean
        get() = !firmaBase64.isNullOrBlank()

    val puedeConfirmar: Boolean
        get() {
            val motivoOk = !requiereMotivo || motivoExcepcion.trim().isNotEmpty()
            // La firma manuscrita es obligatoria en conformidad NORMAL (AGV-012).
            val firmaOk = requiereMotivo || tieneFirmaDibujada
            return motivoOk && firmaOk
        }

    companion object {
        /** Catálogo de motivos predefinidos para conformidad por excepción (AGV-012). */
        val MOTIVOS_EXCEPCION_PREDEFINIDOS: List<String> = listOf(
            "Faltaron parihuelas por retraso en pre-frío",
            "Rotura de precinto anterior reemplazada en campo",
            "Temperatura levemente elevada autorizada por jefe de campo",
            "Daño mecánico en una parihuela autorizado por calidad",
            "Carga parcial autorizada por planta receptora",
            "Otro (indicar en el motivo)"
        )
    }
}

/**
 * ViewModel para el flujo de conformidad normal y por excepción del despacho (AGV-012).
 *
 * Sigue el patrón del curso:
 * - StateFlow inmutable expuesto desde MutableStateFlow privado.
 * - Actualizaciones mediante `update { anterior -> ... }`.
 * - Persistencia del estado en [SavedStateHandle].
 */
class ConformidadDespachoViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val repositorio: ConformidadDespachoRepositorio
) : ViewModel() {

    private val _estadoConformidad: MutableStateFlow<EstadoConformidadUi> = MutableStateFlow(
        EstadoConformidadUi(
            placaFurgon = savedStateHandle.get<String>(CLAVE_PLACA_FURGON).orEmpty(),
            operador = savedStateHandle.get<String>(CLAVE_OPERADOR).orEmpty(),
            conteoParihuelas = savedStateHandle.get<Int>(CLAVE_CONTEO_PARIHUELAS) ?: 0,
            temperaturaPromedio = savedStateHandle.get<Double>(CLAVE_TEMP_PROMEDIO),
            tipoConformidad = savedStateHandle.get<String>(CLAVE_TIPO_CONFORMIDAD)
                ?.let { nombre -> TipoConformidad.values().firstOrNull { it.name == nombre } }
                ?: TipoConformidad.CONFORME_NORMAL,
            motivoExcepcion = savedStateHandle.get<String>(CLAVE_MOTIVO_EXCEPCION).orEmpty(),
            firmaResponsable = savedStateHandle.get<String>(CLAVE_FIRMA_RESPONSABLE).orEmpty(),
            firmaBase64 = savedStateHandle.get<String>(CLAVE_FIRMA_BASE64)
        )
    )
    val estadoConformidad: StateFlow<EstadoConformidadUi>
        get() = _estadoConformidad.asStateFlow()

    fun configurarDatosIniciales(
        placaFurgon: String,
        operador: String,
        conteoParihuelas: Int,
        temperaturaPromedio: Double?
    ) {
        val placaLimpia = placaFurgon.trim().ifEmpty { DespachoViewModel.PLACA_POR_DEFECTO }
        val operadorLimpio = operador.trim()
        savedStateHandle[CLAVE_PLACA_FURGON] = placaLimpia
        savedStateHandle[CLAVE_OPERADOR] = operadorLimpio
        savedStateHandle[CLAVE_CONTEO_PARIHUELAS] = conteoParihuelas.coerceAtLeast(0)
        if (temperaturaPromedio != null) {
            savedStateHandle[CLAVE_TEMP_PROMEDIO] = temperaturaPromedio
        } else {
            savedStateHandle.remove<Double>(CLAVE_TEMP_PROMEDIO)
        }
        _estadoConformidad.update { anterior ->
            anterior.copy(
                placaFurgon = placaLimpia,
                operador = operadorLimpio,
                conteoParihuelas = conteoParihuelas.coerceAtLeast(0),
                temperaturaPromedio = temperaturaPromedio
            )
        }
    }

    fun seleccionarTipoConformidad(tipo: TipoConformidad) {
        savedStateHandle[CLAVE_TIPO_CONFORMIDAD] = tipo.name
        _estadoConformidad.update { anterior ->
            anterior.copy(
                tipoConformidad = tipo,
                errorMotivo = if (tipo == TipoConformidad.CONFORME_NORMAL) null else anterior.errorMotivo
            )
        }
    }

    fun actualizarMotivoExcepcion(motivo: String) {
        savedStateHandle[CLAVE_MOTIVO_EXCEPCION] = motivo
        _estadoConformidad.update { anterior ->
            anterior.copy(
                motivoExcepcion = motivo,
                errorMotivo = if (motivo.trim().isNotEmpty()) null else anterior.errorMotivo
            )
        }
    }

    fun actualizarFirmaResponsable(firma: String) {
        savedStateHandle[CLAVE_FIRMA_RESPONSABLE] = firma
        _estadoConformidad.update { anterior ->
            anterior.copy(firmaResponsable = firma)
        }
    }

    fun actualizarFirmaBase64(firmaBase64: String?) {
        val limpia = firmaBase64?.trim()?.ifBlank { null }
        if (limpia == null) {
            savedStateHandle.remove<String>(CLAVE_FIRMA_BASE64)
        } else {
            savedStateHandle[CLAVE_FIRMA_BASE64] = limpia
        }
        _estadoConformidad.update { anterior ->
            anterior.copy(firmaBase64 = limpia)
        }
    }

    fun limpiarFirmaBase64() {
        actualizarFirmaBase64(null)
    }

    /**
     * Valida los datos antes de abrir el DialogFragment de confirmación (patrón S11).
     * Bloquea si se seleccionó conformidad por excepción sin motivo.
     */
    fun solicitarConfirmacion(): ResultadoConformidad {
        val actual = _estadoConformidad.value
        if (actual.tipoConformidad == TipoConformidad.CONFORME_EXCEPCION &&
            actual.motivoExcepcion.trim().isEmpty()
        ) {
            val mensajeError =
                "Debe ingresar un motivo obligatorio para registrar la conformidad por excepción."
            val resultado = ResultadoConformidad.BloqueadaSinMotivo(mensajeError)
            _estadoConformidad.update { anterior ->
                anterior.copy(
                    errorMotivo = mensajeError,
                    ultimoResultado = resultado
                )
            }
            return resultado
        }

        if (actual.tipoConformidad == TipoConformidad.CONFORME_NORMAL &&
            !actual.tieneFirmaDibujada
        ) {
            val mensajeError =
                "La conformidad normal exige firma manuscrita del responsable en el recuadro. Dibújela antes de confirmar."
            val resultado = ResultadoConformidad.BloqueadaSinFirma(mensajeError)
            _estadoConformidad.update { anterior ->
                anterior.copy(ultimoResultado = resultado)
            }
            return resultado
        }

        val motivoLimpio = if (actual.tipoConformidad == TipoConformidad.CONFORME_EXCEPCION) {
            actual.motivoExcepcion.trim()
        } else {
            null
        }
        val mensajeDialogo = if (actual.tipoConformidad == TipoConformidad.CONFORME_EXCEPCION) {
            "¿Confirma registrar conformidad POR EXCEPCIÓN para el furgón ${actual.placaFurgon}?\nMotivo: $motivoLimpio"
        } else {
            "¿Confirma registrar conformidad NORMAL para el furgón ${actual.placaFurgon}?"
        }
        val resultado = ResultadoConformidad.ListaParaConfirmar(
            tipoConformidad = actual.tipoConformidad,
            motivoExcepcion = motivoLimpio,
            mensaje = mensajeDialogo
        )
        _estadoConformidad.update { anterior ->
            anterior.copy(
                errorMotivo = null,
                ultimoResultado = resultado
            )
        }
        return resultado
    }

    fun confirmarRegistroConformidad() {
        viewModelScope.launch {
            procesarRegistroConformidad()
        }
    }

    suspend fun procesarRegistroConformidad(ahora: Date = Date()): ResultadoConformidad {
        val actual = _estadoConformidad.value
        val motivoLimpio = actual.motivoExcepcion.trim()

        if (actual.tipoConformidad == TipoConformidad.CONFORME_EXCEPCION && motivoLimpio.isEmpty()) {
            val mensajeError =
                "No se puede registrar conformidad por excepción sin indicar un motivo obligatorio."
            val resultado = ResultadoConformidad.BloqueadaSinMotivo(mensajeError)
            _estadoConformidad.update { anterior ->
                anterior.copy(
                    errorMotivo = mensajeError,
                    ultimoResultado = resultado
                )
            }
            return resultado
        }

        if (actual.tipoConformidad == TipoConformidad.CONFORME_NORMAL && !actual.tieneFirmaDibujada) {
            val mensajeError =
                "No se puede registrar conformidad normal sin la firma manuscrita del responsable."
            val resultado = ResultadoConformidad.BloqueadaSinFirma(mensajeError)
            _estadoConformidad.update { anterior ->
                anterior.copy(ultimoResultado = resultado)
            }
            return resultado
        }

        val placa = actual.placaFurgon.ifBlank { DespachoViewModel.PLACA_POR_DEFECTO }
        val firma = actual.firmaResponsable.trim().ifEmpty { actual.operador.ifBlank { "Operador de turno" } }
        val registro = RegistroConformidadDespacho(
            placaFurgon = placa,
            operador = actual.operador,
            conteoParihuelas = actual.conteoParihuelas,
            temperaturaPromedio = actual.temperaturaPromedio,
            tipoConformidad = actual.tipoConformidad,
            motivoExcepcion = if (actual.tipoConformidad == TipoConformidad.CONFORME_EXCEPCION) {
                motivoLimpio
            } else {
                null
            },
            firmaResponsable = firma,
            firmaBase64 = actual.firmaBase64,
            fechaHoraConformidad = ahora
        )
        repositorio.guardarConformidad(registro)

        val etiquetaTipo = if (actual.tipoConformidad == TipoConformidad.CONFORME_EXCEPCION) {
            "Conformidad por excepción registrada"
        } else {
            "Conformidad normal registrada"
        }
        val resultado = ResultadoConformidad.Registrada(
            registro = registro,
            mensaje = "$etiquetaTipo para el furgón $placa."
        )
        _estadoConformidad.update { anterior ->
            anterior.copy(
                errorMotivo = null,
                ultimoResultado = resultado
            )
        }
        return resultado
    }

    fun consumirUltimoResultado() {
        _estadoConformidad.update { anterior ->
            anterior.copy(ultimoResultado = null)
        }
    }

    companion object {
        const val CLAVE_PLACA_FURGON = "conformidad_placa_furgon"
        const val CLAVE_OPERADOR = "conformidad_operador"
        const val CLAVE_CONTEO_PARIHUELAS = "conformidad_conteo_parihuelas"
        const val CLAVE_TEMP_PROMEDIO = "conformidad_temp_promedio"
        const val CLAVE_TIPO_CONFORMIDAD = "conformidad_tipo"
        const val CLAVE_MOTIVO_EXCEPCION = "conformidad_motivo_excepcion"
        const val CLAVE_FIRMA_RESPONSABLE = "conformidad_firma_responsable"
        const val CLAVE_FIRMA_BASE64 = "conformidad_firma_base64"
    }
}

/**
 * Factory para crear [ConformidadDespachoViewModel] con [SavedStateHandle] y [ConformidadDespachoRepositorio].
 */
class ConformidadDespachoViewModelFactory(
    owner: SavedStateRegistryOwner,
    private val repositorio: ConformidadDespachoRepositorio
) : AbstractSavedStateViewModelFactory(owner, null) {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        key: String,
        modelClass: Class<T>,
        handle: SavedStateHandle
    ): T {
        if (modelClass.isAssignableFrom(ConformidadDespachoViewModel::class.java)) {
            return ConformidadDespachoViewModel(handle, repositorio) as T
        }
        throw IllegalArgumentException("Clase ViewModel desconocida: ${modelClass.name}")
    }
}
