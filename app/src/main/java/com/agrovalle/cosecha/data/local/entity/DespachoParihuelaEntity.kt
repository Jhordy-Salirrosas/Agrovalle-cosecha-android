package com.agrovalle.cosecha.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

/**
 * Entidad Room que vincula una parihuela validada a un despacho de furgón (AGV-010 y AGV-018).
 * Tiene índice único en `codigo_parihuela` para impedir el doble despacho de la misma parihuela.
 */
@Entity(
    tableName = "despacho_parihuelas",
    foreignKeys = [
        ForeignKey(
            entity = DespachoEntity::class,
            parentColumns = ["id"],
            childColumns = ["despacho_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ParihuelaEntity::class,
            parentColumns = ["id"],
            childColumns = ["parihuela_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["despacho_id"]),
        Index(value = ["parihuela_id"]),
        Index(value = ["codigo_parihuela"], unique = true)
    ]
)
data class DespachoParihuelaEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "despacho_id")
    val despachoId: Long,
    @ColumnInfo(name = "parihuela_id")
    val parihuelaId: Long,
    @ColumnInfo(name = "codigo_parihuela")
    val codigoParihuela: String,
    val variedad: String,
    val cuartel: String,
    @ColumnInfo(name = "conteo_jabas")
    val conteoJabas: Int,
    @ColumnInfo(name = "estado_original")
    val estadoOriginal: EstadoParihuela = EstadoParihuela.SELLADA,
    @ColumnInfo(name = "fecha_hora_carga")
    val fechaHoraCarga: Date
)
