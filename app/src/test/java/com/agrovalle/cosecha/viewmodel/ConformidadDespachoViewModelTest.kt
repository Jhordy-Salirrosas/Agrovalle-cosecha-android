package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.agrovalle.cosecha.data.repository.ConformidadDespachoRepositorio
import com.agrovalle.cosecha.data.repository.RegistroConformidadDespacho
import com.agrovalle.cosecha.data.repository.TipoConformidad
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ConformidadDespachoViewModelTest {

    private lateinit var repositorioFalso: ConformidadRepositorioFalso
    private lateinit var savedStateHandle: SavedStateHandle
    private lateinit var viewModel: ConformidadDespachoViewModel

    @Before
    fun setUp() {
        repositorioFalso = ConformidadRepositorioFalso()
        savedStateHandle = SavedStateHandle()
        viewModel = ConformidadDespachoViewModel(savedStateHandle, repositorioFalso)
        viewModel.configurarDatosIniciales(
            placaFurgon = "FURGON-01",
            operador = "Capataz de Cuadrilla",
            conteoParihuelas = 4,
            temperaturaPromedio = 13.5
        )
    }

    @Test
    fun conformeNormalRegistraSinExigirMotivo() = runBlocking {
        viewModel.seleccionarTipoConformidad(TipoConformidad.CONFORME_NORMAL)
        viewModel.actualizarFirmaResponsable("Carlos Mendoza")
        viewModel.actualizarFirmaBase64(FIRMA_BASE64_DEMO)

        val solicitud = viewModel.solicitarConfirmacion()
        assertTrue(solicitud is ResultadoConformidad.ListaParaConfirmar)
        assertTrue(solicitud.esExitoso)

        val resultado = viewModel.procesarRegistroConformidad()

        assertTrue(resultado is ResultadoConformidad.Registrada)
        assertTrue(resultado.esExitoso)
        val registro = (resultado as ResultadoConformidad.Registrada).registro
        assertEquals(TipoConformidad.CONFORME_NORMAL, registro.tipoConformidad)
        assertNull(registro.motivoExcepcion)
        assertEquals("Carlos Mendoza", registro.firmaResponsable)
        assertEquals(FIRMA_BASE64_DEMO, registro.firmaBase64)
        assertEquals(1, repositorioFalso.obtenerConformidades().size)
    }

    @Test
    fun conformeNormalSinFirmaCanvasQuedaBloqueada() = runBlocking {
        viewModel.seleccionarTipoConformidad(TipoConformidad.CONFORME_NORMAL)
        viewModel.actualizarFirmaResponsable("Carlos Mendoza")

        val solicitud = viewModel.solicitarConfirmacion()
        assertTrue(solicitud is ResultadoConformidad.BloqueadaSinFirma)
        assertFalse(solicitud.esExitoso)

        val resultado = viewModel.procesarRegistroConformidad()
        assertTrue(resultado is ResultadoConformidad.BloqueadaSinFirma)
        assertEquals(0, repositorioFalso.obtenerConformidades().size)
    }

    @Test
    fun excepcionConMotivoSeRegistraCorrectamente() = runBlocking {
        viewModel.seleccionarTipoConformidad(TipoConformidad.CONFORME_EXCEPCION)
        viewModel.actualizarMotivoExcepcion("Falta una parihuela por retraso en prefrío, autoriza jefe de campo")
        viewModel.actualizarFirmaResponsable("Ana Torres")
        viewModel.actualizarFirmaBase64(FIRMA_BASE64_DEMO)

        val solicitud = viewModel.solicitarConfirmacion()
        assertTrue(solicitud is ResultadoConformidad.ListaParaConfirmar)

        val resultado = viewModel.procesarRegistroConformidad()

        assertTrue(resultado is ResultadoConformidad.Registrada)
        val registro = (resultado as ResultadoConformidad.Registrada).registro
        assertEquals(TipoConformidad.CONFORME_EXCEPCION, registro.tipoConformidad)
        assertEquals(
            "Falta una parihuela por retraso en prefrío, autoriza jefe de campo",
            registro.motivoExcepcion
        )
        assertEquals("Ana Torres", registro.firmaResponsable)
        assertEquals(1, repositorioFalso.obtenerConformidades().size)
    }

    @Test
    fun excepcionSinMotivoQuedaBloqueadaYNoGuardaEnRepositorio() = runBlocking {
        viewModel.seleccionarTipoConformidad(TipoConformidad.CONFORME_EXCEPCION)
        viewModel.actualizarMotivoExcepcion("   ")

        assertFalse(viewModel.estadoConformidad.value.puedeConfirmar)

        val solicitud = viewModel.solicitarConfirmacion()
        assertTrue(solicitud is ResultadoConformidad.BloqueadaSinMotivo)
        assertFalse(solicitud.esExitoso)
        assertNotNull(viewModel.estadoConformidad.value.errorMotivo)

        val registroDirecto = viewModel.procesarRegistroConformidad()
        assertTrue(registroDirecto is ResultadoConformidad.BloqueadaSinMotivo)
        assertEquals(0, repositorioFalso.obtenerConformidades().size)
    }

    @Test
    fun restauraTipoYMotivoDesdeSavedStateHandleAlRecrearViewModel() {
        viewModel.seleccionarTipoConformidad(TipoConformidad.CONFORME_EXCEPCION)
        viewModel.actualizarMotivoExcepcion("Temperatura levemente elevada autorizada")
        viewModel.actualizarFirmaResponsable("Luis Paredes")

        val recreado = ConformidadDespachoViewModel(savedStateHandle, repositorioFalso)

        assertEquals(TipoConformidad.CONFORME_EXCEPCION, recreado.estadoConformidad.value.tipoConformidad)
        assertEquals(
            "Temperatura levemente elevada autorizada",
            recreado.estadoConformidad.value.motivoExcepcion
        )
        assertEquals("Luis Paredes", recreado.estadoConformidad.value.firmaResponsable)
        assertTrue(recreado.estadoConformidad.value.puedeConfirmar)
    }

    companion object {
        private const val FIRMA_BASE64_DEMO =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII="
    }

    private class ConformidadRepositorioFalso : ConformidadDespachoRepositorio {
        private val conformidades = mutableListOf<RegistroConformidadDespacho>()

        override suspend fun guardarConformidad(registro: RegistroConformidadDespacho) {
            conformidades.add(registro)
        }

        override suspend fun obtenerUltimaConformidad(placaFurgon: String): RegistroConformidadDespacho? {
            return conformidades.lastOrNull {
                it.placaFurgon.equals(placaFurgon.trim(), ignoreCase = true)
            }
        }

        override suspend fun obtenerConformidades(): List<RegistroConformidadDespacho> {
            return conformidades.toList()
        }
    }
}
