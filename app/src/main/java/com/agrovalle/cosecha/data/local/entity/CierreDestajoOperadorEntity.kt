package com.agrovalle.cosecha.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Entidad Room para el detalle de destajo consolidado por operador en un cierre diario (AGV-014).
 */
@Entity(
    tableName = "cierre_destajo_operador",
    foreignKeys = [
        ForeignKey(
            entity = CierreDiarioEntity::class,
            parentColumns = ["id"],
            childColumns = ["cierre_diario_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["cierre_diario_id"])]
)
data class CierreDestajoOperadorEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "cierre_diario_id")
    val cierreDiarioId: Long,
    val operador: String,
    val cuadrilla: String,
    @ColumnInfo(name = "total_jabas")
    val totalJabas: Int,
    @ColumnInfo(name = "total_kilos_netos")
    val totalKilosNetos: Double,
    @ColumnInfo(name = "total_parihuelas")
    val totalParihuelas: Int,
    @ColumnInfo(name = "tarifa_kg")
    val tarifaKg: Double,
    @ColumnInfo(name = "monto_destajo")
    val montoDestajo: Double
)
