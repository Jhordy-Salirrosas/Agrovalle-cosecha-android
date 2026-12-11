package com.agrovalle.cosecha.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.agrovalle.cosecha.data.local.entity.ConformidadDespachoEntity

/**
 * DAO para la conformidad normal y por excepción del despacho (AGV-012).
 */
@Dao
interface ConformidadDespachoDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertarConformidad(conformidad: ConformidadDespachoEntity): Long

    @Query(
        """
        SELECT * FROM conformidades_despacho
        WHERE UPPER(placa_furgon) = UPPER(:placaFurgon)
        ORDER BY fecha_hora_conformidad DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun obtenerUltimaConformidad(placaFurgon: String): ConformidadDespachoEntity?

    @Query("SELECT * FROM conformidades_despacho ORDER BY fecha_hora_conformidad DESC, id DESC")
    suspend fun obtenerConformidades(): List<ConformidadDespachoEntity>
}
