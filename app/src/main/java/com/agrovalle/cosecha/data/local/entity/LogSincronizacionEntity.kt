package com.agrovalle.cosecha.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

/**
 * Entidad Room para auditar cada intento de sincronización de un registro en cola (AGV-013).
 */
@Entity(
    tableName = "log_sincronizacion",
    foreignKeys = [
        ForeignKey(
            entity = ColaSincronizacionEntity::class,
            parentColumns = ["id"],
            childColumns = ["cola_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["cola_id"])]
)
data class LogSincronizacionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "cola_id")
    val colaId: Long,
    @ColumnInfo(name = "codigo_http")
    val codigoHttp: Int,
    val resultado: String,
    val detalle: String,
    @ColumnInfo(name = "fecha_intento")
    val fechaIntento: Date
) {
    companion object {
        const val RESULTADO_EXITO = "EXITO"
        const val RESULTADO_ERROR_RED = "ERROR_RED"
        const val RESULTADO_ERROR_AUTH = "ERROR_AUTH"
        const val RESULTADO_ERROR_LIMITE = "ERROR_LIMITE"
        const val RESULTADO_ERROR_CONTRATO = "ERROR_CONTRATO"
        const val RESULTADO_ERROR_SERVIDOR = "ERROR_SERVIDOR"
    }
}
