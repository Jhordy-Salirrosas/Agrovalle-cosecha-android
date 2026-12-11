package com.agrovalle.cosecha.view

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.repository.ConformidadDespachoRepositorioRoom
import com.agrovalle.cosecha.data.repository.ControlTermicoRepositorioRoom
import com.agrovalle.cosecha.data.repository.EmitirGuiaRepositorioRoom
import com.agrovalle.cosecha.data.repository.MedicionTermica
import com.agrovalle.cosecha.data.repository.TipoConformidad
import com.agrovalle.cosecha.util.FirmaUtil
import com.agrovalle.cosecha.viewmodel.ConformidadDespachoViewModel
import com.agrovalle.cosecha.viewmodel.EmitirGuiaViewModel
import com.agrovalle.cosecha.viewmodel.ResultadoConformidad
import com.agrovalle.cosecha.viewmodel.ResultadoEmisionGuia
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

/**
 * Pruebas unitarias de firma manuscrita con Canvas propio ([LienzoFirmaView], [FirmaUtil])
 * y su propagación en Conformidad (AGV-012) y Guía Electrónica (AGV-017) sobre Room.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FirmaCanvasYFlujoTest {

    private lateinit var contexto: Context
    private lateinit var baseDatos: AgroValleDatabase

    @Before
    fun setUp() {
        contexto = ApplicationProvider.getApplicationContext()
        baseDatos = Room.inMemoryDatabaseBuilder(contexto, AgroValleDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        baseDatos.close()
    }

    @Test
    fun lienzoFirma_iniciaVacioDibujaExportaBase64YLimpia() {
        val lienzo = LienzoFirmaView(contexto)
        assertFalse(lienzo.tieneTrazos())
        assertNull(lienzo.exportarBitmap())
        assertNull(lienzo.exportarBase64())

        var ultimoEstadoEscuchador: Boolean? = null
        lienzo.asignarEscuchadorCambio { tieneFirma -> ultimoEstadoEscuchador = tieneFirma }

        // Simula dibujo táctil en el Canvas
        val ahora = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(ahora, ahora, MotionEvent.ACTION_DOWN, 20f, 30f, 0)
        val move = MotionEvent.obtain(ahora, ahora + 10, MotionEvent.ACTION_MOVE, 180f, 95f, 0)
        val up = MotionEvent.obtain(ahora, ahora + 20, MotionEvent.ACTION_UP, 180f, 95f, 0)
        lienzo.onTouchEvent(down)
        lienzo.onTouchEvent(move)
        lienzo.onTouchEvent(up)
        down.recycle()
        move.recycle()
        up.recycle()

        assertTrue(lienzo.tieneTrazos())
        assertEquals(true, ultimoEstadoEscuchador)

        val firmaBase64 = lienzo.exportarBase64()
        assertNotNull(firmaBase64)
        assertTrue(FirmaUtil.esFirmaBase64Valida(firmaBase64))

        val bitmapDecodificado = FirmaUtil.base64ABitmap(firmaBase64)
        assertNotNull(bitmapDecodificado)
        assertTrue((bitmapDecodificado?.width ?: 0) > 0)
        assertTrue((bitmapDecodificado?.height ?: 0) > 0)

        // Limpiar firma reinicia el Canvas
        lienzo.limpiarFirma()
        assertFalse(lienzo.tieneTrazos())
        assertEquals(false, ultimoEstadoEscuchador)
        assertNull(lienzo.exportarBase64())
    }

    @Test
    fun firmaUtil_rechazaCadenasVaciasOInvalidas() {
        assertFalse(FirmaUtil.esFirmaBase64Valida(null))
        assertFalse(FirmaUtil.esFirmaBase64Valida("   "))
        assertNull(FirmaUtil.base64ABitmap(null))
        assertNull(FirmaUtil.base64ABitmap("%%%no-es-base64%%%"))
    }

    @Test
    fun firmaDibujadaSeAdjuntaAConformidadYSeHeredaEnGuiaYRoom() = runBlocking {
        val lienzo = LienzoFirmaView(contexto)
        lienzo.agregarTrazo(15f, 25f, 220f, 110f)
        val firmaBase64 = lienzo.exportarBase64()
        assertNotNull(firmaBase64)

        val placa = "FURGON-FIRMA-01"
        val ahora = Date()

        // 1. Registrar medición térmica completa para habilitar emisión de guía
        val repoTermico = ControlTermicoRepositorioRoom(
            controlTermicoDao = baseDatos.controlTermicoDao(),
            despachoDao = baseDatos.despachoDao(),
            sincronizacionDao = baseDatos.sincronizacionDao()
        )
        repoTermico.guardarMedicionTermica(
            MedicionTermica(
                placaFurgon = placa,
                codigoParihuela = "PAR-FIRMA-01",
                operador = "Capataz Virú",
                temperaturaPunto1 = 11.5,
                temperaturaPunto2 = 12.0,
                temperaturaPunto3 = 12.5,
                temperaturaPromedio = 12.0,
                fechaHoraRegistro = ahora
            )
        )

        // 2. Registrar conformidad con firma Base64 del Canvas
        val repoConformidad = ConformidadDespachoRepositorioRoom(
            despachoDao = baseDatos.despachoDao(),
            conformidadDao = baseDatos.conformidadDespachoDao(),
            sincronizacionDao = baseDatos.sincronizacionDao()
        )
        val handleConformidad = SavedStateHandle()
        val vmConformidad = ConformidadDespachoViewModel(handleConformidad, repoConformidad)
        vmConformidad.configurarDatosIniciales(placa, "Capataz Virú", 3, 12.0)
        vmConformidad.seleccionarTipoConformidad(TipoConformidad.CONFORME_NORMAL)
        vmConformidad.actualizarFirmaResponsable("Ing. Luis Paredes")
        vmConformidad.actualizarFirmaBase64(firmaBase64)

        assertTrue(vmConformidad.estadoConformidad.value.tieneFirmaDibujada)
        assertEquals(firmaBase64, handleConformidad.get<String>(ConformidadDespachoViewModel.CLAVE_FIRMA_BASE64))

        val resultadoConf = vmConformidad.procesarRegistroConformidad(ahora)
        assertTrue(resultadoConf is ResultadoConformidad.Registrada)
        val conformidadGuardada = baseDatos.conformidadDespachoDao().obtenerUltimaConformidad(placa)
        assertNotNull(conformidadGuardada)
        assertEquals(firmaBase64, conformidadGuardada?.firmaBase64)

        // 3. Emitir guía electrónica y verificar que hereda firma_base64 y constancia
        val repoGuia = EmitirGuiaRepositorioRoom(
            despachoDao = baseDatos.despachoDao(),
            controlTermicoDao = baseDatos.controlTermicoDao(),
            conformidadDao = baseDatos.conformidadDespachoDao(),
            guiaDao = baseDatos.guiaDespachoDao(),
            sincronizacionDao = baseDatos.sincronizacionDao()
        )
        val vmGuia = EmitirGuiaViewModel(SavedStateHandle(), repoGuia)
        vmGuia.configurarContextoGuia(placa, "Capataz Virú", 3)
        vmGuia.procesarCargaRequisitos()
        vmGuia.actualizarNumeroPrecinto("PREC-FIRMA-99")

        val resultadoGuia = vmGuia.procesarEmisionGuia(ahora)
        assertTrue(resultadoGuia is ResultadoEmisionGuia.Emitida)
        val emitida = resultadoGuia as ResultadoEmisionGuia.Emitida
        assertEquals(firmaBase64, emitida.guia.firmaBase64)
        assertTrue(emitida.constanciaTexto.contains("(firma manuscrita adjunta)"))

        val guiaRoom = baseDatos.guiaDespachoDao().obtenerGuiaPorNumero(emitida.guia.numeroGuia)
        assertNotNull(guiaRoom)
        assertEquals(firmaBase64, guiaRoom?.firmaBase64)
    }
}
