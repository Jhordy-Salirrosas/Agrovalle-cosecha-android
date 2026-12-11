package com.agrovalle.cosecha.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.agrovalle.cosecha.data.local.entity.MedicionTermicaEntity

/**
 * DAO para las mediciones de temperatura de pulpa en 3 puntos (AGV-011).
 */
@Dao
interface ControlTermicoDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertarMedicion(medicion: MedicionTermicaEntity): Long

    @Query(
        """
        SELECT * FROM mediciones_termicas
        WHERE UPPER(placa_furgon) = UPPER(:placaFurgon)
          AND UPPER(codigo_parihuela) = UPPER(:codigoParihuela)
        ORDER BY fecha_hora_registro DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun obtenerUltimaMedicion(
        placaFurgon: String,
        codigoParihuela: String
    ): MedicionTermicaEntity?

    @Query(
        """
        SELECT * FROM mediciones_termicas
        WHERE UPPER(placa_furgon) = UPPER(:placaFurgon)
        ORDER BY fecha_hora_registro ASC, id ASC
        """
    )
    suspend fun obtenerMedicionesPorFurgon(placaFurgon: String): List<MedicionTermicaEntity>
}
