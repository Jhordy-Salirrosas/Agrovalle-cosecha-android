package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.savedstate.SavedStateRegistryOwner
import com.agrovalle.cosecha.data.local.entity.EstadoParihuela
import com.agrovalle.cosecha.data.repository.DespachoRepositorio
import com.agrovalle.cosecha.data.repository.ParihuelaDespacho
import com.agrovalle.cosecha.data.repository.RegistroCargaParihuela
import com.agrovalle.cosecha.util.QrUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Date

/**
 * Resultado de validar una parihuela escaneada al momento de cargarla al furgón (AGV-010).
 */
sealed class ResultadoValidacionParihuela {
    abstract val mensaje: String
    abstract val esAceptada: Boolean

    data class Aceptada(
        val parihuela: ParihuelaDespacho,
        override val mensaje: String
    ) : ResultadoValidacionParihuela() {
        override val esAceptada: Boolean = true
    }

    data class RechazadaNoSellada(
        val codigo: String,
        val estadoActual: EstadoParihuela,
        override val mensaje: String
    ) : ResultadoValidacionParihuela() {
        override val esAceptada: Boolean = false
    }

    data class RechazadaYaCargada(
        val codigo: String,
        override val mensaje: String
    ) : ResultadoValidacionParihuela() {
        override val esAceptada: Boolean = false
    }

    /**
     * Rechazada porque la parihuela ya pertenece a un despacho con guía
     * electrónica emitida o finalizada (AGV-010 escenario 2, motivo exacto).
     */
    data class RechazadaYaDespachadaEnGuia(
        val codigo: String,
        override val mensaje: String
    ) : ResultadoValidacionParihuela() {
        override val esAceptada: Boolean = false
    }

    data class RechazadaNoEncontrada(
        val codigo: String,
        override val mensaje: String
    ) : ResultadoValidacionParihuela() {
        override val esAceptada: Boolean = false
    }

    data class RechazadaCodigoInvalido(
        override val mensaje: String
    ) : ResultadoValidacionParihuela() {
        override val esAceptada: Boolean = false
    }

    data class Quitada(
        val codigo: String,
        val estadoRestaurado: EstadoParihuela,
        override val mensaje: String
    ) : ResultadoValidacionParihuela() {
        override val esAceptada: Boolean = true
    }

    data class RechazadaAlQuitar(
        val codigo: String,
        override val mensaje: String
    ) : ResultadoValidacionParihuela() {
        override val esAceptada: Boolean = false
    }
}

/**
 * Estado observable de la pantalla de despacho al furgón.
 */
data class EstadoDespachoUi(
    val placaFurgon: String = "",
    val operador: String = "",
    val conteoParihuelasCargadas: Int = 0,
    val codigosCargados: List<String> = emptyList(),
    val parihuelasCargadas: List<RegistroCargaParihuela> = emptyList(),
    val ultimoResultado: ResultadoValidacionParihuela? = null
) {
    /** Suma de jabas de todas las parihuelas cargadas (AGV-010 criterio de aceptación). */
    val totalJabasCargadas: Int
        get() = parihuelasCargadas.sumOf { it.conteoJabas }

    /**
     * Tiempo total transcurrido entre la primera y la última carga del furgón,
     * expresado en minutos (ventana bajo toldo). Es `null` si hay menos de dos cargas.
     */
    val tiempoBajoToldoMin: Long?
        get() {
            if (parihuelasCargadas.size < 2) return null
            val fechas = parihuelasCargadas.map { it.fechaHoraCarga.time }
            val inicio = fechas.min()
            val fin = fechas.max()
            return ((fin - inicio) / 60_000L).coerceAtLeast(0L)
        }
}

/**
 * ViewModel para la validación y carga de parihuelas al furgón (AGV-010 y AGV-018).
 *
 * Sigue el patrón del curso:
 * - StateFlow inmutable expuesto desde MutableStateFlow privado.
 * - Actualizaciones mediante `update { anterior -> ... }`.
 * - Persistencia del conteo de parihuelas cargadas en [SavedStateHandle].
 */
class DespachoViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val repositorio: DespachoRepositorio
) : ViewModel() {

    private val _estadoDespacho: MutableStateFlow<EstadoDespachoUi> = MutableStateFlow(
        EstadoDespachoUi(
            placaFurgon = savedStateHandle.get<String>(CLAVE_PLACA_FURGON).orEmpty(),
            operador = savedStateHandle.get<String>(CLAVE_OPERADOR).orEmpty(),
            conteoParihuelasCargadas = savedStateHandle.get<Int>(CLAVE_CONTEO_PARIHUELAS_CARGADAS) ?: 0,
            codigosCargados = savedStateHandle.get<ArrayList<String>>(CLAVE_CODIGOS_CARGADOS)
                ?.toList()
                ?: emptyList()
        )
    )
    val estadoDespacho: StateFlow<EstadoDespachoUi>
        get() = _estadoDespacho.asStateFlow()

    val conteoParihuelasCargadas: Int
        get() = savedStateHandle.get<Int>(CLAVE_CONTEO_PARIHUELAS_CARGADAS) ?: 0

    fun configurarDatosDespacho(placaFurgon: String, operador: String) {
        val placaLimpia = placaFurgon.trim().ifEmpty { PLACA_POR_DEFECTO }
        val operadorLimpio = operador.trim()
        savedStateHandle[CLAVE_PLACA_FURGON] = placaLimpia
        savedStateHandle[CLAVE_OPERADOR] = operadorLimpio
        _estadoDespacho.update { anterior ->
            anterior.copy(
                placaFurgon = placaLimpia,
                operador = operadorLimpio
            )
        }
    }

    fun cargarParihuelasCargadas() {
        viewModelScope.launch {
            procesarCargaInicial()
        }
    }

    suspend fun procesarCargaInicial() {
        val placa = _estadoDespacho.value.placaFurgon.ifBlank { PLACA_POR_DEFECTO }
        val cargadas = repositorio.obtenerParihuelasCargadas(placa)
        if (cargadas.isNotEmpty()) {
            val codigos = ArrayList(cargadas.map { it.codigoParihuela })
            savedStateHandle[CLAVE_CONTEO_PARIHUELAS_CARGADAS] = cargadas.size
            savedStateHandle[CLAVE_CODIGOS_CARGADOS] = codigos
            _estadoDespacho.update { anterior ->
                anterior.copy(
                    conteoParihuelasCargadas = cargadas.size,
                    codigosCargados = codigos.toList(),
                    parihuelasCargadas = cargadas
                )
            }
        }
    }

    fun validarParihuelaEscaneada(contenidoQr: String) {
        viewModelScope.launch {
            procesarValidacionParihuela(contenidoQr)
        }
    }

    suspend fun procesarValidacionParihuela(
        contenidoQr: String,
        ahora: Date = Date()
    ): ResultadoValidacionParihuela {
        val codigo = QrUtil.extraerCodigo(contenidoQr)
        if (codigo.isBlank()) {
            val resultado = ResultadoValidacionParihuela.RechazadaCodigoInvalido(
                mensaje = "Código QR vacío o inválido. Vuelva a escanear la etiqueta de la parihuela."
            )
            actualizarResultado(resultado)
            return resultado
        }

        val parihuela = repositorio.obtenerParihuelaPorCodigo(codigo)
        if (parihuela == null) {
            val resultado = ResultadoValidacionParihuela.RechazadaNoEncontrada(
                codigo = codigo,
                mensaje = "Parihuela $codigo no encontrada. Verifique la etiqueta o registre primero la parihuela."
            )
            registrarRechazoBitacora(null, codigo, "Parihuela no encontrada", ahora)
            actualizarResultado(resultado)
            return resultado
        }

        if (parihuela.yaDespachadaEnGuia) {
            val resultado = ResultadoValidacionParihuela.RechazadaYaDespachadaEnGuia(
                codigo = parihuela.codigo,
                mensaje = "RECHAZADA: la parihuela ${parihuela.codigo} ya fue despachada en otra guía electrónica y no puede reutilizarse."
            )
            registrarRechazoBitacora(parihuela.id, parihuela.codigo, "Ya despachada en guía previa", ahora)
            actualizarResultado(resultado)
            return resultado
        }

        if (!estaSellada(parihuela.estado)) {
            val motivoEstado = when (parihuela.estado) {
                EstadoParihuela.ABIERTA ->
                    "aún está ABIERTA (no sellada). Debe sellarse antes de subir al furgón."
                EstadoParihuela.RETENIDA_CALIDAD ->
                    "está RETENIDA POR CALIDAD (no sellada). No puede cargarse al furgón."
                else -> "no está sellada (${parihuela.estado.name})."
            }
            val resultado = ResultadoValidacionParihuela.RechazadaNoSellada(
                codigo = parihuela.codigo,
                estadoActual = parihuela.estado,
                mensaje = "RECHAZADA: la parihuela ${parihuela.codigo} $motivoEstado"
            )
            registrarRechazoBitacora(
                parihuela.id,
                parihuela.codigo,
                "Estado ${parihuela.estado.name} (no apta para cargar)",
                ahora
            )
            actualizarResultado(resultado)
            return resultado
        }

        val codigosActuales = _estadoDespacho.value.codigosCargados
        val yaEnListaLocal = codigosActuales.any { it.equals(parihuela.codigo, ignoreCase = true) }
        if (yaEnListaLocal || repositorio.estaParihuelaCargada(parihuela.codigo)) {
            val resultado = ResultadoValidacionParihuela.RechazadaYaCargada(
                codigo = parihuela.codigo,
                mensaje = "RECHAZADA: la parihuela ${parihuela.codigo} ya fue validada y cargada en el furgón."
            )
            registrarRechazoBitacora(parihuela.id, parihuela.codigo, "Duplicada en el furgón actual", ahora)
            actualizarResultado(resultado)
            return resultado
        }

        val estadoActual = _estadoDespacho.value
        val placa = estadoActual.placaFurgon.ifBlank { PLACA_POR_DEFECTO }
        val nuevoRegistro = RegistroCargaParihuela(
            codigoParihuela = parihuela.codigo,
            placaFurgon = placa,
            operador = estadoActual.operador,
            variedad = parihuela.variedad,
            cuartel = parihuela.cuartel,
            conteoJabas = parihuela.conteoJabas,
            estadoOriginal = parihuela.estado,
            fechaHoraCarga = ahora
        )
        repositorio.registrarCargaParihuela(nuevoRegistro)

        val nuevoConteo = conteoParihuelasCargadas + 1
        val nuevosCodigos = ArrayList(codigosActuales).apply { add(parihuela.codigo) }
        val nuevasParihuelasCargadas = estadoActual.parihuelasCargadas + nuevoRegistro
        savedStateHandle[CLAVE_CONTEO_PARIHUELAS_CARGADAS] = nuevoConteo
        savedStateHandle[CLAVE_CODIGOS_CARGADOS] = nuevosCodigos

        val resultado = ResultadoValidacionParihuela.Aceptada(
            parihuela = parihuela,
            mensaje = "ACEPTADA: parihuela ${parihuela.codigo} validada para carga al furgón $placa."
        )
        _estadoDespacho.update { anterior ->
            anterior.copy(
                conteoParihuelasCargadas = nuevoConteo,
                codigosCargados = nuevosCodigos.toList(),
                parihuelasCargadas = nuevasParihuelasCargadas,
                ultimoResultado = resultado
            )
        }
        return resultado
    }

    /**
     * Quita una parihuela escaneada por error del furgón (AGV-018).
     * La parihuela vuelve a estado «sellada» y se actualiza el conteo en SavedStateHandle y StateFlow.
     */
    fun quitarParihuelaCargada(codigoParihuela: String) {
        viewModelScope.launch {
            procesarQuitarParihuela(codigoParihuela)
        }
    }

    suspend fun procesarQuitarParihuela(codigoParihuela: String): ResultadoValidacionParihuela {
        val codigoLimpio = codigoParihuela.trim()
        if (codigoLimpio.isBlank()) {
            val resultado = ResultadoValidacionParihuela.RechazadaAlQuitar(
                codigo = "",
                mensaje = "No se pudo quitar: el código de parihuela está vacío."
            )
            actualizarResultado(resultado)
            return resultado
        }

        val estadoActual = _estadoDespacho.value
        val placa = estadoActual.placaFurgon.ifBlank { PLACA_POR_DEFECTO }
        val registroPrevio = estadoActual.parihuelasCargadas.firstOrNull {
            it.codigoParihuela.equals(codigoLimpio, ignoreCase = true)
        }

        val quitadaEnRepositorio = repositorio.quitarCargaParihuela(codigoLimpio, placa)
        val existeEnListaLocal = estadoActual.codigosCargados.any {
            it.equals(codigoLimpio, ignoreCase = true)
        }

        if (!quitadaEnRepositorio && !existeEnListaLocal) {
            val resultado = ResultadoValidacionParihuela.RechazadaAlQuitar(
                codigo = codigoLimpio,
                mensaje = "No se pudo quitar: la parihuela $codigoLimpio no está cargada en este furgón."
            )
            actualizarResultado(resultado)
            return resultado
        }

        val nuevosCodigos = ArrayList(
            estadoActual.codigosCargados.filterNot { it.equals(codigoLimpio, ignoreCase = true) }
        )
        val nuevasParihuelasCargadas = estadoActual.parihuelasCargadas.filterNot {
            it.codigoParihuela.equals(codigoLimpio, ignoreCase = true)
        }
        val nuevoConteo = (conteoParihuelasCargadas - 1).coerceAtLeast(0)
        val estadoRestaurado = registroPrevio?.estadoOriginal ?: EstadoParihuela.SELLADA

        savedStateHandle[CLAVE_CONTEO_PARIHUELAS_CARGADAS] = nuevoConteo
        savedStateHandle[CLAVE_CODIGOS_CARGADOS] = nuevosCodigos

        val resultado = ResultadoValidacionParihuela.Quitada(
            codigo = codigoLimpio,
            estadoRestaurado = estadoRestaurado,
            mensaje = "Parihuela $codigoLimpio quitada del furgón. Volvió a estado ${estadoRestaurado.name}."
        )
        _estadoDespacho.update { anterior ->
            anterior.copy(
                conteoParihuelasCargadas = nuevoConteo,
                codigosCargados = nuevosCodigos.toList(),
                parihuelasCargadas = nuevasParihuelasCargadas,
                ultimoResultado = resultado
            )
        }
        return resultado
    }

    fun reiniciarConteoDespacho() {
        viewModelScope.launch {
            procesarReinicioConteo()
        }
    }

    suspend fun procesarReinicioConteo() {
        val placa = _estadoDespacho.value.placaFurgon.ifBlank { PLACA_POR_DEFECTO }
        repositorio.limpiarCargasEnCurso(placa)
        savedStateHandle[CLAVE_CONTEO_PARIHUELAS_CARGADAS] = 0
        savedStateHandle[CLAVE_CODIGOS_CARGADOS] = ArrayList<String>()
        _estadoDespacho.update { anterior ->
            anterior.copy(
                conteoParihuelasCargadas = 0,
                codigosCargados = emptyList(),
                parihuelasCargadas = emptyList(),
                ultimoResultado = null
            )
        }
    }

    fun consumirUltimoResultado() {
        _estadoDespacho.update { anterior ->
            anterior.copy(ultimoResultado = null)
        }
    }

    private fun actualizarResultado(resultado: ResultadoValidacionParihuela) {
        _estadoDespacho.update { anterior ->
            anterior.copy(ultimoResultado = resultado)
        }
    }

    private suspend fun registrarRechazoBitacora(
        parihuelaId: Long?,
        codigoParihuela: String,
        motivo: String,
        fechaHora: Date
    ) {
        val responsable = _estadoDespacho.value.operador.ifBlank { "Operador de turno" }
        runCatching {
            repositorio.registrarRechazoEnBitacora(
                parihuelaId = parihuelaId,
                codigoParihuela = codigoParihuela,
                motivo = motivo,
                responsable = responsable,
                fechaHora = fechaHora
            )
        }
    }

    private fun estaSellada(estado: EstadoParihuela): Boolean {
        return estado == EstadoParihuela.SELLADA || estado == EstadoParihuela.SELLADA_ANTICIPADA
    }

    companion object {
        const val CLAVE_CONTEO_PARIHUELAS_CARGADAS = "conteo_parihuelas_cargadas"
        const val CLAVE_CODIGOS_CARGADOS = "codigos_parihuelas_cargadas"
        const val CLAVE_PLACA_FURGON = "placa_furgon"
        const val CLAVE_OPERADOR = "operador_despacho"
        const val PLACA_POR_DEFECTO = "FURGON-01"
    }
}

/**
 * Factory para crear [DespachoViewModel] inyectando [SavedStateHandle] y [DespachoRepositorio],
 * siguiendo el patrón ViewModelFactory del curso (S10).
 */
class DespachoViewModelFactory(
    owner: SavedStateRegistryOwner,
    private val repositorio: DespachoRepositorio
) : AbstractSavedStateViewModelFactory(owner, null) {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        key: String,
        modelClass: Class<T>,
        handle: SavedStateHandle
    ): T {
        if (modelClass.isAssignableFrom(DespachoViewModel::class.java)) {
            return DespachoViewModel(handle, repositorio) as T
        }
        throw IllegalArgumentException("Clase ViewModel desconocida: ${modelClass.name}")
    }
}
