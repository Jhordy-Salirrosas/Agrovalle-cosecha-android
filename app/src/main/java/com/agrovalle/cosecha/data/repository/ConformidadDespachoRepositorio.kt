package com.agrovalle.cosecha.data.repository

import java.util.Date

/**
 * Tipo de conformidad registrada al cierre del despacho (AGV-012).
 */
enum class TipoConformidad {
    CONFORME_NORMAL,
    CONFORME_EXCEPCION
}

/**
 * Registro de conformidad y firma del despacho al furgón (AGV-012).
 * No es una entidad Room; se mantiene detrás de [ConformidadDespachoRepositorio]
 * hasta integrar la migración de base de datos.
 */
data class RegistroConformidadDespacho(
    val placaFurgon: String,
    val operador: String,
    val conteoParihuelas: Int,
    val temperaturaPromedio: Double?,
    val tipoConformidad: TipoConformidad,
    val motivoExcepcion: String?,
    val firmaResponsable: String,
    val fechaHoraConformidad: Date = Date()
)

/**
 * Interfaz de persistencia para la conformidad del despacho (AGV-012).
 */
interface ConformidadDespachoRepositorio {
    suspend fun guardarConformidad(registro: RegistroConformidadDespacho)
    suspend fun obtenerUltimaConformidad(placaFurgon: String): RegistroConformidadDespacho?
    suspend fun obtenerConformidades(): List<RegistroConformidadDespacho>
}

/**
 * Implementación temporal en memoria de [ConformidadDespachoRepositorio].
 */
class ConformidadDespachoRepositorioMemoria : ConformidadDespachoRepositorio {

    override suspend fun guardarConformidad(registro: RegistroConformidadDespacho) {
        synchronized(conformidadesEnMemoria) {
            conformidadesEnMemoria.add(registro)
        }
    }

    override suspend fun obtenerUltimaConformidad(placaFurgon: String): RegistroConformidadDespacho? {
        val placaLimpia = placaFurgon.trim()
        return synchronized(conformidadesEnMemoria) {
            conformidadesEnMemoria.lastOrNull {
                it.placaFurgon.equals(placaLimpia, ignoreCase = true)
            }
        }
    }

    override suspend fun obtenerConformidades(): List<RegistroConformidadDespacho> {
        return synchronized(conformidadesEnMemoria) {
            conformidadesEnMemoria.toList()
        }
    }

    companion object {
        private val conformidadesEnMemoria = mutableListOf<RegistroConformidadDespacho>()
    }
}
