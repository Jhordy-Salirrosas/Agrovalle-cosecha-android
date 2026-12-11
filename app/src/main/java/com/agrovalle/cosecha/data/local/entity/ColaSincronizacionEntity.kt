package com.agrovalle.cosecha.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

/**
 * Entidad Room que representa un registro en la cola de sincronización offline (AGV-013).
 */
@Entity(
    tableName = "cola_sincronizacion",
    indices = [
        Index(value = ["estado"]),
        Index(value = ["tipo_entidad", "entidad_id"])
    ]
)
data class ColaSincronizacionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "tipo_entidad")
    val tipoEntidad: String,
    @ColumnInfo(name = "entidad_id")
    val entidadId: Long,
    @ColumnInfo(name = "referencia_legible")
    val referenciaLegible: String,
    @ColumnInfo(name = "payload_json")
    val payloadJson: String,
    val estado: String = ESTADO_PENDIENTE,
    val intentos: Int = 0,
    @ColumnInfo(name = "ultimo_error")
    val ultimoError: String? = null,
    @ColumnInfo(name = "fecha_creacion")
    val fechaCreacion: Date,
    @ColumnInfo(name = "fecha_actualizacion")
    val fechaActualizacion: Date
) {
    companion object {
        const val ESTADO_PENDIENTE = "PENDIENTE"
        const val ESTADO_SUBIDO = "SUBIDO"
        const val ESTADO_FALLIDO = "FALLIDO"

        const val TIPO_DESPACHO = "DESPACHO"
        const val TIPO_MEDICION_TERMICA = "MEDICION_TERMICA"
        const val TIPO_CONFORMIDAD = "CONFORMIDAD"
        const val TIPO_GUIA_DESPACHO = "GUIA_DESPACHO"
        const val TIPO_CIERRE_DIARIO = "CIERRE_DIARIO"
    }
}
