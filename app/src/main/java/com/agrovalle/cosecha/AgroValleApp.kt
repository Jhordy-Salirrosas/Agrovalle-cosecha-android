package com.agrovalle.cosecha

import android.app.Application
import com.agrovalle.cosecha.data.DatosMemoria
import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.worker.SincronizacionCierreWorker

/**
 * Application de AgroValle Cosecha.
 *
 * Inicializa el padrón en memoria, la instancia singleton de [AgroValleDatabase]
 * y programa la sincronización periódica con red (AGV-013 criterio Sprint 3).
 * Sigue el patrón del curso (S09 - RegistroCriminalApplication).
 */
class AgroValleApp : Application() {

    override fun onCreate() {
        super.onCreate()
        DatosMemoria
        AgroValleDatabase.inicializar(this)
        // AGV-013: programa worker periódico de sincronización cada 15 min cuando haya red.
        // Usa ExistingPeriodicWorkPolicy.KEEP para no duplicar el trabajo si la app se reinicia.
        // En entornos de prueba (Robolectric) WorkManager puede no estar inicializado todavía;
        // se tolera el fallo para no romper el arranque de los tests unitarios.
        runCatching {
            SincronizacionCierreWorker.programarSincronizacionPeriodica(this)
        }
    }
}
