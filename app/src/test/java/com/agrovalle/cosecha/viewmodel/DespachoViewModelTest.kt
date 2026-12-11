package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.agrovalle.cosecha.data.local.entity.EstadoParihuela
import com.agrovalle.cosecha.data.repository.DespachoRepositorio
import com.agrovalle.cosecha.data.repository.ParihuelaDespacho
import com.agrovalle.cosecha.data.repository.RegistroCargaParihuela
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

class DespachoViewModelTest {

    private lateinit var repositorioFalso: DespachoRepositorioFalso
    private lateinit var savedStateHandle: SavedStateHandle
    private lateinit var viewModel: DespachoViewModel

    @Before
    fun setUp() {
        repositorioFalso = DespachoRepositorioFalso(
            listOf(
                crearParihuela("PAR-001", EstadoParihuela.SELLADA),
                crearParihuela("PAR-002", EstadoParihuela.SELLADA_ANTICIPADA),
                crearParihuela("PAR-003", EstadoParihuela.ABIERTA),
                crearParihuela("PAR-004", EstadoParihuela.RETENIDA_CALIDAD)
            )
        )
        savedStateHandle = SavedStateHandle()
        viewModel = DespachoViewModel(savedStateHandle, repositorioFalso)
        viewModel.configurarDatosDespacho("ABC-123", "Capataz de Cuadrilla")
    }

    @Test
    fun aceptaParihuelaSelladaYGuardaConteoEnSavedStateHandle() = runBlocking {
        val resultado = viewModel.procesarValidacionParihuela("PAR-001")

        assertTrue(resultado is ResultadoValidacionParihuela.Aceptada)
        assertTrue(resultado.esAceptada)
        assertEquals(1, viewModel.conteoParihuelasCargadas)
        assertEquals(1, viewModel.estadoDespacho.value.conteoParihuelasCargadas)
        assertEquals(
            1,
            savedStateHandle.get<Int>(DespachoViewModel.CLAVE_CONTEO_PARIHUELAS_CARGADAS)
        )
        assertTrue(repositorioFalso.estaParihuelaCargada("PAR-001"))
    }

    @Test
    fun aceptaParihuelaSelladaAnticipadaConTramaQrCompleta() = runBlocking {
        val trama = "CODIGO=PAR-002|CLP=CLP-01|CUARTEL=Cuartel A|VARIEDAD=Biloxi|JABAS=80|SELLADO=2026-12-10 10:00:00"
        val resultado = viewModel.procesarValidacionParihuela(trama)

        assertTrue(resultado is ResultadoValidacionParihuela.Aceptada)
        assertEquals(1, viewModel.conteoParihuelasCargadas)
    }

    @Test
    fun rechazaParihuelaAbiertaConMensajeClaroSinIncrementarConteo() = runBlocking {
        val resultado = viewModel.procesarValidacionParihuela("PAR-003")

        assertTrue(resultado is ResultadoValidacionParihuela.RechazadaNoSellada)
        assertFalse(resultado.esAceptada)
        assertTrue(resultado.mensaje.contains("ABIERTA", ignoreCase = true))
        assertTrue(resultado.mensaje.contains("no sellada", ignoreCase = true))
        assertEquals(0, viewModel.conteoParihuelasCargadas)
        assertFalse(repositorioFalso.estaParihuelaCargada("PAR-003"))
    }

    @Test
    fun rechazaParihuelaRetenidaPorCalidadSinIncrementarConteo() = runBlocking {
        val resultado = viewModel.procesarValidacionParihuela("PAR-004")

        assertTrue(resultado is ResultadoValidacionParihuela.RechazadaNoSellada)
        assertFalse(resultado.esAceptada)
        assertTrue(resultado.mensaje.contains("RETENIDA POR CALIDAD", ignoreCase = true))
        assertEquals(0, viewModel.conteoParihuelasCargadas)
    }

    @Test
    fun rechazaParihuelaYaCargada() = runBlocking {
        viewModel.procesarValidacionParihuela("PAR-001")
        val duplicado = viewModel.procesarValidacionParihuela("PAR-001")

        assertTrue(duplicado is ResultadoValidacionParihuela.RechazadaYaCargada)
        assertFalse(duplicado.esAceptada)
        assertEquals(1, viewModel.conteoParihuelasCargadas)
    }

    @Test
    fun rechazaParihuelaInexistenteYCodigoVacio() = runBlocking {
        val inexistente = viewModel.procesarValidacionParihuela("PAR-999")
        val vacio = viewModel.procesarValidacionParihuela("   ")

        assertTrue(inexistente is ResultadoValidacionParihuela.RechazadaNoEncontrada)
        assertTrue(vacio is ResultadoValidacionParihuela.RechazadaCodigoInvalido)
        assertEquals(0, viewModel.conteoParihuelasCargadas)
    }

    @Test
    fun restauraConteoDesdeSavedStateHandleAlRecrearViewModel() = runBlocking {
        viewModel.procesarValidacionParihuela("PAR-001")
        viewModel.procesarValidacionParihuela("PAR-002")

        val viewModelRecreado = DespachoViewModel(savedStateHandle, repositorioFalso)

        assertEquals(2, viewModelRecreado.conteoParihuelasCargadas)
        assertEquals(2, viewModelRecreado.estadoDespacho.value.conteoParihuelasCargadas)
        assertEquals(listOf("PAR-001", "PAR-002"), viewModelRecreado.estadoDespacho.value.codigosCargados)
    }

    @Test
    fun reiniciarConteoLimpiaEstadoYRepositorio() = runBlocking {
        viewModel.procesarValidacionParihuela("PAR-001")
        assertEquals(1, viewModel.conteoParihuelasCargadas)

        viewModel.procesarReinicioConteo()

        assertEquals(0, viewModel.conteoParihuelasCargadas)
        assertEquals(0, viewModel.estadoDespacho.value.conteoParihuelasCargadas)
        assertFalse(repositorioFalso.estaParihuelaCargada("PAR-001"))
    }

