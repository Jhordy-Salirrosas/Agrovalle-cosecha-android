package com.agrovalle.cosecha.data.local

import android.database.sqlite.SQLiteConstraintException
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.agrovalle.cosecha.data.local.entity.CierreDestajoOperadorEntity
import com.agrovalle.cosecha.data.local.entity.CierreDiarioEntity
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.DespachoEntity
import com.agrovalle.cosecha.data.local.entity.DespachoParihuelaEntity
import com.agrovalle.cosecha.data.local.entity.EstadoParihuela
import com.agrovalle.cosecha.data.local.entity.GuiaDespachoEntity
import com.agrovalle.cosecha.data.local.entity.ParihuelaEntity
import com.agrovalle.cosecha.data.local.entity.PesajeEntity
import com.agrovalle.cosecha.data.repository.GuiaElectronicaDespacho
import com.agrovalle.cosecha.data.repository.MedicionTermica
import com.agrovalle.cosecha.data.repository.RegistroConformidadDespacho
import com.agrovalle.cosecha.data.repository.TipoConformidad
import com.agrovalle.cosecha.util.FilaDestajoOperador
import com.agrovalle.cosecha.util.GeneradorCsvCierreDiario
import com.agrovalle.cosecha.viewmodel.DespachoViewModel
import com.agrovalle.cosecha.viewmodel.ResultadoValidacionParihuela
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

