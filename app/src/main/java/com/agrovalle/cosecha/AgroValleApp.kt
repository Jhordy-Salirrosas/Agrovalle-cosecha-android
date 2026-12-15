package com.agrovalle.cosecha

import android.app.Application
import com.agrovalle.cosecha.data.DatosMemoria
import com.agrovalle.cosecha.data.local.AgroValleDatabase

/**
 * Application de AgroValle Cosecha.
 *
 * Inicializa el padrón en memoria y la instancia singleton de [AgroValleDatabase]
 * al arranque de la app, siguiendo el patrón del curso (S09 - RegistroCriminalApplication).
 */
class AgroValleApp : Application() {

    override fun onCreate() {
        super.onCreate()
        DatosMemoria
        AgroValleDatabase.inicializar(this)
    }
}
