package com.agrovalle.cosecha.data.repository

import java.util.Date

/**
 * Medición de temperatura de pulpa en 3 puntos por parihuela/despacho (AGV-011).
 * No es una entidad Room; se mantiene detrás de [ControlTermicoRepositorio]
 * hasta integrar la migración de base de datos.
 */
data class MedicionTermica(
    val placaFurgon: String,
    val codigoParihuela: String,
    val operador: String,
    val temperaturaPunto1: Double,
    val temperaturaPunto2: Double,
    val temperaturaPunto3: Double,
    val temperaturaPromedio: Double,
    val fechaHoraRegistro: Date = Date()
)

/**
 * Interfaz de persistencia para el control térmico de pulpa (AGV-011).
 */
interface ControlTermicoRepositorio {
    suspend fun guardarMedicionTermica(medicion: MedicionTermica)
    suspend fun obtenerUltimaMedicion(placaFurgon: String, codigoParihuela: String): MedicionTermica?
    suspend fun obtenerMedicionesPorFurgon(placaFurgon: String): List<MedicionTermica>
}

/**
 * Implementación temporal en memoria de [ControlTermicoRepositorio].
 */
class ControlTermicoRepositorioMemoria : ControlTermicoRepositorio {

    override suspend fun guardarMedicionTermica(medicion: MedicionTermica) {
        synchronized(medicionesEnMemoria) {
            medicionesEnMemoria.add(medicion)
        }
    }

    override suspend fun obtenerUltimaMedicion(
        placaFurgon: String,
        codigoParihuela: String
    ): MedicionTermica? {
        val placaLimpia = placaFurgon.trim()
        val codigoLimpio = codigoParihuela.trim()
        return synchronized(medicionesEnMemoria) {
            medicionesEnMemoria.lastOrNull {
                it.placaFurgon.equals(placaLimpia, ignoreCase = true) &&
                    it.codigoParihuela.equals(codigoLimpio, ignoreCase = true)
            }
        }
    }

    override suspend fun obtenerMedicionesPorFurgon(placaFurgon: String): List<MedicionTermica> {
        val placaLimpia = placaFurgon.trim()
        return synchronized(medicionesEnMemoria) {
            medicionesEnMemoria.filter { it.placaFurgon.equals(placaLimpia, ignoreCase = true) }
        }
    }

    companion object {
        private val medicionesEnMemoria = mutableListOf<MedicionTermica>()
    }
}