/**
 * Pruebas reales sobre Room en memoria (Robolectric) de todos los DAOs y repositorios
 * implementados en Sprint 3: Despacho, Control Térmico, Conformidad, Guía, Sincronización
 * y consultas SUM / GROUP BY de Cierre Diario.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AgroValleDaosYRepositoriosRoomTest {

    private lateinit var baseDatos: AgroValleDatabase

    @Before
    fun setUp() {
        baseDatos = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AgroValleDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        baseDatos.close()
    }

    @Test
    fun despachoRepositorioRoom_cargaMarcaDespachadaYQuitaRestauraSellada() = runBlocking {
        val parihuelaDao = baseDatos.parihuelaDao()
        parihuelaDao.insert(
            ParihuelaEntity(
                codigo = "PAR-ROOM-01",
                estado = EstadoParihuela.SELLADA,
                variedad = "Biloxi",
                cuartel = "Cuartel A",
                clp = "CLP-01",
                cuadrilla = "C-01",
                conteoJabas = 120,
                pisos = 4,
                horaInicio = Date(1700000000000L),
                horaSellado = Date(1700001000000L)
            )
        )

        val repo = baseDatos.crearDespachoRepositorio()
        val viewModel = DespachoViewModel(SavedStateHandle(), repo)
        viewModel.configurarDatosDespacho("FURGON-01", "Capataz")

        // 1. Escanear parihuela sellada -> se acepta y pasa a DESPACHADA en Room
        val aceptada = viewModel.procesarValidacionParihuela("PAR-ROOM-01")
        assertTrue(aceptada is ResultadoValidacionParihuela.Aceptada)
        assertEquals(EstadoParihuela.DESPACHADA, parihuelaDao.getByCodigo("PAR-ROOM-01")!!.estado)
        assertTrue(repo.estaParihuelaCargada("PAR-ROOM-01"))

        // 2. Re-escanear la misma parihuela -> rechazada por ya cargada
        val duplicada = viewModel.procesarValidacionParihuela("PAR-ROOM-01")
        assertTrue(duplicada is ResultadoValidacionParihuela.RechazadaYaCargada)

        // 3. Quitar parihuela cargada por error (AGV-018) -> vuelve a SELLADA en Room
        val quitada = viewModel.procesarQuitarParihuela("PAR-ROOM-01")
        assertTrue(quitada is ResultadoValidacionParihuela.Quitada)
        assertEquals(EstadoParihuela.SELLADA, parihuelaDao.getByCodigo("PAR-ROOM-01")!!.estado)
        assertFalse(repo.estaParihuelaCargada("PAR-ROOM-01"))
        assertEquals(0, viewModel.conteoParihuelasCargadas)
    }

    @Test
    fun despachoDao_indiceUnicoCodigoParihuelaImpideDuplicadoEnBd() = runBlocking {
        val parihuelaId = baseDatos.parihuelaDao().insert(
            ParihuelaEntity(
                codigo = "PAR-UNICA-01",
                estado = EstadoParihuela.SELLADA,
                variedad = "Ventura",
                cuartel = "Cuartel B",
                conteoJabas = 100
            )
        )
        val despachoId = baseDatos.despachoDao().insertarDespacho(
            DespachoEntity(
                placaFurgon = "FURGON-01",
                operador = "Capataz",
                fechaInicio = Date()
            )
        )
        val carga = DespachoParihuelaEntity(
            despachoId = despachoId,
            parihuelaId = parihuelaId,
            codigoParihuela = "PAR-UNICA-01",
            variedad = "Ventura",
            cuartel = "Cuartel B",
            conteoJabas = 100,
            estadoOriginal = EstadoParihuela.SELLADA,
            fechaHoraCarga = Date()
        )
        baseDatos.despachoDao().insertarCargaParihuela(carga)

        try {
            baseDatos.despachoDao().insertarCargaParihuela(carga)
            fail("Debió lanzar SQLiteConstraintException por código duplicado")
        } catch (_: SQLiteConstraintException) {
            // Esperado
        }
    }

    @Test
    fun flujoRoomTermicoConformidadGuiaYSincronizacionCompleto() = runBlocking {
        val clienteOk = object : com.agrovalle.cosecha.data.remote.ClienteSincronizacion {
            override suspend fun enviarRegistro(
                endpointUrl: String,
                tokenJwt: String?,
                tipoEntidad: String,
                payloadJson: String
            ) = com.agrovalle.cosecha.data.remote.RespuestaEnvioSincronizacion(
                codigoHttp = 200,
                exitoso = true,
                resultado = com.agrovalle.cosecha.data.remote.ClienteSincronizacionHttp.RESULTADO_EXITO,
                detalle = "OK simulado"
            )
        }
        val repoTermico = baseDatos.crearControlTermicoRepositorio()
        val repoConformidad = baseDatos.crearConformidadDespachoRepositorio()
        val repoGuia = baseDatos.crearEmitirGuiaRepositorio()
        val repoSync = baseDatos.crearSincronizacionRepositorio(clienteSincronizacion = clienteOk)

        // Crear despacho activo en Room
        val despachoId = baseDatos.despachoDao().insertarDespacho(
            DespachoEntity(
                placaFurgon = "FURGON-99",
                operador = "Capataz",
                estado = DespachoEntity.ESTADO_EN_CARGA,
                fechaInicio = Date()
            )
        )

        // 1. Guardar medición térmica (AGV-011)
        repoTermico.guardarMedicionTermica(
            MedicionTermica(
                placaFurgon = "FURGON-99",
                codigoParihuela = "PAR-01",
                operador = "Capataz",
                temperaturaPunto1 = 11.0,
                temperaturaPunto2 = 12.0,
                temperaturaPunto3 = 13.0,
                temperaturaPromedio = 12.0
            )
        )
        assertNotNull(repoGuia.obtenerUltimaMedicionTermica("FURGON-99"))

        // 2. Guardar conformidad por excepción (AGV-012)
        repoConformidad.guardarConformidad(
            RegistroConformidadDespacho(
                placaFurgon = "FURGON-99",
                operador = "Capataz",
                conteoParihuelas = 3,
                temperaturaPromedio = 12.0,
                tipoConformidad = TipoConformidad.CONFORME_EXCEPCION,
                motivoExcepcion = "Autorización de jefe de campo",
                firmaResponsable = "Ana Torres"
            )
        )
        assertNotNull(repoGuia.obtenerUltimaConformidad("FURGON-99"))

        // 3. Emitir guía con precinto (AGV-017)
        val numeroGuia = repoGuia.generarSiguienteNumeroGuia(Date(1700000000000L))
        repoGuia.guardarGuiaEmitida(
            GuiaElectronicaDespacho(
                numeroGuia = numeroGuia,
                numeroPrecinto = "PREC-777",
                placaFurgon = "FURGON-99",
                operador = "Capataz",
                conteoParihuelas = 3,
                temperaturaPromedio = 12.0,
                tipoConformidad = TipoConformidad.CONFORME_EXCEPCION,
                motivoExcepcion = "Autorización de jefe de campo",
                firmaResponsable = "Ana Torres"
            )
        )
        assertEquals(1, repoGuia.obtenerGuiasEmitidas().size)
        assertEquals(
            DespachoEntity.ESTADO_EMITIDO,
            baseDatos.despachoDao().obtenerDespachoPorId(despachoId)!!.estado
        )

        // Verificar restricción UNIQUE en numero_guia
        try {
            baseDatos.guiaDespachoDao().insertarGuia(
                GuiaDespachoEntity(
                    despachoId = despachoId,
                    numeroGuia = numeroGuia,
                    numeroPrecinto = "PREC-888",
                    placaFurgon = "FURGON-99",
                    operador = "Capataz",
                    conteoParihuelas = 3,
                    tempPromedio = 12.0,
                    tipoConformidad = TipoConformidad.CONFORME_NORMAL.name,
                    firmaResponsable = "Ana Torres",
                    fechaHoraEmision = Date()
                )
            )
            fail("Debió lanzar SQLiteConstraintException por numero_guia duplicado")
        } catch (_: SQLiteConstraintException) {
            // Esperado
        }

        // 4. Cola de sincronización debe tener los 3 registros encolados en Room (AGV-013)
        val resumenInicial = repoSync.obtenerResumenSincronizacion()
        assertEquals(3, resumenInicial.pendientes)
        assertEquals(0, resumenInicial.subidos)
        assertEquals(0, resumenInicial.fallidos)

        // Simular un registro fallido y verificar reintento
        val primerColaId = baseDatos.sincronizacionDao().obtenerTodos().first().id
        baseDatos.sincronizacionDao().actualizarEstadoRegistro(
            id = primerColaId,
            estado = ColaSincronizacionEntity.ESTADO_FALLIDO,
            ultimoError = "Timeout de red",
            fechaActualizacion = Date()
        )
        val resumenConFallo = repoSync.obtenerResumenSincronizacion()
        assertEquals(2, resumenConFallo.pendientes)
        assertEquals(1, resumenConFallo.fallidos)

        val trasSincronizar = repoSync.ejecutarSincronizacionPendientes()
        assertEquals(0, trasSincronizar.pendientes)
        assertEquals(2, trasSincronizar.subidos)
        assertEquals(1, trasSincronizar.fallidos)

        val trasReintento = repoSync.reintentarRegistrosFallidos()
        assertEquals(0, trasReintento.pendientes)
        assertEquals(3, trasReintento.subidos)
        assertEquals(0, trasReintento.fallidos)
        assertEquals(1, baseDatos.sincronizacionDao().obtenerLogsPorCola(primerColaId).size)
    }

    @Test
    fun cierreDiarioDao_consultasSumGroupByYGeneracionDeCsv() = runBlocking {
        val parihuelaDao = baseDatos.parihuelaDao()
        val pesajeDao = baseDatos.pesajeDao()
        val cierreDao = baseDatos.cierreDiarioDao()

        val idPar1 = parihuelaDao.insert(
            ParihuelaEntity(
                codigo = "PAR-CD-01",
                estado = EstadoParihuela.SELLADA,
                variedad = "Biloxi",
                cuartel = "Cuartel 01",
                clp = "CLP-01",
                cuadrilla = "C-01",
                conteoJabas = 70
            )
        )
        val idPar2 = parihuelaDao.insert(
            ParihuelaEntity(
                codigo = "PAR-CD-02",
                estado = EstadoParihuela.SELLADA,
                variedad = "Ventura",
                cuartel = "Cuartel 02",
                clp = "CLP-02",
                cuadrilla = "C-02",
                conteoJabas = 50
            )
        )

        val inicioDia = 1700000000000L
        val finDia = 1700086399999L

        // Pesajes dentro del día
        pesajeDao.insert(
            PesajeEntity(
                parihuelaId = idPar1,
                jornalero = "Juan Perez",
                cantidadJabas = 30,
                pesoKg = 90.0,
                fechaHora = Date(inicioDia + 10_000L)
            )
        )
        pesajeDao.insert(
            PesajeEntity(
                parihuelaId = idPar1,
                jornalero = "Juan Perez",
                cantidadJabas = 40,
                pesoKg = 120.5,
                fechaHora = Date(inicioDia + 20_000L)
            )
        )
        pesajeDao.insert(
            PesajeEntity(
                parihuelaId = idPar2,
                jornalero = "Maria Lopez",
                cantidadJabas = 50,
                pesoKg = 150.0,
                fechaHora = Date(inicioDia + 30_000L)
            )
        )
        // Pesaje de otro día (debe excluirse del rango)
        pesajeDao.insert(
            PesajeEntity(
                parihuelaId = idPar2,
                jornalero = "Maria Lopez",
                cantidadJabas = 99,
                pesoKg = 999.0,
                fechaHora = Date(inicioDia - 86_400_000L)
            )
        )

        // 1. SUM / GROUP BY por operador y cuadrilla
        val porOperador = cierreDao.consultarDestajoPorOperador(inicioDia, finDia)
        assertEquals(2, porOperador.size)
        assertEquals("Juan Perez", porOperador[0].operador)
        assertEquals("C-01", porOperador[0].cuadrilla)
        assertEquals(70, porOperador[0].totalJabas)
        assertEquals(210.5, porOperador[0].totalKilosNetos, 0.001)
        assertEquals(1, porOperador[0].totalParihuelas)

        assertEquals("Maria Lopez", porOperador[1].operador)
        assertEquals("C-02", porOperador[1].cuadrilla)
        assertEquals(50, porOperador[1].totalJabas)
        assertEquals(150.0, porOperador[1].totalKilosNetos, 0.001)

        // 2. Totales generales del día
        val totales = cierreDao.consultarTotalesDiarios(inicioDia, finDia)
        assertEquals(120, totales.totalJabas)
        assertEquals(360.5, totales.totalKilosNetos, 0.001)
        assertEquals(2, totales.totalParihuelas)

        // 3. SUM / GROUP BY por variedad y cuartel
        val porVariedadCuartel = cierreDao.consultarResumenPorVariedadYCuartel(inicioDia, finDia)
        assertEquals(2, porVariedadCuartel.size)
        assertEquals("Biloxi", porVariedadCuartel[0].variedad)
        assertEquals("Cuartel 01", porVariedadCuartel[0].cuartel)
        assertEquals(70, porVariedadCuartel[0].totalJabas)

        // 4. Integración directa con GeneradorCsvCierreDiario y persistencia en cierres_diarios
        val filasCsv = porOperador.map {
            FilaDestajoOperador(
                operador = it.operador,
                cuadrilla = it.cuadrilla,
                totalJabas = it.totalJabas,
                totalKilosNetos = it.totalKilosNetos,
                totalParihuelas = it.totalParihuelas,
                tarifaPorKilo = 1.5
            )
        }
        val csv = GeneradorCsvCierreDiario.generarCsvCierreDiario("2026-12-10", filasCsv)
        assertTrue(csv.contains("2026-12-10,TOTAL,,120,360.50,2,,540.75"))

        val cierreId = cierreDao.guardarCierreCompleto(
            cierre = CierreDiarioEntity(
                fechaCierre = "2026-12-10",
                fundo = "Fundo Principal Virú",
                jornada = "Mañana",
                operadorCierre = "Capataz",
                totalJabas = totales.totalJabas,
                totalKilosNetos = totales.totalKilosNetos,
                totalParihuelas = totales.totalParihuelas,
                totalMontoDestajo = filasCsv.sumOf { it.montoDestajo },
                fechaHoraGeneracion = Date()
            ),
            destajos = filasCsv.map {
                CierreDestajoOperadorEntity(
                    cierreDiarioId = 0L,
                    operador = it.operador,
                    cuadrilla = it.cuadrilla,
                    totalJabas = it.totalJabas,
                    totalKilosNetos = it.totalKilosNetos,
                    totalParihuelas = it.totalParihuelas,
                    tarifaKg = it.tarifaPorKilo,
                    montoDestajo = it.montoDestajo
                )
            }
        )
        assertNotNull(cierreDao.obtenerCierrePorFecha("2026-12-10"))
        assertEquals(2, cierreDao.obtenerDestajosPorCierre(cierreId).size)
    }
}
