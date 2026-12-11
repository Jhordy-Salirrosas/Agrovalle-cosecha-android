package com.agrovalle.cosecha.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

/**
 * Entidad Room para la cabecera del reporte de cierre diario (AGV-014).
 */
@Entity(
    tableName = "cierres_diarios",
    indices = [Index(value = ["fecha_cierre"], unique = true)]
)
data class CierreDiarioEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "fecha_cierre")
    val fechaCierre: String,
    val fundo: String,
    val jornada: String,
    @ColumnInfo(name = "operador_cierre")
    val operadorCierre: String,
    @ColumnInfo(name = "total_jabas")
    val totalJabas: Int,
    @ColumnInfo(name = "total_kilos_netos")
    val totalKilosNetos: Double,
    @ColumnInfo(name = "total_parihuelas")
    val totalParihuelas: Int,
    @ColumnInfo(name = "total_monto_destajo")
    val totalMontoDestajo: Double,
    @ColumnInfo(name = "fecha_hora_generacion")
    val fechaHoraGeneracion: Date,
    val sincronizado: Boolean = false
)
