package com.agrovalle.cosecha.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

/**
 * Entidad Room para registrar las 3 lecturas de temperatura de pulpa (AGV-011).
 */
@Entity(
    tableName = "mediciones_termicas",
    foreignKeys = [
        ForeignKey(
            entity = DespachoEntity::class,
            parentColumns = ["id"],
            childColumns = ["despacho_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["despacho_id"]),
        Index(value = ["placa_furgon"])
    ]
)
data class MedicionTermicaEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "despacho_id")
    val despachoId: Long? = null,
    @ColumnInfo(name = "placa_furgon")
    val placaFurgon: String,
    @ColumnInfo(name = "codigo_parihuela")
    val codigoParihuela: String,
    val operador: String,
    @ColumnInfo(name = "temp_punto_1")
    val tempPunto1: Double,
    @ColumnInfo(name = "temp_punto_2")
    val tempPunto2: Double,
    @ColumnInfo(name = "temp_punto_3")
    val tempPunto3: Double,
    @ColumnInfo(name = "temp_promedio")
    val tempPromedio: Double,
    @ColumnInfo(name = "temp_maxima_c", defaultValue = "0")
    val tempMaximaC: Double = 0.0,
    @ColumnInfo(name = "alerta_termica", defaultValue = "0")
    val alertaTermica: Boolean = false,
    @ColumnInfo(name = "observacion")
    val observacion: String? = null,
    @ColumnInfo(name = "fecha_hora_registro")
    val fechaHoraRegistro: Date,
    val sincronizado: Boolean = false
)
