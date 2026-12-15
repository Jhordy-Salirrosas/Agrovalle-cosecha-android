package com.agrovalle.cosecha.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.EstadoParihuela
import com.agrovalle.cosecha.data.local.entity.ParihuelaEntity
import com.agrovalle.cosecha.data.local.entity.PesajeEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

/**
 * Pruebas unitarias de [ReporteCierreDiarioViewModel] sobre Room real (Robolectric):
 * verifica las consultas `SUM` / `GROUP BY`, el cálculo de destajo, la generación de CSV
 * exportable y la persistencia en `cierres_diarios`, `cierre_destajo_operador` y `cola_sincronizacion`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReporteCierreDiarioViewModelTest {

    private lateinit var baseDatos: AgroValleDatabase
    private lateinit var savedStateHandle: SavedStateHandle
    private lateinit var viewModel: ReporteCierreDiarioViewModel

    private val inicioDia = 1700000000000L
    private val finDia = 1700086399999L

    @Before
    fun setUp() {
        baseDatos = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AgroValleDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()
        savedStateHandle = SavedStateHandle()
        viewModel = ReporteCierreDiarioViewModel(
            savedStateHandle = savedStateHandle,
            repositorio = baseDatos.crearCierreDiarioRepositorio()
        )
        viewModel.configurarContexto(
            operador = "Capataz de Cuadrilla",
            jornada = "Jornada Mañana",
            fundo = "Fundo Principal Virú",
            fechaCierre = "2026-12-10"
        )
    }

    @After
    fun tearDown() {
        baseDatos.close()
    }

    @Test
    fun cargarReporteUsaConsultasSumGroupByRealesYGeneraCsvConTotales() = runBlocking {
        poblarPesajesDeEjemplo()

        viewModel.procesarCargaReporte(inicioDia, finDia)

        val estado = viewModel.estadoReporte.value
        assertEquals(2, estado.filasDestajo.size)
        assertEquals(2, estado.resumenVariedadCuartel.size)
        assertEquals(100, estado.totalJabas)
        assertEquals(300.5, estado.totalKilosNetos, 0.001)
        assertEquals(2, estado.totalParihuelas)
        assertEquals(450.75, estado.totalMontoDestajo, 0.001)

        val csv = viewModel.obtenerCsvParaExportar()
        assertTrue(csv.contains("fecha,operador,cuadrilla,jabas,kilos_netos,parihuelas,tarifa_kg,monto_destajo"))
        assertTrue(csv.contains("2026-12-10,Juan Perez,C-01,40,120.50,1,1.50,180.75"))
        assertTrue(csv.contains("2026-12-10,Maria Lopez,C-02,60,180.00,1,1.50,270.00"))
        assertTrue(csv.contains("2026-12-10,TOTAL,,100,300.50,2,,450.75"))
    }

    @Test
    fun actualizarTarifaRecalculaDestajoYActualizaCsvYSavedStateHandle() = runBlocking {
        poblarPesajesDeEjemplo()
        viewModel.procesarCargaReporte(inicioDia, finDia)

        viewModel.actualizarTarifaPorKilo("2.00")

        val estado = viewModel.estadoReporte.value
        assertEquals(2.0, estado.tarifaPorKilo, 0.001)
        assertEquals(601.0, estado.totalMontoDestajo, 0.001)
        assertEquals(2.0, savedStateHandle.get<Double>(ReporteCierreDiarioViewModel.CLAVE_TARIFA_KG)!!, 0.001)
        assertTrue(estado.contenidoCsv.contains("2026-12-10,TOTAL,,100,300.50,2,,601.00"))
    }

    @Test
    fun guardarCierrePersisteEnRoomYEncolaParaSincronizacion() = runBlocking {
        poblarPesajesDeEjemplo()
        viewModel.procesarCargaReporte(inicioDia, finDia)

        val cierreId = viewModel.procesarGuardarCierre()

        assertTrue(cierreId > 0L)
        assertTrue(viewModel.estadoReporte.value.cierreGuardado)
        val cierreGuardado = baseDatos.cierreDiarioDao().obtenerCierrePorFecha("2026-12-10")
        assertEquals(100, cierreGuardado!!.totalJabas)
        assertEquals(2, baseDatos.cierreDiarioDao().obtenerDestajosPorCierre(cierreId).size)
        assertEquals(
            1,
            baseDatos.sincronizacionDao().contarPorEstado(ColaSincronizacionEntity.ESTADO_PENDIENTE)
        )
    }

    @Test
    fun diaSinPesajesGeneraTotalesEnCeroYCsvVacioValido() = runBlocking {
        viewModel.procesarCargaReporte(inicioDia, finDia)

        val estado = viewModel.estadoReporte.value
        assertEquals(0, estado.filasDestajo.size)
        assertEquals(0, estado.totalJabas)
        assertEquals(0.0, estado.totalKilosNetos, 0.001)
        assertEquals(0.0, estado.totalMontoDestajo, 0.001)
        assertTrue(viewModel.obtenerCsvParaExportar().contains("2026-12-10,TOTAL,,0,0.00,0,,0.00"))
    }

    private suspend fun poblarPesajesDeEjemplo() {
        val parihuelaDao = baseDatos.parihuelaDao()
        val pesajeDao = baseDatos.pesajeDao()

        val idPar1 = parihuelaDao.insert(
            ParihuelaEntity(
                codigo = "PAR-REP-01",
                estado = EstadoParihuela.SELLADA,
                variedad = "Biloxi",
                cuartel = "Cuartel 01",
                clp = "CLP-01",
                cuadrilla = "C-01",
                conteoJabas = 40
            )
        )
        val idPar2 = parihuelaDao.insert(
            ParihuelaEntity(
                codigo = "PAR-REP-02",
                estado = EstadoParihuela.SELLADA,
                variedad = "Ventura",
                cuartel = "Cuartel 02",
                clp = "CLP-02",
                cuadrilla = "C-02",
                conteoJabas = 60
            )
        )

        pesajeDao.insert(
            PesajeEntity(
                parihuelaId = idPar1,
                jornalero = "Juan Perez",
                cantidadJabas = 40,
                pesoKg = 120.5,
                fechaHora = Date(inicioDia + 5_000L)
            )
        )
        pesajeDao.insert(
            PesajeEntity(
                parihuelaId = idPar2,
                jornalero = "Maria Lopez",
                cantidadJabas = 60,
                pesoKg = 180.0,
                fechaHora = Date(inicioDia + 15_000L)
            )
        )
    }
}
