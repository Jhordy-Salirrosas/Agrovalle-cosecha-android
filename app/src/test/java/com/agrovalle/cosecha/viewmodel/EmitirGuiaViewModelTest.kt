package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.agrovalle.cosecha.data.repository.EmitirGuiaRepositorio
import com.agrovalle.cosecha.data.repository.GuiaElectronicaDespacho
import com.agrovalle.cosecha.data.repository.MedicionTermica
import com.agrovalle.cosecha.data.repository.RegistroConformidadDespacho
import com.agrovalle.cosecha.data.repository.TipoConformidad
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

class EmitirGuiaViewModelTest {

    private lateinit var repositorioFalso: EmitirGuiaRepositorioFalso
    private lateinit var savedStateHandle: SavedStateHandle
    private lateinit var viewModel: EmitirGuiaViewModel

    @Before
    fun setUp() {
        repositorioFalso = EmitirGuiaRepositorioFalso()
        savedStateHandle = SavedStateHandle()
        viewModel = EmitirGuiaViewModel(savedStateHandle, repositorioFalso)
        viewModel.configurarContextoGuia(
            placaFurgon = "FURGON-01",
            operador = "Capataz de Cuadrilla",
            conteoParihuelas = 6
        )
    }

    @Test
    fun emisionCompletaGeneraGuiaConPrecintoYConstanciaVisible() = runBlocking {
        repositorioFalso.medicionTermica = crearMedicionTermica()
        repositorioFalso.conformidad = crearConformidad(TipoConformidad.CONFORME_NORMAL, null)
        viewModel.procesarCargaRequisitos()
        viewModel.actualizarNumeroPrecinto("PREC-2026-089")

        assertTrue(viewModel.estadoGuia.value.puedeEmitir)

        val resultado = viewModel.procesarEmisionGuia()

        assertTrue(resultado is ResultadoEmisionGuia.Emitida)
        assertTrue(resultado.esExitoso)
        val emitida = resultado as ResultadoEmisionGuia.Emitida
        assertEquals("PREC-2026-089", emitida.guia.numeroPrecinto)
        assertEquals("FURGON-01", emitida.guia.placaFurgon)
        assertEquals(6, emitida.guia.conteoParihuelas)
        assertEquals(13.0, emitida.guia.temperaturaPromedio, 0.001)
        assertTrue(emitida.constanciaTexto.contains("FURGON-01"))
        assertTrue(emitida.constanciaTexto.contains("PREC-2026-089"))
        assertTrue(emitida.constanciaTexto.contains("CONFORME NORMAL"))
        assertTrue(emitida.constanciaTexto.contains("6"))
        assertEquals(1, repositorioFalso.obtenerGuiasEmitidas().size)
        assertNotNull(savedStateHandle.get<String>(EmitirGuiaViewModel.CLAVE_NUMERO_GUIA))
        assertEquals(
            emitida.constanciaTexto,
            savedStateHandle.get<String>(EmitirGuiaViewModel.CLAVE_CONSTANCIA_TEXTO)
        )
    }

    @Test
    fun bloqueaEmisionSiFaltaConformidad() = runBlocking {
        repositorioFalso.medicionTermica = crearMedicionTermica()
        repositorioFalso.conformidad = null
        viewModel.procesarCargaRequisitos()
        viewModel.actualizarNumeroPrecinto("PREC-2026-090")

        assertFalse(viewModel.estadoGuia.value.puedeEmitir)

        val resultado = viewModel.procesarEmisionGuia()

        assertTrue(resultado is ResultadoEmisionGuia.BloqueadaSinConformidad)
        assertFalse(resultado.esExitoso)
        assertTrue(resultado.mensaje.contains("conformidad", ignoreCase = true))
        assertEquals(0, repositorioFalso.obtenerGuiasEmitidas().size)
    }

    @Test
    fun bloqueaEmisionSiFaltaControlTermicoCompleto() = runBlocking {
        repositorioFalso.medicionTermica = null
        repositorioFalso.conformidad = crearConformidad(
            TipoConformidad.CONFORME_EXCEPCION,
            "Autorización de jefe de campo"
        )
        viewModel.procesarCargaRequisitos()
        viewModel.actualizarNumeroPrecinto("PREC-2026-091")

        assertFalse(viewModel.estadoGuia.value.puedeEmitir)

        val resultado = viewModel.procesarEmisionGuia()

        assertTrue(resultado is ResultadoEmisionGuia.BloqueadaSinTermico)
        assertFalse(resultado.esExitoso)
        assertTrue(resultado.mensaje.contains("térmico", ignoreCase = true))
        assertEquals(0, repositorioFalso.obtenerGuiasEmitidas().size)
    }

    @Test
    fun bloqueaEmisionSiFaltaNumeroDePrecinto() = runBlocking {
        repositorioFalso.medicionTermica = crearMedicionTermica()
        repositorioFalso.conformidad = crearConformidad(TipoConformidad.CONFORME_NORMAL, null)
        viewModel.procesarCargaRequisitos()
        viewModel.actualizarNumeroPrecinto("   ")

        val resultado = viewModel.procesarEmisionGuia()

        assertTrue(resultado is ResultadoEmisionGuia.BloqueadaSinPrecinto)
        assertFalse(resultado.esExitoso)
        assertNotNull(viewModel.estadoGuia.value.errorPrecinto)
        assertEquals(0, repositorioFalso.obtenerGuiasEmitidas().size)
    }

    private fun crearMedicionTermica(): MedicionTermica {
        return MedicionTermica(
            placaFurgon = "FURGON-01",
            codigoParihuela = "PAR-001",
            operador = "Capataz de Cuadrilla",
            temperaturaPunto1 = 12.0,
            temperaturaPunto2 = 13.0,
            temperaturaPunto3 = 14.0,
            temperaturaPromedio = 13.0
        )
    }

    private fun crearConformidad(
        tipo: TipoConformidad,
        motivo: String?
    ): RegistroConformidadDespacho {
        return RegistroConformidadDespacho(
            placaFurgon = "FURGON-01",
            operador = "Capataz de Cuadrilla",
            conteoParihuelas = 6,
            temperaturaPromedio = 13.0,
            tipoConformidad = tipo,
            motivoExcepcion = motivo,
            firmaResponsable = "Carlos Mendoza"
        )
    }

    private class EmitirGuiaRepositorioFalso : EmitirGuiaRepositorio {
        var medicionTermica: MedicionTermica? = null
        var conformidad: RegistroConformidadDespacho? = null
        private val guias = mutableListOf<GuiaElectronicaDespacho>()

        override suspend fun obtenerUltimaMedicionTermica(placaFurgon: String): MedicionTermica? {
            return medicionTermica
        }

        override suspend fun obtenerUltimaConformidad(placaFurgon: String): RegistroConformidadDespacho? {
            return conformidad
        }

        override suspend fun generarSiguienteNumeroGuia(fecha: Date): String {
            return "GR-AV-TEST-${(guias.size + 1).toString().padStart(4, '0')}"
        }

        override suspend fun guardarGuiaEmitida(guia: GuiaElectronicaDespacho) {
            guias.add(guia)
        }

        override suspend fun obtenerGuiasEmitidas(): List<GuiaElectronicaDespacho> {
            return guias.toList()
        }
    }
}
