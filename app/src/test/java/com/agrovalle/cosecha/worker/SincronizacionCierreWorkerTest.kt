package com.agrovalle.cosecha.worker

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.LogSincronizacionEntity
import com.agrovalle.cosecha.data.remote.ClienteSincronizacion
import com.agrovalle.cosecha.data.remote.ClienteSincronizacionHttp
import com.agrovalle.cosecha.data.remote.RespuestaEnvioSincronizacion
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

/**
 * Pruebas unitarias de [SincronizacionCierreWorker] sobre Room real en memoria (Robolectric + work-testing):
 * - Envío exitoso (`SUBIDO` + log HTTP 200).
 * - Error de red recuperable (`FALLIDO` + `Result.retry()` para backoff exponencial).
 * - Límite de reintentos agotado (`Result.failure()`).
 * - Error de autorización 401 (`Result.failure()` sin reintentar indefinidamente).
 * - Reintento de fallidos (`FALLIDO -> SUBIDO` + auditoría completa en `log_sincronizacion`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SincronizacionCierreWorkerTest {

    private lateinit var contexto: Context
    private lateinit var baseDatos: AgroValleDatabase
    private lateinit var almacenTokenPrueba: AlmacenTokenMemoriaPrueba

    @Before
    fun setUp() {
        contexto = ApplicationProvider.getApplicationContext()
        baseDatos = Room.inMemoryDatabaseBuilder(contexto, AgroValleDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        almacenTokenPrueba = AlmacenTokenMemoriaPrueba()
        SincronizacionCierreWorker.proveedorBaseDatos = { baseDatos }
        SincronizacionCierreWorker.proveedorAlmacenToken = { almacenTokenPrueba }
    }

    @After
    fun tearDown() {
        SincronizacionCierreWorker.proveedorBaseDatos = null
        SincronizacionCierreWorker.proveedorCliente = null
        SincronizacionCierreWorker.proveedorAlmacenToken = null
        baseDatos.close()
    }

    @Test
    fun doWork_subePendientesYRegistraLogExito() = runBlocking {
        val dao = baseDatos.sincronizacionDao()
        val id1 = dao.encolarRegistro(crearPendiente("GUIA_DESPACHO", 1L, "GR-AV-0001"))
        val id2 = dao.encolarRegistro(crearPendiente("CONFORMIDAD", 2L, "FURGON-01"))
        val tokenVigente = com.agrovalle.cosecha.util.JwtUtil.construirJwtDePrueba(
            usuario = "capataz.viru",
            rol = "Capataz",
            expiraEnEpochSegundos = (System.currentTimeMillis() / 1000L) + 3600L
        )
        almacenTokenPrueba.guardarToken(tokenVigente, "capataz.viru")

        val endpointsRecibidos = mutableListOf<String>()
        val tokensRecibidos = mutableListOf<String?>()
        SincronizacionCierreWorker.proveedorCliente = {
            object : ClienteSincronizacion {
                override suspend fun enviarRegistro(
                    endpointUrl: String,
                    tokenJwt: String?,
                    tipoEntidad: String,
                    payloadJson: String
                ): RespuestaEnvioSincronizacion {
                    endpointsRecibidos.add(endpointUrl)
                    tokensRecibidos.add(tokenJwt)
                    return RespuestaEnvioSincronizacion(
                        codigoHttp = 200,
                        exitoso = true,
                        resultado = ClienteSincronizacionHttp.RESULTADO_EXITO,
                        detalle = "Sincronizado OK"
                    )
                }
            }
        }

        val worker = TestListenableWorkerBuilder<SincronizacionCierreWorker>(contexto)
            .setInputData(
                workDataOf(
                    SincronizacionCierreWorker.CLAVE_ENDPOINT_URL to "https://endpoint.pruebas.local/sync"
                )
            )
            .build()

        val resultado = worker.doWork()

        assertTrue(resultado is ListenableWorker.Result.Success)
        val salida = (resultado as ListenableWorker.Result.Success).outputData
        assertEquals(2, salida.getInt(SincronizacionCierreWorker.CLAVE_SALIDA_SUBIDOS, -1))
        assertEquals(0, salida.getInt(SincronizacionCierreWorker.CLAVE_SALIDA_FALLIDOS, -1))
        assertEquals(2, dao.contarPorEstado(ColaSincronizacionEntity.ESTADO_SUBIDO))
        assertEquals(0, dao.contarPorEstado(ColaSincronizacionEntity.ESTADO_PENDIENTE))
        assertEquals(listOf("https://endpoint.pruebas.local/sync", "https://endpoint.pruebas.local/sync"), endpointsRecibidos)
        assertEquals(listOf(tokenVigente, tokenVigente), tokensRecibidos)

        val logs1 = dao.obtenerLogsPorCola(id1)
        val logs2 = dao.obtenerLogsPorCola(id2)
        assertEquals(1, logs1.size)
        assertEquals(200, logs1[0].codigoHttp)
        assertEquals(LogSincronizacionEntity.RESULTADO_EXITO, logs1[0].resultado)
        assertEquals(1, logs2.size)
    }

    @Test
    fun doWork_errorDeRedMarcaFallidoRegistraLogYRetornaRetryParaBackoff() = runBlocking {
        val dao = baseDatos.sincronizacionDao()
        val id = dao.encolarRegistro(crearPendiente("MEDICION_TERMICA", 10L, "FURGON-02"))

        SincronizacionCierreWorker.proveedorCliente = {
            object : ClienteSincronizacion {
                override suspend fun enviarRegistro(
                    endpointUrl: String,
                    tokenJwt: String?,
                    tipoEntidad: String,
                    payloadJson: String
                ) = RespuestaEnvioSincronizacion(
                    codigoHttp = 0,
                    exitoso = false,
                    resultado = ClienteSincronizacionHttp.RESULTADO_ERROR_RED,
                    detalle = "Sin conexión al servidor"
                )
            }
        }

        val worker = TestListenableWorkerBuilder<SincronizacionCierreWorker>(contexto)
            .setRunAttemptCount(0)
            .build()

        val resultado = worker.doWork()

        assertTrue(resultado is ListenableWorker.Result.Retry)
        assertEquals(1, dao.contarPorEstado(ColaSincronizacionEntity.ESTADO_FALLIDO))
        val item = dao.obtenerTodos().first()
        assertEquals(1, item.intentos)
        assertEquals("Sin conexión al servidor", item.ultimoError)

        val logs = dao.obtenerLogsPorCola(id)
        assertEquals(1, logs.size)
        assertEquals(0, logs[0].codigoHttp)
        assertEquals(LogSincronizacionEntity.RESULTADO_ERROR_RED, logs[0].resultado)
    }

    @Test
    fun doWork_alSuperarMaximoReintentosRetornaFailure() = runBlocking {
        val dao = baseDatos.sincronizacionDao()
        dao.encolarRegistro(crearPendiente("GUIA_DESPACHO", 20L, "GR-AV-0020"))

        SincronizacionCierreWorker.proveedorCliente = {
            object : ClienteSincronizacion {
                override suspend fun enviarRegistro(
                    endpointUrl: String,
                    tokenJwt: String?,
                    tipoEntidad: String,
                    payloadJson: String
                ) = RespuestaEnvioSincronizacion(
                    codigoHttp = 503,
                    exitoso = false,
                    resultado = ClienteSincronizacionHttp.RESULTADO_ERROR_SERVIDOR,
                    detalle = "Servidor no disponible"
                )
            }
        }

        val worker = TestListenableWorkerBuilder<SincronizacionCierreWorker>(contexto)
            .setRunAttemptCount(SincronizacionCierreWorker.MAX_REINTENTOS)
            .build()

        val resultado = worker.doWork()

        assertTrue(resultado is ListenableWorker.Result.Failure)
        assertEquals(1, dao.contarPorEstado(ColaSincronizacionEntity.ESTADO_FALLIDO))
    }

    @Test
    fun doWork_errorAuth401LimpiaTokenMarcaSesionExpiradaYConservaLaCola() = runBlocking {
        val dao = baseDatos.sincronizacionDao()
        val id = dao.encolarRegistro(crearPendiente("CIERRE_DIARIO", 30L, "Cierre 2026-12-10"))
        val tokenVigente = com.agrovalle.cosecha.util.JwtUtil.construirJwtDePrueba(
            usuario = "capataz.viru",
            rol = "Capataz",
            expiraEnEpochSegundos = (System.currentTimeMillis() / 1000L) + 3600L
        )
        almacenTokenPrueba.guardarToken(tokenVigente, "capataz.viru")

        SincronizacionCierreWorker.proveedorCliente = {
            object : ClienteSincronizacion {
                override suspend fun enviarRegistro(
                    endpointUrl: String,
                    tokenJwt: String?,
                    tipoEntidad: String,
                    payloadJson: String
                ) = RespuestaEnvioSincronizacion(
                    codigoHttp = 401,
                    exitoso = false,
                    resultado = ClienteSincronizacionHttp.RESULTADO_ERROR_AUTH,
                    detalle = "Token expirado"
                )
            }
        }

        val worker = TestListenableWorkerBuilder<SincronizacionCierreWorker>(contexto)
            .setRunAttemptCount(0)
            .build()

        val resultado = worker.doWork()

        assertTrue(resultado is ListenableWorker.Result.Failure)
        val salida = (resultado as ListenableWorker.Result.Failure).outputData
        assertTrue(salida.getBoolean(SincronizacionCierreWorker.CLAVE_SALIDA_SESION_EXPIRADA, false))
        assertNull(almacenTokenPrueba.obtenerToken())
        // La cola NO se pierde tras 401
        assertEquals(1, dao.obtenerTodos().size)
        assertEquals(1, dao.contarPorEstado(ColaSincronizacionEntity.ESTADO_FALLIDO))

        val logs = dao.obtenerLogsPorCola(id)
        assertEquals(1, logs.size)
        assertEquals(401, logs[0].codigoHttp)
        assertEquals(LogSincronizacionEntity.RESULTADO_ERROR_AUTH, logs[0].resultado)
    }

    @Test
    fun doWork_tokenLocalmenteExpiradoLimpiaTokenYConservaColaSinLlamarHttp() = runBlocking {
        val dao = baseDatos.sincronizacionDao()
        dao.encolarRegistro(crearPendiente("GUIA_DESPACHO", 31L, "GR-AV-0031"))
        val tokenExpirado = com.agrovalle.cosecha.util.JwtUtil.construirJwtDePrueba(
            usuario = "capataz.viru",
            rol = "Capataz",
            expiraEnEpochSegundos = (System.currentTimeMillis() / 1000L) - 120L
        )
        almacenTokenPrueba.guardarToken(tokenExpirado, "capataz.viru")

        var invocacionesHttp = 0
        SincronizacionCierreWorker.proveedorCliente = {
            object : ClienteSincronizacion {
                override suspend fun enviarRegistro(
                    endpointUrl: String,
                    tokenJwt: String?,
                    tipoEntidad: String,
                    payloadJson: String
                ): RespuestaEnvioSincronizacion {
                    invocacionesHttp++
                    return RespuestaEnvioSincronizacion(200, true, ClienteSincronizacionHttp.RESULTADO_EXITO, "OK")
                }
            }
        }

        val worker = TestListenableWorkerBuilder<SincronizacionCierreWorker>(contexto).build()
        val resultado = worker.doWork()

        assertTrue(resultado is ListenableWorker.Result.Failure)
        val salida = (resultado as ListenableWorker.Result.Failure).outputData
        assertTrue(salida.getBoolean(SincronizacionCierreWorker.CLAVE_SALIDA_SESION_EXPIRADA, false))
        assertEquals(0, invocacionesHttp)
        assertNull(almacenTokenPrueba.obtenerToken())
        assertEquals(1, dao.contarPorEstado(ColaSincronizacionEntity.ESTADO_PENDIENTE))
    }

    @Test
    fun doWork_reintentoDeFallidosRecuperaRegistroYConservaHistorialEnLog() = runBlocking {
        val dao = baseDatos.sincronizacionDao()
        val id = dao.encolarRegistro(
            crearPendiente("GUIA_DESPACHO", 40L, "GR-AV-0040").copy(
                estado = ColaSincronizacionEntity.ESTADO_FALLIDO,
                intentos = 1,
                ultimoError = "Error previo de red"
            )
        )

        SincronizacionCierreWorker.proveedorCliente = {
            object : ClienteSincronizacion {
                override suspend fun enviarRegistro(
                    endpointUrl: String,
                    tokenJwt: String?,
                    tipoEntidad: String,
                    payloadJson: String
                ) = RespuestaEnvioSincronizacion(
                    codigoHttp = 201,
                    exitoso = true,
                    resultado = ClienteSincronizacionHttp.RESULTADO_EXITO,
                    detalle = "Subido en reintento"
                )
            }
        }

        val worker = TestListenableWorkerBuilder<SincronizacionCierreWorker>(contexto)
            .setInputData(
                workDataOf(SincronizacionCierreWorker.CLAVE_REINTENTAR_FALLIDOS to true)
            )
            .build()

        val resultado = worker.doWork()

        assertTrue(resultado is ListenableWorker.Result.Success)
        assertEquals(1, dao.contarPorEstado(ColaSincronizacionEntity.ESTADO_SUBIDO))
        assertEquals(0, dao.contarPorEstado(ColaSincronizacionEntity.ESTADO_FALLIDO))
        val actualizado = dao.obtenerTodos().first()
        assertEquals(2, actualizado.intentos)
        assertNull(actualizado.ultimoError)
        assertEquals(1, dao.obtenerLogsPorCola(id).size)
    }

    private fun crearPendiente(tipo: String, entidadId: Long, referencia: String): ColaSincronizacionEntity {
        val ahora = Date()
        val payloadValido = when (tipo) {
            ColaSincronizacionEntity.TIPO_DESPACHO ->
                com.agrovalle.cosecha.data.remote.ContratoSincronizacionErp.construirPayloadDespacho(
                    despachoId = entidadId,
                    placaFurgon = "FURGON-01",
                    operador = "Capataz Virú",
                    estado = "EMITIDO",
                    conteoParihuelas = 2
                )
            ColaSincronizacionEntity.TIPO_MEDICION_TERMICA ->
                com.agrovalle.cosecha.data.remote.ContratoSincronizacionErp.construirPayloadMedicionTermica(
                    medicionId = entidadId,
                    placaFurgon = referencia,
                    codigoParihuela = "PAR-001",
                    operador = "Capataz Virú",
                    tempPunto1 = 11.5,
                    tempPunto2 = 12.0,
                    tempPunto3 = 12.5,
                    tempPromedio = 12.0
                )
            ColaSincronizacionEntity.TIPO_CONFORMIDAD ->
                com.agrovalle.cosecha.data.remote.ContratoSincronizacionErp.construirPayloadConformidad(
                    conformidadId = entidadId,
                    placaFurgon = referencia,
                    operador = "Capataz Virú",
                    conteoParihuelas = 2,
                    tipoConformidad = "CONFORME_NORMAL",
                    motivoExcepcion = null,
                    firmaResponsable = "Ing. Paredes",
                    tieneFirmaManuscrita = true
                )
            ColaSincronizacionEntity.TIPO_CIERRE_DIARIO ->
                com.agrovalle.cosecha.data.remote.ContratoSincronizacionErp.construirPayloadCierreDiario(
                    cierreId = entidadId,
                    fechaCierre = "2026-12-10",
                    fundo = "Fundo Principal Virú",
                    jornada = "Mañana",
                    totalJabas = 120,
                    totalKilosNetos = 360.0,
                    totalParihuelas = 2,
                    totalMontoDestajo = 540.0
                )
            else ->
                com.agrovalle.cosecha.data.remote.ContratoSincronizacionErp.construirPayloadGuiaDespacho(
                    guiaId = entidadId,
                    numeroGuia = referencia,
                    numeroPrecinto = "PREC-$entidadId",
                    placaFurgon = "FURGON-01",
                    operador = "Capataz Virú",
                    conteoParihuelas = 2,
                    tempPromedio = 12.0,
                    tipoConformidad = "CONFORME_NORMAL",
                    tieneFirmaManuscrita = true
                )
        }
        return ColaSincronizacionEntity(
            tipoEntidad = tipo,
            entidadId = entidadId,
            referenciaLegible = referencia,
            payloadJson = payloadValido,
            estado = ColaSincronizacionEntity.ESTADO_PENDIENTE,
            intentos = 0,
            ultimoError = null,
            fechaCreacion = ahora,
            fechaActualizacion = ahora
        )
    }

    private class AlmacenTokenMemoriaPrueba : com.agrovalle.cosecha.data.local.AlmacenTokenJwt {
        private var token: String? = null
        private var usuario: String? = null
        private var expMs: Long = 0L

        override fun guardarToken(tokenJwt: String, usuario: String, expiraEnMs: Long?) {
            this.token = tokenJwt.trim()
            this.usuario = usuario.trim().ifBlank { com.agrovalle.cosecha.util.JwtUtil.extraerUsuario(tokenJwt) }
            this.expMs = expiraEnMs ?: com.agrovalle.cosecha.util.JwtUtil.extraerExpiracionMs(tokenJwt) ?: 0L
        }

        override fun obtenerToken(): String? = token

        override fun obtenerUsuario(): String? = usuario

        override fun estaExpirado(ahoraMs: Long): Boolean {
            val actual = token ?: return true
            if (expMs > 0L) return ahoraMs >= expMs
            return com.agrovalle.cosecha.util.JwtUtil.estaExpirado(actual, ahoraMs)
        }

        override fun tieneSesionActiva(ahoraMs: Long): Boolean {
            val actual = token ?: return false
            return com.agrovalle.cosecha.util.JwtUtil.esFormatoJwtValido(actual) && !estaExpirado(ahoraMs)
        }

        override fun limpiarToken() {
            token = null
            expMs = 0L
        }
    }
}
