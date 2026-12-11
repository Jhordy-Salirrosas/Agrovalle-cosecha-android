package com.agrovalle.cosecha.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.remote.ClienteSincronizacion
import com.agrovalle.cosecha.data.remote.ClienteSincronizacionHttp
import com.agrovalle.cosecha.data.remote.ConfiguracionSincronizacion
import com.agrovalle.cosecha.data.repository.ProcesadorColaSincronizacion
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * Worker de WorkManager que procesa `cola_sincronizacion` cuando existe red conectada (AGV-013).
 *
 * - Envía cada registro `PENDIENTE` al endpoint configurable (sin credenciales en el código).
 * - Marca `SUBIDO` o `FALLIDO` y registra cada intento en `log_sincronizacion`.
 * - Aplica reintentos con `BackoffPolicy.EXPONENTIAL` ante fallos recuperables hasta [MAX_REINTENTOS].
 */
class SincronizacionCierreWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val baseDatos = proveedorBaseDatos?.invoke(applicationContext)
            ?: AgroValleDatabase.getInstance(applicationContext)
        val cliente = proveedorCliente?.invoke() ?: ClienteSincronizacionHttp()
        val almacenToken = proveedorAlmacenToken?.invoke(applicationContext)
            ?: com.agrovalle.cosecha.data.local.AlmacenTokenJwtSeguro(applicationContext)

        val endpointUrl = inputData.getString(CLAVE_ENDPOINT_URL)
            ?.trim()
            .orEmpty()
            .ifBlank { ConfiguracionSincronizacion.obtenerEndpoint(applicationContext) }
        val tokenJwt = almacenToken.obtenerToken()
        val reintentarFallidos = inputData.getBoolean(CLAVE_REINTENTAR_FALLIDOS, false)

        val sincronizacionDao = baseDatos.sincronizacionDao()
        val ahora = Date()

        // Si existe un token guardado pero ya expiró según su claim `exp`, limpia el token
        // y notifica sesión expirada (401) conservando intacta toda la cola en Room.
        if (tokenJwt != null && almacenToken.estaExpirado(ahora.time)) {
            almacenToken.limpiarToken()
            return Result.failure(
                workDataOf(
                    CLAVE_SALIDA_PROCESADOS to 0,
                    CLAVE_SALIDA_SUBIDOS to 0,
                    CLAVE_SALIDA_FALLIDOS to 0,
                    CLAVE_SALIDA_SESION_EXPIRADA to true
                )
            )
        }

        // En reintento manual o reintento automático de backoff, reactiva registros FALLIDO
        if (reintentarFallidos || runAttemptCount > 0) {
            sincronizacionDao.marcarFallidosParaReintento(ahora)
        }

        val procesador = ProcesadorColaSincronizacion(sincronizacionDao, cliente)
        val resultado = procesador.procesarPendientes(
            endpointUrl = endpointUrl,
            tokenJwt = tokenJwt,
            ahora = ahora
        )

        if (resultado.sesionExpirada) {
            // Al recibir HTTP 401 se invalida el token local, pero la cola NO se borra.
            almacenToken.limpiarToken()
        }

        val datosSalida = workDataOf(
            CLAVE_SALIDA_PROCESADOS to resultado.procesados,
            CLAVE_SALIDA_SUBIDOS to resultado.subidos,
            CLAVE_SALIDA_FALLIDOS to resultado.fallidos,
            CLAVE_SALIDA_SESION_EXPIRADA to resultado.sesionExpirada
        )

        return when {
            resultado.sesionExpirada -> Result.failure(datosSalida)
            resultado.fallidos == 0 -> Result.success(datosSalida)
            resultado.requiereReintento && runAttemptCount < MAX_REINTENTOS -> Result.retry()
            else -> Result.failure(datosSalida)
        }
    }

    companion object {
        const val NOMBRE_TRABAJO_UNICO = "sincronizacion_cierre_agrovalle"
        const val NOMBRE_TRABAJO_PERIODICO = "sincronizacion_periodica_agrovalle"
        const val CLAVE_ENDPOINT_URL = "endpoint_url"
        const val CLAVE_REINTENTAR_FALLIDOS = "reintentar_fallidos"
        const val CLAVE_SALIDA_PROCESADOS = "salida_procesados"
        const val CLAVE_SALIDA_SUBIDOS = "salida_subidos"
        const val CLAVE_SALIDA_FALLIDOS = "salida_fallidos"
        const val CLAVE_SALIDA_SESION_EXPIRADA = "salida_sesion_expirada"

        const val MAX_REINTENTOS = 3
        const val BACKOFF_INICIAL_SEGUNDOS = 30L

        @Volatile
        var proveedorBaseDatos: ((Context) -> AgroValleDatabase)? = null

        @Volatile
        var proveedorCliente: (() -> ClienteSincronizacion)? = null

        @Volatile
        var proveedorAlmacenToken: ((Context) -> com.agrovalle.cosecha.data.local.AlmacenTokenJwt)? = null

        fun crearRestriccionesRed(): Constraints {
            return Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
        }

        /**
         * Encola una sincronización única condicionada a conectividad de red con backoff exponencial.
         */
        fun programarSincronizacionConRed(
            context: Context,
            reintentarFallidos: Boolean = false,
            endpointUrl: String? = null
        ) {
            val endpoint = endpointUrl?.trim().orEmpty()
                .ifBlank { ConfiguracionSincronizacion.obtenerEndpoint(context) }

            val solicitud = OneTimeWorkRequestBuilder<SincronizacionCierreWorker>()
                .setConstraints(crearRestriccionesRed())
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    BACKOFF_INICIAL_SEGUNDOS,
                    TimeUnit.SECONDS
                )
                .setInputData(
                    workDataOf(
                        CLAVE_ENDPOINT_URL to endpoint,
                        CLAVE_REINTENTAR_FALLIDOS to reintentarFallidos
                    )
                )
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                NOMBRE_TRABAJO_UNICO,
                ExistingWorkPolicy.REPLACE,
                solicitud
            )
        }

        /**
         * Programa sincronización periódica cada 15 minutos solo cuando haya red disponible.
         */
        fun programarSincronizacionPeriodica(context: Context) {
            val solicitud = PeriodicWorkRequestBuilder<SincronizacionCierreWorker>(
                15,
                TimeUnit.MINUTES
            )
                .setConstraints(crearRestriccionesRed())
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    BACKOFF_INICIAL_SEGUNDOS,
                    TimeUnit.SECONDS
                )
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                NOMBRE_TRABAJO_PERIODICO,
                ExistingPeriodicWorkPolicy.KEEP,
                solicitud
            )
        }
    }
}
