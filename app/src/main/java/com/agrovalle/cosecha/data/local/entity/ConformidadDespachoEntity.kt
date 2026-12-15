package com.agrovalle.cosecha.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

/**
 * Entidad Room para la conformidad normal o por excepción del despacho (AGV-012).
 */
@Entity(
    tableName = "conformidades_despacho",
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
data class ConformidadDespachoEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "despacho_id")
    val despachoId: Long? = null,
    @ColumnInfo(name = "placa_furgon")
    val placaFurgon: String,
    val operador: String,
    @ColumnInfo(name = "conteo_parihuelas")
    val conteoParihuelas: Int,
    @ColumnInfo(name = "temp_promedio")
    val tempPromedio: Double? = null,
    @ColumnInfo(name = "tipo_conformidad")
    val tipoConformidad: String,
    @ColumnInfo(name = "motivo_excepcion")
    val motivoExcepcion: String? = null,
    @ColumnInfo(name = "firma_responsable")
    val firmaResponsable: String,
    @ColumnInfo(name = "firma_base64")
    val firmaBase64: String? = null,
    @ColumnInfo(name = "fecha_hora_conformidad")
    val fechaHoraConformidad: Date,
    val sincronizado: Boolean = false
)
