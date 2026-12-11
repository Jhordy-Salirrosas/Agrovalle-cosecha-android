package com.agrovalle.cosecha.data.repository

import java.util.Date

/**
 * Estado de sincronización de cada registro local pendiente de envío al servidor (AGV-013).
 */
enum class EstadoRegistroSincronizacion {
    PENDIENTE,
    SUBIDO,
    FALLIDO
}

/**
 * Representación de un elemento en la cola local de sincronización de cierre de turno.
 * No es una entidad Room; vive detrás de [SincronizacionRepositorio] hasta la migración v3.
 */
data class RegistroSincronizacion(
    val id: String,
    val tipoEntidad: String,
    val referencia: String,
    val estado: EstadoRegistroSincronizacion,
    val intentos: Int = 0,
    val ultimoError: String? = null,
    val fechaActualizacion: Date = Date()
)

/**
 * Resumen agregado de la cola de sincronización.
 */
data class ResumenSincronizacion(
    val pendientes: Int,
    val subidos: Int,
    val fallidos: Int,
    val registros: List<RegistroSincronizacion>
)

/**
 * Interfaz de persistencia y disparo de sincronización para AGV-013.
 *
 * Desacopla la pantalla y el ViewModel de:
 * - El DAO de cola de sincronización de Room (migración v3 de Diego).
 * - El cliente HTTP JSON/JWT (Angello).
 * - El worker en segundo plano con WorkManager (Sebastian).
 */
interface SincronizacionRepositorio {
    suspend fun obtenerResumenSincronizacion(): ResumenSincronizacion
    suspend fun ejecutarSincronizacionPendientes(): ResumenSincronizacion
    suspend fun reintentarRegistrosFallidos(): ResumenSincronizacion
}

/**
 * Implementación temporal en memoria de [SincronizacionRepositorio] para la UI de cierre de turno.
 * No realiza envíos HTTP/JWT ni programa WorkManager.
 */
class SincronizacionRepositorioMemoria(
    private val guiasRepositorio: EmitirGuiaRepositorio = EmitirGuiaRepositorioMemoria(),
    private val conformidadesRepositorio: ConformidadDespachoRepositorio = ConformidadDespachoRepositorioMemoria()
) : SincronizacionRepositorio {

    override suspend fun obtenerResumenSincronizacion(): ResumenSincronizacion {
        sincronizarColaDesdeMemoriaLocal()
        return construirResumen()
    }

    override suspend fun ejecutarSincronizacionPendientes(): ResumenSincronizacion {
        sincronizarColaDesdeMemoriaLocal()
        val ahora = Date()
        synchronized(colaEnMemoria) {
            for (i in colaEnMemoria.indices) {
                val item = colaEnMemoria[i]
                if (item.estado == EstadoRegistroSincronizacion.PENDIENTE) {
                    colaEnMemoria[i] = item.copy(
                        estado = EstadoRegistroSincronizacion.SUBIDO,
                        intentos = item.intentos + 1,
                        ultimoError = null,
                        fechaActualizacion = ahora
                    )
                }
            }
        }
        return construirResumen()
    }

    override suspend fun reintentarRegistrosFallidos(): ResumenSincronizacion {
        sincronizarColaDesdeMemoriaLocal()
        val ahora = Date()
        synchronized(colaEnMemoria) {
            for (i in colaEnMemoria.indices) {
                val item = colaEnMemoria[i]
                if (item.estado == EstadoRegistroSincronizacion.FALLIDO) {
                    colaEnMemoria[i] = item.copy(
                        estado = EstadoRegistroSincronizacion.SUBIDO,
                        intentos = item.intentos + 1,
                        ultimoError = null,
                        fechaActualizacion = ahora
                    )
                }
            }
        }
        return construirResumen()
    }

    private suspend fun sincronizarColaDesdeMemoriaLocal() {
        val guias = guiasRepositorio.obtenerGuiasEmitidas()
        val conformidades = conformidadesRepositorio.obtenerConformidades()

        synchronized(colaEnMemoria) {
            guias.forEach { guia ->
                val id = "GUIA-${guia.numeroGuia}"
                if (colaEnMemoria.none { it.id == id }) {
                    colaEnMemoria.add(
                        RegistroSincronizacion(
                            id = id,
                            tipoEntidad = "GUIA_DESPACHO",
                            referencia = "${guia.numeroGuia} • Precinto ${guia.numeroPrecinto}",
                            estado = EstadoRegistroSincronizacion.PENDIENTE
                        )
                    )
                }
            }
            conformidades.forEachIndexed { indice, conf ->
                val id = "CONF-${conf.placaFurgon}-$indice"
                if (colaEnMemoria.none { it.id == id }) {
                    colaEnMemoria.add(
                        RegistroSincronizacion(
                            id = id,
                            tipoEntidad = "CONFORMIDAD",
                            referencia = "${conf.placaFurgon} • ${conf.tipoConformidad.name}",
                            estado = EstadoRegistroSincronizacion.PENDIENTE
                        )
                    )
                }
            }
        }
    }

    private fun construirResumen(): ResumenSincronizacion {
        val copia = synchronized(colaEnMemoria) { colaEnMemoria.toList() }
        return ResumenSincronizacion(
            pendientes = copia.count { it.estado == EstadoRegistroSincronizacion.PENDIENTE },
            subidos = copia.count { it.estado == EstadoRegistroSincronizacion.SUBIDO },
            fallidos = copia.count { it.estado == EstadoRegistroSincronizacion.FALLIDO },
            registros = copia
        )
    }

    companion object {
        private val colaEnMemoria = mutableListOf<RegistroSincronizacion>()
    }
}
