package com.agrovalle.cosecha.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

/**
 * Entidad Room que representa la cabecera de despacho de un furgón (AGV-010).
 */
@Entity(
    tableName = "despachos",
    indices = [Index(value = ["placa_furgon"])]
)
data class DespachoEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "placa_furgon")
    val placaFurgon: String,
    val operador: String,
    val estado: String = ESTADO_EN_CARGA,
    @ColumnInfo(name = "fecha_inicio")
    val fechaInicio: Date,
    @ColumnInfo(name = "fecha_cierre")
    val fechaCierre: Date? = null,
    val sincronizado: Boolean = false
) {
    companion object {
        const val ESTADO_EN_CARGA = "EN_CARGA"
        const val ESTADO_FINALIZADO = "FINALIZADO"
        const val ESTADO_EMITIDO = "EMITIDO"
    }
}
