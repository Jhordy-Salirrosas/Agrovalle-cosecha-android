package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.agrovalle.cosecha.data.repository.EstadoRegistroSincronizacion
import com.agrovalle.cosecha.data.repository.RegistroSincronizacion
import com.agrovalle.cosecha.data.repository.ResumenSincronizacion
import com.agrovalle.cosecha.data.repository.SincronizacionRepositorio
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CierreSincronizacionViewModelTest {

    private lateinit var repositorioFalso: SincronizacionRepositorioFalso
    private lateinit var savedStateHandle: SavedStateHandle
    private lateinit var viewModel: CierreSincronizacionViewModel

    @Before
    fun setUp() {
        repositorioFalso = SincronizacionRepositorioFalso(
            listOf(
                RegistroSincronizacion("1", "GUIA_DESPACHO", "GR-AV-0001", EstadoRegistroSincronizacion.PENDIENTE),
                RegistroSincronizacion("2", "CONFORMIDAD", "FURGON-01", EstadoRegistroSincronizacion.PENDIENTE),
                RegistroSincronizacion("3", "MEDICION_TERMICA", "PAR-001", EstadoRegistroSincronizacion.SUBIDO),
                RegistroSincronizacion(
                    "4",
                    "DESPACHO",
                    "FURGON-02",
                    EstadoRegistroSincronizacion.FALLIDO,
                    intentos = 1,
                    ultimoError = "Sin conexión al servidor"
                )
            )
        )
        savedStateHandle = SavedStateHandle()
        viewModel = CierreSincronizacionViewModel(savedStateHandle, repositorioFalso)
        viewModel.configurarContextoTurno("Capataz de Cuadrilla", "Jornada Mañana", "Fundo Principal Virú")
    }

    @Test
    fun cargaResumenInicialActualizaConteosYGuardaEnSavedStateHandle() = runBlocking {
        viewModel.procesarCargaResumen()

        val estado = viewModel.estadoSincronizacion.value
        assertEquals(2, estado.conteoPendientes)
        assertEquals(1, estado.conteoSubidos)
        assertEquals(1, estado.conteoFallidos)
        assertEquals(4, estado.totalRegistros)
        assertEquals(EstadoProcesoSincronizacion.CON_ERRORES, estado.estadoProceso)
        assertTrue(estado.hayPendientes)
        assertTrue(estado.hayFallidos)
        assertEquals(2, savedStateHandle.get<Int>(CierreSincronizacionViewModel.CLAVE_PENDIENTES))
        assertEquals(1, savedStateHandle.get<Int>(CierreSincronizacionViewModel.CLAVE_SUBIDOS))
        assertEquals(1, savedStateHandle.get<Int>(CierreSincronizacionViewModel.CLAVE_FALLIDOS))
    }

    @Test
    fun sincronizarAhoraSubePendientesYMantieneEstadoConErroresSiQuedanFallidos() = runBlocking {
        viewModel.procesarCargaResumen()

        viewModel.procesarSincronizacion()

        val estado = viewModel.estadoSincronizacion.value
        assertEquals(0, estado.conteoPendientes)
        assertEquals(3, estado.conteoSubidos)
        assertEquals(1, estado.conteoFallidos)
        assertEquals(EstadoProcesoSincronizacion.CON_ERRORES, estado.estadoProceso)
        assertFalse(estado.hayPendientes)
        assertTrue(estado.hayFallidos)
    }

    @Test
    fun reintentarFallidosLosSubeYMarcaProcesoCompletado() = runBlocking {
        viewModel.procesarCargaResumen()
        viewModel.procesarSincronizacion()

        viewModel.procesarReintentoFallidos()

        val estado = viewModel.estadoSincronizacion.value
        assertEquals(0, estado.conteoPendientes)
        assertEquals(4, estado.conteoSubidos)
        assertEquals(0, estado.conteoFallidos)
        assertEquals(EstadoProcesoSincronizacion.COMPLETADO, estado.estadoProceso)
        assertFalse(estado.hayFallidos)
        assertEquals(4, savedStateHandle.get<Int>(CierreSincronizacionViewModel.CLAVE_SUBIDOS))
        assertEquals(0, savedStateHandle.get<Int>(CierreSincronizacionViewModel.CLAVE_FALLIDOS))
    }

    @Test
    fun restauraConteosYEstadoDesdeSavedStateHandleAlRecrearViewModel() = runBlocking {
        viewModel.procesarCargaResumen()

        val recreado = CierreSincronizacionViewModel(savedStateHandle, repositorioFalso)

        assertEquals(2, recreado.estadoSincronizacion.value.conteoPendientes)
        assertEquals(1, recreado.estadoSincronizacion.value.conteoSubidos)
        assertEquals(1, recreado.estadoSincronizacion.value.conteoFallidos)
        assertEquals(
            EstadoProcesoSincronizacion.CON_ERRORES,
            recreado.estadoSincronizacion.value.estadoProceso
        )
    }

    private class SincronizacionRepositorioFalso(
        iniciales: List<RegistroSincronizacion>
    ) : SincronizacionRepositorio {

        private val cola = iniciales.toMutableList()

        override suspend fun obtenerResumenSincronizacion(): ResumenSincronizacion = resumenActual()

        override suspend fun ejecutarSincronizacionPendientes(): ResumenSincronizacion {
            for (i in cola.indices) {
                if (cola[i].estado == EstadoRegistroSincronizacion.PENDIENTE) {
                    cola[i] = cola[i].copy(
                        estado = EstadoRegistroSincronizacion.SUBIDO,
                        intentos = cola[i].intentos + 1,
                        ultimoError = null
                    )
                }
            }
            return resumenActual()
        }

        override suspend fun reintentarRegistrosFallidos(): ResumenSincronizacion {
            for (i in cola.indices) {
                if (cola[i].estado == EstadoRegistroSincronizacion.FALLIDO) {
                    cola[i] = cola[i].copy(
                        estado = EstadoRegistroSincronizacion.SUBIDO,
                        intentos = cola[i].intentos + 1,
                        ultimoError = null
                    )
                }
            }
            return resumenActual()
        }

        private fun resumenActual(): ResumenSincronizacion {
            return ResumenSincronizacion(
                pendientes = cola.count { it.estado == EstadoRegistroSincronizacion.PENDIENTE },
                subidos = cola.count { it.estado == EstadoRegistroSincronizacion.SUBIDO },
                fallidos = cola.count { it.estado == EstadoRegistroSincronizacion.FALLIDO },
                registros = cola.toList()
            )
        }
    }
}
