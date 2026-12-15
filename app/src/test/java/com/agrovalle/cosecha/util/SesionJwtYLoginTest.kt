package com.agrovalle.cosecha.util

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.agrovalle.cosecha.data.local.AlmacenTokenJwtSeguro
import com.agrovalle.cosecha.viewmodel.LoginViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pruebas unitarias de autenticación con token JWT ([JwtUtil], [AlmacenTokenJwtSeguro] y [LoginViewModel]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SesionJwtYLoginTest {

    private lateinit var contexto: Context
    private lateinit var almacenSeguro: AlmacenTokenJwtSeguro

    @Before
    fun setUp() {
        contexto = ApplicationProvider.getApplicationContext()
        almacenSeguro = AlmacenTokenJwtSeguro(contexto)
        almacenSeguro.limpiarToken()
    }

    @Test
    fun jwtUtil_validaFormatoExtraeClaimsYDetectaExpiracion() {
        val ahoraSeg = 1_800_000_000L
        val tokenVigente = JwtUtil.construirJwtDePrueba(
            usuario = "j.salirrosas",
            rol = "Capataz",
            expiraEnEpochSegundos = ahoraSeg + 3600L
        )
        val tokenExpirado = JwtUtil.construirJwtDePrueba(
            usuario = "j.salirrosas",
            rol = "Capataz",
            expiraEnEpochSegundos = ahoraSeg - 60L
        )

        assertTrue(JwtUtil.esFormatoJwtValido(tokenVigente))
        assertEquals("j.salirrosas", JwtUtil.extraerUsuario(tokenVigente))
        assertEquals((ahoraSeg + 3600L) * 1000L, JwtUtil.extraerExpiracionMs(tokenVigente))
        assertFalse(JwtUtil.estaExpirado(tokenVigente, ahoraSeg * 1000L))
        assertTrue(JwtUtil.estaExpirado(tokenExpirado, ahoraSeg * 1000L))

        assertFalse(JwtUtil.esFormatoJwtValido(null))
        assertFalse(JwtUtil.esFormatoJwtValido(""))
        assertFalse(JwtUtil.esFormatoJwtValido("token-sin-puntos"))
        assertFalse(JwtUtil.esFormatoJwtValido("solo.dospartes"))
        assertFalse(JwtUtil.esFormatoJwtValido("aaa.no_es_json_valido.ccc"))
    }

    @Test
    fun almacenTokenJwtSeguro_guardaLeeVerificaVigenciaYLimpia() {
        val ahoraMs = 1_800_000_000_000L
        val tokenVigente = JwtUtil.construirJwtDePrueba(
            usuario = "capataz.viru",
            rol = "Capataz",
            expiraEnEpochSegundos = (ahoraMs / 1000L) + 1800L
        )

        assertFalse(almacenSeguro.tieneSesionActiva(ahoraMs))
        assertNull(almacenSeguro.obtenerToken())

        almacenSeguro.guardarToken(tokenVigente)

        assertEquals(tokenVigente, almacenSeguro.obtenerToken())
        assertEquals("capataz.viru", almacenSeguro.obtenerUsuario())
        assertTrue(almacenSeguro.tieneSesionActiva(ahoraMs))
        assertFalse(almacenSeguro.estaExpirado(ahoraMs))
        assertTrue(almacenSeguro.estaExpirado(ahoraMs + 3_600_000L))

        almacenSeguro.limpiarToken()
        assertNull(almacenSeguro.obtenerToken())
        assertFalse(almacenSeguro.tieneSesionActiva(ahoraMs))
    }

    @Test
    fun loginViewModel_validaYGuardaTokenJwtEnFlujoNormalYTras401() {
        val ahoraMs = 1_800_000_000_000L
        val handle = SavedStateHandle()
        val viewModel = LoginViewModel(handle)

        // 1. Ingreso normal sin token permite continuar en modo offline
        val resOffline = viewModel.validarYGuardarTokenJwt(
            tokenJwt = "",
            usuario = "capataz.campo",
            exigirTokenObligatorio = false,
            almacenToken = almacenSeguro,
            ahoraMs = ahoraMs
        )
        assertTrue(resOffline is LoginViewModel.ResultadoValidacionTokenJwt.OmitidoModoOffline)

        // 2. Al volver por sesión expirada (401), token vacío debe ser rechazado
        val resObligatorioVacio = viewModel.validarYGuardarTokenJwt(
            tokenJwt = "   ",
            usuario = "capataz.campo",
            exigirTokenObligatorio = true,
            almacenToken = almacenSeguro,
            ahoraMs = ahoraMs
        )
        assertTrue(resObligatorioVacio is LoginViewModel.ResultadoValidacionTokenJwt.Invalido)
        assertNull(almacenSeguro.obtenerToken())

        // 3. Formato inválido es rechazado
        val resFormatoInvalido = viewModel.validarYGuardarTokenJwt(
            tokenJwt = "jwt.invalido",
            usuario = "capataz.campo",
            exigirTokenObligatorio = true,
            almacenToken = almacenSeguro,
            ahoraMs = ahoraMs
        )
        assertTrue(resFormatoInvalido is LoginViewModel.ResultadoValidacionTokenJwt.Invalido)
        assertNull(almacenSeguro.obtenerToken())

        // 4. Token expirado es rechazado
        val tokenExpirado = JwtUtil.construirJwtDePrueba(
            usuario = "capataz.campo",
            rol = "Capataz",
            expiraEnEpochSegundos = (ahoraMs / 1000L) - 30L
        )
        val resExpirado = viewModel.validarYGuardarTokenJwt(
            tokenJwt = tokenExpirado,
            usuario = "capataz.campo",
            exigirTokenObligatorio = true,
            almacenToken = almacenSeguro,
            ahoraMs = ahoraMs
        )
        assertTrue(resExpirado is LoginViewModel.ResultadoValidacionTokenJwt.Invalido)
        assertNull(almacenSeguro.obtenerToken())

        // 5. Token vigente se guarda de forma segura y publica usuario en sesión
        val tokenValido = JwtUtil.construirJwtDePrueba(
            usuario = "capataz.campo",
            rol = "Capataz",
            expiraEnEpochSegundos = (ahoraMs / 1000L) + 7200L
        )
        val resValido = viewModel.validarYGuardarTokenJwt(
            tokenJwt = tokenValido,
            usuario = "capataz.campo",
            exigirTokenObligatorio = true,
            almacenToken = almacenSeguro,
            ahoraMs = ahoraMs
        )
        assertTrue(resValido is LoginViewModel.ResultadoValidacionTokenJwt.GuardadoValido)
        assertEquals(tokenValido, almacenSeguro.obtenerToken())
        assertTrue(almacenSeguro.tieneSesionActiva(ahoraMs))

        val sesion = viewModel.iniciarTurno()
        assertEquals(SesionTurno.ROL_CAPATAZ, sesion.rol)
        assertEquals("capataz.campo", SesionTurno.operador.value)
    }
}
