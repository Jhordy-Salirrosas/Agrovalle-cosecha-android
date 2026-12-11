package com.agrovalle.cosecha.data.repository

import com.agrovalle.cosecha.data.local.dao.ParihuelaDao
import com.agrovalle.cosecha.data.local.entity.EstadoParihuela
import java.util.Date

/**
 * Datos de una parihuela relevantes para la validación de carga al furgón (AGV-010).
 * No es una entidad Room; se proyecta desde la tabla existente de parihuelas.
 */
data class ParihuelaDespacho(
    val id: Long,
    val codigo: String,
    val estado: EstadoParihuela,
    val variedad: String,
    val cuartel: String,
    val clp: String,
    val cuadrilla: String,
    val conteoJabas: Int,
    val horaSellado: Date?
)

/**
 * Registro de una parihuela validada y cargada en un furgón.
 */
data class RegistroCargaParihuela(
    val codigoParihuela: String,
    val placaFurgon: String,
    val operador: String,
    val variedad: String,
    val cuartel: String,
    val conteoJabas: Int,
    val estadoOriginal: EstadoParihuela = EstadoParihuela.SELLADA,
    val fechaHoraCarga: Date = Date()
)

/**
 * Interfaz de persistencia para el módulo de despacho al furgón (AGV-010 y AGV-018).
 *
 * Se mantiene desacoplada de Room para que, cuando se integre la migración v2
 * de base de datos, pueda reemplazarse por una implementación respaldada por Room
 * sin modificar el ViewModel ni la Activity.
 */
interface DespachoRepositorio {
    suspend fun obtenerParihuelaPorCodigo(codigo: String): ParihuelaDespacho?
    suspend fun estaParihuelaCargada(codigo: String): Boolean
    suspend fun registrarCargaParihuela(registro: RegistroCargaParihuela)
    suspend fun quitarCargaParihuela(codigoParihuela: String, placaFurgon: String): Boolean
    suspend fun obtenerParihuelasCargadas(placaFurgon: String): List<RegistroCargaParihuela>
    suspend fun limpiarCargasEnCurso(placaFurgon: String)
}

/**
 * Implementación temporal de [DespachoRepositorio] para AGV-010 y AGV-018:
 * - Consulta las parihuelas existentes en Room en modo solo lectura vía [ParihuelaDao].
 * - Mantiene en memoria las parihuelas validadas al furgón hasta integrar la migración v2.
 */
class DespachoRepositorioLocal(
    private val parihuelaDao: ParihuelaDao
) : DespachoRepositorio {

    override suspend fun obtenerParihuelaPorCodigo(codigo: String): ParihuelaDespacho? {
        val entidad = parihuelaDao.getByCodigo(codigo.trim()) ?: return null
        return ParihuelaDespacho(
            id = entidad.id,
            codigo = entidad.codigo,
            estado = entidad.estado,
            variedad = entidad.variedad,
            cuartel = entidad.cuartel,
            clp = entidad.clp,
            cuadrilla = entidad.cuadrilla,
            conteoJabas = entidad.conteoJabas,
            horaSellado = entidad.horaSellado
        )
    }

    override suspend fun estaParihuelaCargada(codigo: String): Boolean {
        val codigoLimpio = codigo.trim()
        return synchronized(cargasEnMemoria) {
            cargasEnMemoria.any { it.codigoParihuela.equals(codigoLimpio, ignoreCase = true) }
        }
    }

    override suspend fun registrarCargaParihuela(registro: RegistroCargaParihuela) {
        synchronized(cargasEnMemoria) {
            cargasEnMemoria.add(registro)
        }
    }

    override suspend fun quitarCargaParihuela(codigoParihuela: String, placaFurgon: String): Boolean {
        val codigoLimpio = codigoParihuela.trim()
        val placaLimpia = placaFurgon.trim()
        return synchronized(cargasEnMemoria) {
            val indice = cargasEnMemoria.indexOfFirst {
                it.codigoParihuela.equals(codigoLimpio, ignoreCase = true) &&
                    (placaLimpia.isEmpty() || it.placaFurgon.equals(placaLimpia, ignoreCase = true))
            }
            if (indice >= 0) {
                cargasEnMemoria.removeAt(indice)
                true
            } else {
                false
            }
        }
    }

    override suspend fun obtenerParihuelasCargadas(placaFurgon: String): List<RegistroCargaParihuela> {
        val placaLimpia = placaFurgon.trim()
        return synchronized(cargasEnMemoria) {
            cargasEnMemoria.filter { it.placaFurgon.equals(placaLimpia, ignoreCase = true) }
        }
    }

    override suspend fun limpiarCargasEnCurso(placaFurgon: String) {
        val placaLimpia = placaFurgon.trim()
        synchronized(cargasEnMemoria) {
            cargasEnMemoria.removeAll { it.placaFurgon.equals(placaLimpia, ignoreCase = true) }
        }
    }

    companion object {
        private val cargasEnMemoria = mutableListOf<RegistroCargaParihuela>()
    }
}