    @Test
    fun quitarParihuelaExistenteLaDevuelveASelladaYActualizaConteo() = runBlocking {
        viewModel.procesarValidacionParihuela("PAR-001")
        viewModel.procesarValidacionParihuela("PAR-002")
        assertEquals(2, viewModel.conteoParihuelasCargadas)

        val resultado = viewModel.procesarQuitarParihuela("PAR-001")

        assertTrue(resultado is ResultadoValidacionParihuela.Quitada)
        assertTrue(resultado.esAceptada)
        val quitada = resultado as ResultadoValidacionParihuela.Quitada
        assertEquals("PAR-001", quitada.codigo)
        assertEquals(EstadoParihuela.SELLADA, quitada.estadoRestaurado)
        assertEquals(1, viewModel.conteoParihuelasCargadas)
        assertEquals(1, viewModel.estadoDespacho.value.conteoParihuelasCargadas)
        assertEquals(
            1,
            savedStateHandle.get<Int>(DespachoViewModel.CLAVE_CONTEO_PARIHUELAS_CARGADAS)
        )
        assertEquals(listOf("PAR-002"), viewModel.estadoDespacho.value.codigosCargados)
        assertEquals(1, viewModel.estadoDespacho.value.parihuelasCargadas.size)
        assertFalse(repositorioFalso.estaParihuelaCargada("PAR-001"))

        // Al volver a estado sellada, puede volver a cargarse si se escanea nuevamente
        val recarga = viewModel.procesarValidacionParihuela("PAR-001")
        assertTrue(recarga is ResultadoValidacionParihuela.Aceptada)
        assertEquals(2, viewModel.conteoParihuelasCargadas)
    }

    @Test
    fun quitarParihuelaInexistenteRechazaSinAlterarConteo() = runBlocking {
        viewModel.procesarValidacionParihuela("PAR-001")
        assertEquals(1, viewModel.conteoParihuelasCargadas)

        val resultado = viewModel.procesarQuitarParihuela("PAR-999")

        assertTrue(resultado is ResultadoValidacionParihuela.RechazadaAlQuitar)
        assertFalse(resultado.esAceptada)
        assertEquals(1, viewModel.conteoParihuelasCargadas)
        assertEquals(1, viewModel.estadoDespacho.value.conteoParihuelasCargadas)
        assertEquals(
            1,
            savedStateHandle.get<Int>(DespachoViewModel.CLAVE_CONTEO_PARIHUELAS_CARGADAS)
        )
        assertTrue(repositorioFalso.estaParihuelaCargada("PAR-001"))
    }

    @Test
    fun quitarTodasLasParihuelasDejaConteoEnCeroYRechazaSiguienteIntento() = runBlocking {
        viewModel.procesarValidacionParihuela("PAR-001")
        viewModel.procesarQuitarParihuela("PAR-001")

        assertEquals(0, viewModel.conteoParihuelasCargadas)
        assertEquals(0, viewModel.estadoDespacho.value.parihuelasCargadas.size)

        val segundoIntento = viewModel.procesarQuitarParihuela("PAR-001")
        assertTrue(segundoIntento is ResultadoValidacionParihuela.RechazadaAlQuitar)
        assertEquals(0, viewModel.conteoParihuelasCargadas)
    }

    private fun crearParihuela(codigo: String, estado: EstadoParihuela): ParihuelaDespacho {
        return ParihuelaDespacho(
            id = codigo.hashCode().toLong(),
            codigo = codigo,
            estado = estado,
            variedad = "Biloxi",
            cuartel = "Cuartel A",
            clp = "CLP-01",
            cuadrilla = "C-01",
            conteoJabas = 120,
            horaSellado = if (estado == EstadoParihuela.SELLADA || estado == EstadoParihuela.SELLADA_ANTICIPADA) {
                Date()
            } else {
                null
            }
        )
    }

    private class DespachoRepositorioFalso(
        parihuelasIniciales: List<ParihuelaDespacho>
    ) : DespachoRepositorio {

        private val parihuelasPorCodigo = parihuelasIniciales.associateBy { it.codigo }
        private val cargas = mutableListOf<RegistroCargaParihuela>()

        override suspend fun obtenerParihuelaPorCodigo(codigo: String): ParihuelaDespacho? {
            return parihuelasPorCodigo[codigo.trim()]
        }

        override suspend fun estaParihuelaCargada(codigo: String): Boolean {
            return cargas.any { it.codigoParihuela.equals(codigo.trim(), ignoreCase = true) }
        }

        override suspend fun registrarCargaParihuela(registro: RegistroCargaParihuela) {
            cargas.add(registro)
        }

        override suspend fun quitarCargaParihuela(codigoParihuela: String, placaFurgon: String): Boolean {
            val indice = cargas.indexOfFirst {
                it.codigoParihuela.equals(codigoParihuela.trim(), ignoreCase = true) &&
                    (placaFurgon.isBlank() || it.placaFurgon.equals(placaFurgon.trim(), ignoreCase = true))
            }
            return if (indice >= 0) {
                cargas.removeAt(indice)
                true
            } else {
                false
            }
        }

        override suspend fun obtenerParihuelasCargadas(placaFurgon: String): List<RegistroCargaParihuela> {
            return cargas.filter { it.placaFurgon.equals(placaFurgon.trim(), ignoreCase = true) }
        }

        override suspend fun limpiarCargasEnCurso(placaFurgon: String) {
            cargas.removeAll { it.placaFurgon.equals(placaFurgon.trim(), ignoreCase = true) }
        }
    }
}
