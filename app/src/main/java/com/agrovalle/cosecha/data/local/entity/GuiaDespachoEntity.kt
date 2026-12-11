package com.agrovalle.cosecha.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

/**
 * Entidad Room para la guía electrónica emitida con número de precinto (AGV-017).
 * Tiene índice único en `numero_guia`.
 */
@Entity(
    tableName = "guias_despacho",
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
        Index(value = ["placa_furgon"]),
        Index(value = ["numero_guia"], unique = true)
    ]
)
data class GuiaDespachoEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "despacho_id")
    val despachoId: Long? = null,
    @ColumnInfo(name = "numero_guia")
    val numeroGuia: String,
    @ColumnInfo(name = "numero_precinto")
    val numeroPrecinto: String,
    @ColumnInfo(name = "placa_furgon")
    val placaFurgon: String,
    val operador: String,
    @ColumnInfo(name = "conteo_parihuelas")
    val conteoParihuelas: Int,
    @ColumnInfo(name = "temp_promedio")
    val tempPromedio: Double,
    @ColumnInfo(name = "tipo_conformidad")
    val tipoConformidad: String,
    @ColumnInfo(name = "motivo_excepcion")
    val motivoExcepcion: String? = null,
    @ColumnInfo(name = "firma_responsable")
    val firmaResponsable: String,
    @ColumnInfo(name = "firma_base64")
    val firmaBase64: String? = null,
    @ColumnInfo(name = "fecha_hora_emision")
    val fechaHoraEmision: Date,
    val sincronizado: Boolean = false
)
