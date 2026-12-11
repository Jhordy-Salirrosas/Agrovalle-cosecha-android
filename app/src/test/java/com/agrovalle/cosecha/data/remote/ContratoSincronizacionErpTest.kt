package com.agrovalle.cosecha.data.remote

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.LogSincronizacionEntity
import com.agrovalle.cosecha.data.repository.ProcesadorColaSincronizacion
import com.agrovalle.cosecha.data.repository.TipoConformidad
import com.agrovalle.cosecha.util.JwtUtil
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pruebas de contrato ERP (AGV-013):
 * - Validación local por tipo de entidad antes de abrir HTTP.
 * - Integración HTTP real contra un servidor simulado local ([ServerSocket]) verificando cabeceras Bearer,
 *   sobre JSON y manejo de respuestas 200, 401, 429 (Retry-After) y 5xx (500/503).
 * - Consistencia del entorno Mockoon exportado en `docs/agrovalle_erp_mockoon.json`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ContratoSincronizacionErpTest {

    private lateinit var contexto: Context
    private lateinit var baseDatos: AgroValleDatabase
    private lateinit var servidorSocket: ServerSocket
    private lateinit var hiloServidor: Thread
    private lateinit var endpointSimulado: String

    @Volatile
    private var servidorActivo: Boolean = false

    @Volatile
    private var codigoRespuestaSimulada: Int = 200

    @Volatile
    private var cuerpoRespuestaSimulada: String = """{"estado":"OK"}"""

    @Volatile
    private var cabeceraRetryAfterSimulada: String? = null

    @Volatile
    private var ultimaAutorizacionRecibida: String? = null

    @Volatile
    private var ultimoTipoEntidadRecibido: String? = null

    @Volatile
    private var ultimaVersionContratoRecibida: String? = null

    @Volatile
    private var ultimoCuerpoRecibido: String? = null

    private val conteoPeticionesHttp = AtomicInteger(0)

    @Before
    fun setUp() {
        contexto = ApplicationProvider.getApplicationContext()
        baseDatos = Room.inMemoryDatabaseBuilder(contexto, AgroValleDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        conteoPeticionesHttp.set(0)
        codigoRespuestaSimulada = 200
        cuerpoRespuestaSimulada = """{"estado":"OK","idTransaccionErp":"ERP-TEST-001"}"""
        cabeceraRetryAfterSimulada = null
        ultimaAutorizacionRecibida = null
        ultimoTipoEntidadRecibido = null
        ultimaVersionContratoRecibida = null
        ultimoCuerpoRecibido = null

        servidorSocket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        servidorActivo = true
        hiloServidor = Thread {
            while (servidorActivo && !servidorSocket.isClosed) {
                val cliente = try {
                    servidorSocket.accept()
                } catch (_: Exception) {
                    break
                }
                cliente.use { socket ->
                    val entrada = socket.getInputStream().buffered()
                    val lineaSolicitud = leerLineaAscii(entrada) ?: return@use
                    if (lineaSolicitud.isBlank()) return@use

                    val cabeceras = mutableMapOf<String, String>()
                    while (true) {
                        val linea = leerLineaAscii(entrada) ?: break
                        if (linea.isEmpty()) break
                        val idx = linea.indexOf(':')
                        if (idx > 0) {
                            cabeceras[linea.substring(0, idx).trim().lowercase()] =
                                linea.substring(idx + 1).trim()
                        }
                    }
                    val longitudCuerpo = cabeceras["content-length"]?.toIntOrNull() ?: 0
                    val cuerpoBytesLeidos = ByteArray(longitudCuerpo)
                    var leidos = 0
                    while (leidos < longitudCuerpo) {
                        val n = entrada.read(cuerpoBytesLeidos, leidos, longitudCuerpo - leidos)
                        if (n <= 0) break
                        leidos += n
                    }

                    conteoPeticionesHttp.incrementAndGet()
                    ultimaAutorizacionRecibida = cabeceras["authorization"]
                    ultimoTipoEntidadRecibido = cabeceras[ContratoSincronizacionErp.CABECERA_TIPO_ENTIDAD.lowercase()]
                    ultimaVersionContratoRecibida = cabeceras[ContratoSincronizacionErp.CABECERA_VERSION_CONTRATO.lowercase()]
                    ultimoCuerpoRecibido = String(cuerpoBytesLeidos, 0, leidos, Charsets.UTF_8)

                    val cuerpoBytes = cuerpoRespuestaSimulada.toByteArray(Charsets.UTF_8)
                    val razonHttp = when (codigoRespuestaSimulada) {
                        200 -> "OK"
                        401 -> "Unauthorized"
                        429 -> "Too Many Requests"
                        500 -> "Internal Server Error"
                        503 -> "Service Unavailable"
                        else -> "Status"
                    }
                    val respuesta = buildString {
                        append("HTTP/1.1 $codigoRespuestaSimulada $razonHttp\r\n")
                        append("Content-Type: application/json; charset=UTF-8\r\n")
                        cabeceraRetryAfterSimulada?.let { retry ->
                            append("Retry-After: $retry\r\n")
                        }
                        append("Content-Length: ${cuerpoBytes.size}\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    socket.getOutputStream().apply {
                        write(respuesta.toByteArray(Charsets.UTF_8))
                        write(cuerpoBytes)
                        flush()
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        endpointSimulado = "http://127.0.0.1:${servidorSocket.localPort}/v1/cosecha/sincronizacion"
    }

    @After
    fun tearDown() {
        servidorActivo = false
        try {
            servidorSocket.close()
        } catch (_: Exception) {
        }
        hiloServidor.join(1000)
        baseDatos.close()
    }

    @Test
    fun validarPayload_aceptaLosCincoTiposDeEntidadDelContrato() {
        val despacho = ContratoSincronizacionErp.construirPayloadDespacho(
            despachoId = 1L,
            placaFurgon = "FURGON-01",
            operador = "Capataz Virú",
            estado = "EMITIDO",
            conteoParihuelas = 4
        )
        val termica = ContratoSincronizacionErp.construirPayloadMedicionTermica(
            medicionId = 2L,
            placaFurgon = "FURGON-01",
            codigoParihuela = "PAR-001",
            operador = "Capataz Virú",
            tempPunto1 = 11.4,
            tempPunto2 = 12.0,
            tempPunto3 = 12.6,
            tempPromedio = 12.0
        )
        val conformidad = ContratoSincronizacionErp.construirPayloadConformidad(
            conformidadId = 3L,
            placaFurgon = "FURGON-01",
            operador = "Capataz Virú",
            conteoParihuelas = 4,
            tipoConformidad = TipoConformidad.CONFORME_EXCEPCION.name,
            motivoExcepcion = "Cierre anticipado autorizado",
            firmaResponsable = "Ing. Paredes",
            tieneFirmaManuscrita = true
        )
        val guia = ContratoSincronizacionErp.construirPayloadGuiaDespacho(
            guiaId = 4L,
            numeroGuia = "GR-AV-20261210-0001",
            numeroPrecinto = "PREC-9981",
            placaFurgon = "FURGON-01",
            operador = "Capataz Virú",
            conteoParihuelas = 4,
            tempPromedio = 12.0,
            tipoConformidad = TipoConformidad.CONFORME_NORMAL.name,
            tieneFirmaManuscrita = true
        )
        val cierre = ContratoSincronizacionErp.construirPayloadCierreDiario(
            cierreId = 5L,
            fechaCierre = "2026-12-10",
            fundo = "Fundo Principal Virú",
            jornada = "Mañana",
            totalJabas = 240,
            totalKilosNetos = 720.5,
            totalParihuelas = 4,
            totalMontoDestajo = 1080.75
        )

        assertEquals(
            ResultadoValidacionContrato.Valido,
            ContratoSincronizacionErp.validarPayload(ColaSincronizacionEntity.TIPO_DESPACHO, despacho)
        )
        assertEquals(
            ResultadoValidacionContrato.Valido,
            ContratoSincronizacionErp.validarPayload(ColaSincronizacionEntity.TIPO_MEDICION_TERMICA, termica)
        )
        assertEquals(
            ResultadoValidacionContrato.Valido,
            ContratoSincronizacionErp.validarPayload(ColaSincronizacionEntity.TIPO_CONFORMIDAD, conformidad)
        )
        assertEquals(
            ResultadoValidacionContrato.Valido,
            ContratoSincronizacionErp.validarPayload(ColaSincronizacionEntity.TIPO_GUIA_DESPACHO, guia)
        )
        assertEquals(
            ResultadoValidacionContrato.Valido,
            ContratoSincronizacionErp.validarPayload(ColaSincronizacionEntity.TIPO_CIERRE_DIARIO, cierre)
        )
    }

    @Test
    fun validarPayload_rechazaTipoDesconocidoJsonRotoYCamposInvalidos() {
        assertTrue(
            ContratoSincronizacionErp.validarPayload("ENTIDAD_INEXISTENTE", "{}")
                is ResultadoValidacionContrato.Invalido
        )
        assertTrue(
            ContratoSincronizacionErp.validarPayload(ColaSincronizacionEntity.TIPO_DESPACHO, "{no-json")
                is ResultadoValidacionContrato.Invalido
        )
        // Excepción sin motivo obligatorio
        val confSinMotivo = ContratoSincronizacionErp.construirPayloadConformidad(
            conformidadId = 10L,
            placaFurgon = "FURGON-01",
            operador = "Capataz",
            conteoParihuelas = 2,
            tipoConformidad = TipoConformidad.CONFORME_EXCEPCION.name,
            motivoExcepcion = "",
            firmaResponsable = "Ing. Paredes",
            tieneFirmaManuscrita = false
        )
        val resConf = ContratoSincronizacionErp.validarPayload(ColaSincronizacionEntity.TIPO_CONFORMIDAD, confSinMotivo)
        assertTrue(resConf is ResultadoValidacionContrato.Invalido)
        assertTrue((resConf as ResultadoValidacionContrato.Invalido).mensajeResumen.contains("motivoExcepcion"))

        // Temperatura fuera de rango
        val tempFueraRango = ContratoSincronizacionErp.construirPayloadMedicionTermica(
            medicionId = 11L,
            placaFurgon = "FURGON-01",
            codigoParihuela = "PAR-01",
            operador = "Capataz",
            tempPunto1 = 80.0,
            tempPunto2 = 12.0,
            tempPunto3 = 12.0,
            tempPromedio = 34.6
        )
        assertTrue(
            ContratoSincronizacionErp.validarPayload(ColaSincronizacionEntity.TIPO_MEDICION_TERMICA, tempFueraRango)
                is ResultadoValidacionContrato.Invalido
        )

        // Fecha de cierre sin formato YYYY-MM-DD
        val cierreMalaFecha = ContratoSincronizacionErp.construirPayloadCierreDiario(
            cierreId = 12L,
            fechaCierre = "10/12/2026",
            fundo = "Virú",
            jornada = "Mañana",
            totalJabas = 10,
            totalKilosNetos = 30.0,
            totalParihuelas = 1,
            totalMontoDestajo = 45.0
        )
        assertTrue(
            ContratoSincronizacionErp.validarPayload(ColaSincronizacionEntity.TIPO_CIERRE_DIARIO, cierreMalaFecha)
                is ResultadoValidacionContrato.Invalido
        )
    }

    @Test
    fun envioHttp200_enviaSobreJsonYCabecerasBearerYMarcaSubido() = runBlocking {
        val tokenJwt = JwtUtil.construirJwtDePrueba(
            usuario = "capataz.viru",
            rol = "Capataz",
            expiraEnEpochSegundos = (System.currentTimeMillis() / 1000L) + 3600L
        )
        val payloadGuia = ContratoSincronizacionErp.construirPayloadGuiaDespacho(
            guiaId = 77L,
            numeroGuia = "GR-AV-20261210-0077",
            numeroPrecinto = "PREC-7700",
            placaFurgon = "FURGON-07",
            operador = "Capataz Virú",
            conteoParihuelas = 3,
            tempPromedio = 12.1,
            tipoConformidad = TipoConformidad.CONFORME_NORMAL.name,
            tieneFirmaManuscrita = true
        )
        val dao = baseDatos.sincronizacionDao()
        val colaId = dao.encolarRegistro(crearItemCola(ColaSincronizacionEntity.TIPO_GUIA_DESPACHO, 77L, payloadGuia))

        val procesador = ProcesadorColaSincronizacion(dao, ClienteSincronizacionHttp())
        val resultado = procesador.procesarPendientes(endpointSimulado, tokenJwt)

        assertEquals(1, resultado.procesados)
        assertEquals(1, resultado.subidos)
        assertEquals(0, resultado.fallidos)
        assertFalse(resultado.requiereReintento)
        assertFalse(resultado.sesionExpirada)

        assertEquals(1, conteoPeticionesHttp.get())
        assertEquals("Bearer $tokenJwt", ultimaAutorizacionRecibida)
        assertEquals(ColaSincronizacionEntity.TIPO_GUIA_DESPACHO, ultimoTipoEntidadRecibido)
        assertEquals(ContratoSincronizacionErp.VERSION_CONTRATO, ultimaVersionContratoRecibida)

        val sobreJson = JSONObject(ultimoCuerpoRecibido!!)
        assertEquals("1.0", sobreJson.getString("versionContrato"))
        assertEquals(ColaSincronizacionEntity.TIPO_GUIA_DESPACHO, sobreJson.getString("tipoEntidad"))
        val payloadEnviado = sobreJson.getJSONObject("payload")
        assertEquals("GR-AV-20261210-0077", payloadEnviado.getString("numeroGuia"))
        assertEquals("PREC-7700", payloadEnviado.getString("precinto"))
        assertTrue(payloadEnviado.getBoolean("tieneFirma"))

        val logs = dao.obtenerLogsPorCola(colaId)
        assertEquals(1, logs.size)
        assertEquals(200, logs[0].codigoHttp)
        assertEquals(LogSincronizacionEntity.RESULTADO_EXITO, logs[0].resultado)
    }

    @Test
    fun envioHttp401_marcaSesionExpiradaSinReintentoYConservaCola() = runBlocking {
        codigoRespuestaSimulada = 401
        cuerpoRespuestaSimulada = """{"estado":"ERROR","codigo":"TOKEN_EXPIRADO"}"""

        val payload = ContratoSincronizacionErp.construirPayloadCierreDiario(
            cierreId = 20L,
            fechaCierre = "2026-12-10",
            fundo = "Fundo Principal Virú",
            jornada = "Mañana",
            totalJabas = 100,
            totalKilosNetos = 300.0,
            totalParihuelas = 2,
            totalMontoDestajo = 450.0
        )
        val dao = baseDatos.sincronizacionDao()
        val colaId = dao.encolarRegistro(crearItemCola(ColaSincronizacionEntity.TIPO_CIERRE_DIARIO, 20L, payload))

        val procesador = ProcesadorColaSincronizacion(dao, ClienteSincronizacionHttp())
        val resultado = procesador.procesarPendientes(endpointSimulado, "hdr.pay.sig")

        assertTrue(resultado.sesionExpirada)
        assertFalse(resultado.requiereReintento)
        assertEquals(1, resultado.fallidos)
        assertEquals(1, dao.obtenerTodos().size)

        val logs = dao.obtenerLogsPorCola(colaId)
        assertEquals(401, logs[0].codigoHttp)
        assertEquals(LogSincronizacionEntity.RESULTADO_ERROR_AUTH, logs[0].resultado)
    }

    @Test
    fun envioHttp429_registraErrorLimiteConRetryAfterYMarcaRecuperable() = runBlocking {
        codigoRespuestaSimulada = 429
        cabeceraRetryAfterSimulada = "30"
        cuerpoRespuestaSimulada = """{"estado":"ERROR","codigo":"RATE_LIMIT_EXCEDIDO"}"""

        val payload = ContratoSincronizacionErp.construirPayloadMedicionTermica(
            medicionId = 31L,
            placaFurgon = "FURGON-02",
            codigoParihuela = "PAR-31",
            operador = "Capataz",
            tempPunto1 = 10.0,
            tempPunto2 = 11.0,
            tempPunto3 = 12.0,
            tempPromedio = 11.0
        )
        val dao = baseDatos.sincronizacionDao()
        val colaId = dao.encolarRegistro(crearItemCola(ColaSincronizacionEntity.TIPO_MEDICION_TERMICA, 31L, payload))

        val procesador = ProcesadorColaSincronizacion(dao, ClienteSincronizacionHttp())
        val resultado = procesador.procesarPendientes(endpointSimulado, "hdr.pay.sig")

        assertFalse(resultado.sesionExpirada)
        assertTrue(resultado.requiereReintento)
        assertEquals(1, resultado.fallidos)

        val logs = dao.obtenerLogsPorCola(colaId)
        assertEquals(429, logs[0].codigoHttp)
        assertEquals(LogSincronizacionEntity.RESULTADO_ERROR_LIMITE, logs[0].resultado)
        assertTrue(logs[0].detalle.contains("Retry-After: 30s"))
    }

    @Test
    fun envioHttp503_registraErrorServidorYMarcaRecuperableParaBackoff() = runBlocking {
        codigoRespuestaSimulada = 503
        cuerpoRespuestaSimulada = """{"estado":"ERROR","codigo":"ERP_NO_DISPONIBLE"}"""

        val payload = ContratoSincronizacionErp.construirPayloadDespacho(
            despachoId = 41L,
            placaFurgon = "FURGON-03",
            operador = "Capataz",
            estado = "EMITIDO",
            conteoParihuelas = 5
        )
        val dao = baseDatos.sincronizacionDao()
        val colaId = dao.encolarRegistro(crearItemCola(ColaSincronizacionEntity.TIPO_DESPACHO, 41L, payload))

        val procesador = ProcesadorColaSincronizacion(dao, ClienteSincronizacionHttp())
        val resultado = procesador.procesarPendientes(endpointSimulado, "hdr.pay.sig")

        assertFalse(resultado.sesionExpirada)
        assertTrue(resultado.requiereReintento)
        assertEquals(1, resultado.fallidos)

        val logs = dao.obtenerLogsPorCola(colaId)
        assertEquals(503, logs[0].codigoHttp)
        assertEquals(LogSincronizacionEntity.RESULTADO_ERROR_SERVIDOR, logs[0].resultado)
    }

    @Test
    fun payloadInvalidoContraContrato_bloqueaAntesDeAbrirHttpYNoReintenta() = runBlocking {
        val dao = baseDatos.sincronizacionDao()
        val payloadInvalido = """{"guiaId":99,"numeroGuia":"GR-AV-0099","precinto":""}"""
        val colaId = dao.encolarRegistro(
            crearItemCola(ColaSincronizacionEntity.TIPO_GUIA_DESPACHO, 99L, payloadInvalido)
        )

        val procesador = ProcesadorColaSincronizacion(dao, ClienteSincronizacionHttp())
        val resultado = procesador.procesarPendientes(endpointSimulado, "hdr.pay.sig")

        assertEquals(0, conteoPeticionesHttp.get())
        assertEquals(1, resultado.fallidos)
        assertFalse(resultado.requiereReintento)
        assertFalse(resultado.sesionExpirada)

        val logs = dao.obtenerLogsPorCola(colaId)
        assertEquals(1, logs.size)
        assertEquals(0, logs[0].codigoHttp)
        assertEquals(LogSincronizacionEntity.RESULTADO_ERROR_CONTRATO, logs[0].resultado)
        assertTrue(logs[0].detalle.contains("precinto"))
    }

    @Test
    fun archivoMockoon_existeYDeclaraRutaYRespuestasDelContrato() {
        val archivoMockoon = listOf(
            File("../docs/agrovalle_erp_mockoon.json"),
            File("docs/agrovalle_erp_mockoon.json")
        ).firstOrNull { it.exists() }
        assertTrue("Debe existir docs/agrovalle_erp_mockoon.json", archivoMockoon != null)

        val entorno = JSONObject(archivoMockoon!!.readText(Charsets.UTF_8))
        assertEquals("v1", entorno.getString("endpointPrefix"))
        val rutas = entorno.getJSONArray("routes")
        var encontroSync = false
        val codigos = mutableSetOf<Int>()
        for (i in 0 until rutas.length()) {
            val ruta = rutas.getJSONObject(i)
            if (ruta.getString("method") == "post" && ruta.getString("endpoint") == "cosecha/sincronizacion") {
                encontroSync = true
                val respuestas = ruta.getJSONArray("responses")
                for (j in 0 until respuestas.length()) {
                    codigos.add(respuestas.getJSONObject(j).getInt("statusCode"))
                }
            }
        }
        assertTrue(encontroSync)
        assertTrue(codigos.containsAll(setOf(200, 400, 401, 429, 500, 503)))
    }

    private fun leerLineaAscii(entrada: java.io.InputStream): String? {
        val sb = StringBuilder()
        var leyoAlgo = false
        while (true) {
            val b = entrada.read()
            if (b == -1) return if (leyoAlgo) sb.toString() else null
            leyoAlgo = true
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun crearItemCola(tipo: String, entidadId: Long, payloadJson: String): ColaSincronizacionEntity {
        val ahora = Date()
        return ColaSincronizacionEntity(
            tipoEntidad = tipo,
            entidadId = entidadId,
            referenciaLegible = "$tipo #$entidadId",
            payloadJson = payloadJson,
            estado = ColaSincronizacionEntity.ESTADO_PENDIENTE,
            intentos = 0,
            ultimoError = null,
            fechaCreacion = ahora,
            fechaActualizacion = ahora
        )
    }
}
