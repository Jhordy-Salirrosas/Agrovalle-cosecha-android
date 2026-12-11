package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.agrovalle.cosecha.data.repository.ControlTermicoRepositorio
import com.agrovalle.cosecha.data.repository.MedicionTermica
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ControlTermicoViewModelTest {

    private lateinit var repositorioFalso: ControlTermicoRepositorioFalso
    private lateinit var savedStateHandle: SavedStateHandle
    private lateinit var viewModel: ControlTermicoViewModel

    @Before
    fun setUp() {
        repositorioFalso = ControlTermicoRepositorioFalso()
        savedStateHandle = SavedStateHandle()
        viewModel = ControlTermicoViewModel(savedStateHandle, repositorioFalso)
        viewModel.configurarContextoTermico("FURGON-01", "PAR-001", "Capataz de Cuadrilla")
    }

    @Test
    fun tresPuntosCompletosPermitenAvanzarYGuardanMedicionEnRepositorio() = runBlocking {
        assertNull(viewModel.registrarTemperaturaPunto(1, "12.0"))
        assertNull(viewModel.registrarTemperaturaPunto(2, "14.0"))
        assertNull(viewModel.registrarTemperaturaPunto(3, "16.0"))

        assertEquals(3, viewModel.estadoTermico.value.puntosCompletados)
        assertTrue(viewModel.estadoTermico.value.puedeAvanzar)

        val resultado = viewModel.procesarGuardarYAvanzar()

        assertTrue(resultado is ResultadoControlTermico.GuardadoExitoso)
        assertTrue(resultado.esExitoso)
        val guardada = (resultado as ResultadoControlTermico.GuardadoExitoso).medicion
        assertEquals(14.0, guardada.temperaturaPromedio, 0.001)
        assertEquals(1, repositorioFalso.obtenerMedicionesPorFurgon("FURGON-01").size)
        assertEquals(12.0, savedStateHandle.get<Double>(ControlTermicoViewModel.CLAVE_TEMP_PUNTO_1)!!, 0.001)
        assertEquals(14.0, savedStateHandle.get<Double>(ControlTermicoViewModel.CLAVE_TEMP_PUNTO_2)!!, 0.001)
        assertEquals(16.0, savedStateHandle.get<Double>(ControlTermicoViewModel.CLAVE_TEMP_PUNTO_3)!!, 0.001)
    }

    @Test
    fun puntosFaltantesBloqueanElAvanceYNoGuardanEnRepositorio() = runBlocking {
        viewModel.registrarTemperaturaPunto(1, "11.5")

        assertEquals(1, viewModel.estadoTermico.value.puntosCompletados)
        assertFalse(viewModel.estadoTermico.value.puedeAvanzar)

        val resultado = viewModel.procesarGuardarYAvanzar()

        assertTrue(resultado is ResultadoControlTermico.BloqueadoPuntosFaltantes)
        assertFalse(resultado.esExitoso)
        val bloqueado = resultado as ResultadoControlTermico.BloqueadoPuntosFaltantes
        assertEquals(listOf(2, 3), bloqueado.puntosFaltantes)
        assertTrue(bloqueado.mensaje.contains("Punto 2"))
        assertTrue(bloqueado.mensaje.contains("Punto 3"))
        assertEquals(0, repositorioFalso.obtenerMedicionesPorFurgon("FURGON-01").size)
    }

    @Test
    fun temperaturaPorDebajoDelRangoEsRechazadaYBloqueaAvance() = runBlocking {
        val error = viewModel.registrarTemperaturaPunto(1, "-10.0")

        assertNotNull(error)
        assertTrue(error is ResultadoControlTermico.RechazadoFueraDeRango)
        assertFalse(error!!.esExitoso)
        assertTrue(error.mensaje.contains("fuera de rango", ignoreCase = true))
        assertNull(viewModel.estadoTermico.value.temperaturaPunto1)
        assertNotNull(viewModel.estadoTermico.value.errorPunto1)
        assertFalse(viewModel.estadoTermico.value.puedeAvanzar)

        viewModel.registrarTemperaturaPunto(2, "10.0")
        viewModel.registrarTemperaturaPunto(3, "12.0")
        val avance = viewModel.procesarGuardarYAvanzar()
        assertTrue(avance is ResultadoControlTermico.RechazadoFueraDeRango)
        assertEquals(0, repositorioFalso.obtenerMedicionesPorFurgon("FURGON-01").size)
    }

    @Test
    fun temperaturaPorEncimaDelRangoYTextoNoNumericoSonRechazados() = runBlocking {
        val errorAlto = viewModel.registrarTemperaturaPunto(2, "52.5")
        val errorTexto = viewModel.registrarTemperaturaPunto(3, "abc")

        assertTrue(errorAlto is ResultadoControlTermico.RechazadoFueraDeRango)
        assertTrue(errorAlto!!.mensaje.contains("fuera de rango", ignoreCase = true))
        assertTrue(errorTexto is ResultadoControlTermico.RechazadoFueraDeRango)
        assertNull(viewModel.estadoTermico.value.temperaturaPunto2)
        assertNull(viewModel.estadoTermico.value.temperaturaPunto3)
        assertEquals(0, viewModel.estadoTermico.value.puntosCompletados)
    }

    @Test
    fun restauraLosTresPuntosDesdeSavedStateHandleAlRecrearViewModel() {
        viewModel.registrarTemperaturaPunto(1, "8.5")
        viewModel.registrarTemperaturaPunto(2, "9.0")
        viewModel.registrarTemperaturaPunto(3, "9.5")

        val viewModelRecreado = ControlTermicoViewModel(savedStateHandle, repositorioFalso)

        assertEquals(3, viewModelRecreado.estadoTermico.value.puntosCompletados)
        assertTrue(viewModelRecreado.estadoTermico.value.puedeAvanzar)
        assertEquals(9.0, viewModelRecreado.estadoTermico.value.temperaturaPromedio!!, 0.001)
    }

    private class ControlTermicoRepositorioFalso : ControlTermicoRepositorio {
        private val mediciones = mutableListOf<MedicionTermica>()

        override suspend fun guardarMedicionTermica(medicion: MedicionTermica) {
            mediciones.add(medicion)
        }

        override suspend fun obtenerUltimaMedicion(
            placaFurgon: String,
            codigoParihuela: String
        ): MedicionTermica? {
            return mediciones.lastOrNull {
                it.placaFurgon.equals(placaFurgon.trim(), ignoreCase = true) &&
                    it.codigoParihuela.equals(codigoParihuela.trim(), ignoreCase = true)
            }
        }

        override suspend fun obtenerMedicionesPorFurgon(placaFurgon: String): List<MedicionTermica> {
            return mediciones.filter { it.placaFurgon.equals(placaFurgon.trim(), ignoreCase = true) }
        }
    }
}
