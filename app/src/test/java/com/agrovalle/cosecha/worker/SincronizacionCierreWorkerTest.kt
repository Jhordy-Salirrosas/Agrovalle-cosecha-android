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

    @Before
    fun setUp() {
        contexto = ApplicationProvider.getApplicationContext()
        baseDatos = Room.inMemoryDatabaseBuilder(contexto, AgroValleDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        SincronizacionCierreWorker.proveedorBaseDatos = { baseDatos }
    }

    @After
    fun tearDown() {
        SincronizacionCierreWorker.proveedorBaseDatos = null
        SincronizacionCierreWorker.proveedorCliente = null
        baseDatos.close()
    }

    @Test
    fun doWork_subePendientesYRegistraLogExito() = runBlocking {
        val dao = baseDatos.sincronizacionDao()
        val id1 = dao.encolarRegistro(crearPendiente("GUIA_DESPACHO", 1L, "GR-AV-0001"))
        val id2 = dao.encolarRegistro(crearPendiente("CONFORMIDAD", 2L, "FURGON-01"))

        val endpointsRecibidos = mutableListOf<String>()
        SincronizacionCierreWorker.proveedorCliente = {
            object : ClienteSincronizacion {
                override suspend fun enviarRegistro(
                    endpointUrl: String,
                    tokenJwt: String?,
                    tipoEntidad: String,
                    payloadJson: String
                ): RespuestaEnvioSincronizacion {
                    endpointsRecibidos.add(endpointUrl)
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
    fun doWork_errorAuth401RetornaFailureSinRetry() = runBlocking {
        val dao = baseDatos.sincronizacionDao()
        val id = dao.encolarRegistro(crearPendiente("CIERRE_DIARIO", 30L, "Cierre 2026-12-10"))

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
        val logs = dao.obtenerLogsPorCola(id)
        assertEquals(1, logs.size)
        assertEquals(401, logs[0].codigoHttp)
        assertEquals(LogSincronizacionEntity.RESULTADO_ERROR_AUTH, logs[0].resultado)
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
        return ColaSincronizacionEntity(
            tipoEntidad = tipo,
            entidadId = entidadId,
            referenciaLegible = referencia,
            payloadJson = "{\"id\":$entidadId}",
            estado = ColaSincronizacionEntity.ESTADO_PENDIENTE,
            intentos = 0,
            ultimoError = null,
            fechaCreacion = ahora,
            fechaActualizacion = ahora
        )
    }
}
