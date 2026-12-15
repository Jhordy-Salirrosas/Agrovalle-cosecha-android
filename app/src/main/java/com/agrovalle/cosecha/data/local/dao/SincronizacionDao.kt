package com.agrovalle.cosecha.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.LogSincronizacionEntity
import java.util.Date

/**
 * DAO para la cola de sincronización offline y su bitácora de intentos (AGV-013).
 */
@Dao
interface SincronizacionDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun encolarRegistro(registro: ColaSincronizacionEntity): Long

    @Query("SELECT * FROM cola_sincronizacion ORDER BY fecha_actualizacion DESC, id DESC")
    suspend fun obtenerTodos(): List<ColaSincronizacionEntity>

    @Query("SELECT * FROM cola_sincronizacion WHERE estado = :estado ORDER BY fecha_creacion ASC, id ASC")
    suspend fun obtenerPorEstado(estado: String): List<ColaSincronizacionEntity>

    @Query("SELECT COUNT(*) FROM cola_sincronizacion WHERE estado = :estado")
    suspend fun contarPorEstado(estado: String): Int

    @Query(
        """
        SELECT * FROM cola_sincronizacion
        WHERE tipo_entidad = :tipoEntidad
          AND entidad_id = :entidadId
        LIMIT 1
        """
    )
    suspend fun obtenerPorEntidad(tipoEntidad: String, entidadId: Long): ColaSincronizacionEntity?

    @Query(
        """
        UPDATE cola_sincronizacion
        SET estado = :estado,
            intentos = intentos + 1,
            ultimo_error = :ultimoError,
            fecha_actualizacion = :fechaActualizacion
        WHERE id = :id
        """
    )
    suspend fun actualizarEstadoRegistro(
        id: Long,
        estado: String,
        ultimoError: String?,
        fechaActualizacion: Date
    ): Int

    @Query(
        """
        UPDATE cola_sincronizacion
        SET estado = 'PENDIENTE',
            fecha_actualizacion = :fechaActualizacion
        WHERE estado = 'FALLIDO'
        """
    )
    suspend fun marcarFallidosParaReintento(fechaActualizacion: Date): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertarLog(log: LogSincronizacionEntity): Long

    @Query("SELECT * FROM log_sincronizacion WHERE cola_id = :colaId ORDER BY fecha_intento DESC, id DESC")
    suspend fun obtenerLogsPorCola(colaId: Long): List<LogSincronizacionEntity>
}
