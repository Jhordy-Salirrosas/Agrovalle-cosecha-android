package com.agrovalle.cosecha.data.local.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.agrovalle.cosecha.data.local.entity.CierreDestajoOperadorEntity
import com.agrovalle.cosecha.data.local.entity.CierreDiarioEntity

/**
 * Proyección de la consulta SUM / GROUP BY de destajo por operador y cuadrilla (AGV-014).
 */
data class ResumenDestajoOperadorQuery(
    val operador: String,
    val cuadrilla: String,
    @ColumnInfo(name = "total_jabas")
    val totalJabas: Int,
    @ColumnInfo(name = "total_kilos_netos")
    val totalKilosNetos: Double,
    @ColumnInfo(name = "total_parihuelas")
    val totalParihuelas: Int
)

/**
 * Proyección de totales generales del día (AGV-014).
 */
data class TotalesCierreDiarioQuery(
    @ColumnInfo(name = "total_jabas")
    val totalJabas: Int,
    @ColumnInfo(name = "total_kilos_netos")
    val totalKilosNetos: Double,
    @ColumnInfo(name = "total_parihuelas")
    val totalParihuelas: Int
)

/**
 * Proyección de resumen por variedad y cuartel del día (AGV-014).
 */
data class ResumenVariedadCuartelQuery(
    val variedad: String,
    val cuartel: String,
    @ColumnInfo(name = "total_jabas")
    val totalJabas: Int,
    @ColumnInfo(name = "total_kilos_netos")
    val totalKilosNetos: Double
)

/**
 * DAO para el cierre diario, destajo consolidado y consultas SUM / GROUP BY (AGV-014).
 */
@Dao
interface CierreDiarioDao {

    @Query(
        """
        SELECT
            p.jornalero AS operador,
            COALESCE(pa.cuadrilla, '') AS cuadrilla,
            SUM(p.cantidad_jabas) AS total_jabas,
            SUM(p.peso_kg) AS total_kilos_netos,
            COUNT(DISTINCT p.parihuela_id) AS total_parihuelas
        FROM pesajes p
        INNER JOIN parihuelas pa ON pa.id = p.parihuela_id
        WHERE p.fecha_hora BETWEEN :inicioDiaMs AND :finDiaMs
        GROUP BY p.jornalero, pa.cuadrilla
        ORDER BY p.jornalero ASC
        """
    )
    suspend fun consultarDestajoPorOperador(
        inicioDiaMs: Long,
        finDiaMs: Long
    ): List<ResumenDestajoOperadorQuery>

    @Query(
        """
        SELECT
            COALESCE(SUM(cantidad_jabas), 0) AS total_jabas,
            COALESCE(SUM(peso_kg), 0.0) AS total_kilos_netos,
            COUNT(DISTINCT parihuela_id) AS total_parihuelas
        FROM pesajes
        WHERE fecha_hora BETWEEN :inicioDiaMs AND :finDiaMs
        """
    )
    suspend fun consultarTotalesDiarios(
        inicioDiaMs: Long,
        finDiaMs: Long
    ): TotalesCierreDiarioQuery

    @Query(
        """
        SELECT
            pa.variedad AS variedad,
            pa.cuartel AS cuartel,
            SUM(p.cantidad_jabas) AS total_jabas,
            SUM(p.peso_kg) AS total_kilos_netos
        FROM pesajes p
        INNER JOIN parihuelas pa ON pa.id = p.parihuela_id
        WHERE p.fecha_hora BETWEEN :inicioDiaMs AND :finDiaMs
        GROUP BY pa.variedad, pa.cuartel
        ORDER BY pa.cuartel ASC, pa.variedad ASC
        """
    )
    suspend fun consultarResumenPorVariedadYCuartel(
        inicioDiaMs: Long,
        finDiaMs: Long
    ): List<ResumenVariedadCuartelQuery>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertarCierreDiario(cierre: CierreDiarioEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertarDestajosOperador(destajos: List<CierreDestajoOperadorEntity>)

    @Query("SELECT * FROM cierres_diarios WHERE fecha_cierre = :fechaCierre LIMIT 1")
    suspend fun obtenerCierrePorFecha(fechaCierre: String): CierreDiarioEntity?

    @Query("SELECT * FROM cierre_destajo_operador WHERE cierre_diario_id = :cierreDiarioId ORDER BY operador ASC")
    suspend fun obtenerDestajosPorCierre(cierreDiarioId: Long): List<CierreDestajoOperadorEntity>

    @Transaction
    suspend fun guardarCierreCompleto(
        cierre: CierreDiarioEntity,
        destajos: List<CierreDestajoOperadorEntity>
    ): Long {
        val cierreId = insertarCierreDiario(cierre)
        if (destajos.isNotEmpty()) {
            insertarDestajosOperador(destajos.map { it.copy(cierreDiarioId = cierreId) })
        }
        return cierreId
    }
}
