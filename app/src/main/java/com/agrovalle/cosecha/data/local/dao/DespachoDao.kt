package com.agrovalle.cosecha.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.agrovalle.cosecha.data.local.entity.DespachoEntity
import com.agrovalle.cosecha.data.local.entity.DespachoParihuelaEntity
import com.agrovalle.cosecha.data.local.entity.EstadoParihuela
import java.util.Date

/**
 * DAO para despachos de furgón y carga/retiro de parihuelas (AGV-010 y AGV-018).
 */
@Dao
interface DespachoDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertarDespacho(despacho: DespachoEntity): Long

    @Query(
        """
        SELECT * FROM despachos
        WHERE UPPER(placa_furgon) = UPPER(:placaFurgon)
          AND estado = :estado
        ORDER BY id DESC
        LIMIT 1
        """
    )
    suspend fun obtenerDespachoPorPlacaYEstado(
        placaFurgon: String,
        estado: String = DespachoEntity.ESTADO_EN_CARGA
    ): DespachoEntity?

    @Query("SELECT * FROM despachos WHERE id = :despachoId")
    suspend fun obtenerDespachoPorId(despachoId: Long): DespachoEntity?

    @Query(
        """
        UPDATE despachos
        SET estado = :estado, fecha_cierre = :fechaCierre
        WHERE id = :despachoId
        """
    )
    suspend fun actualizarEstadoDespacho(despachoId: Long, estado: String, fechaCierre: Date?): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertarCargaParihuela(carga: DespachoParihuelaEntity): Long

    @Query(
        """
        SELECT * FROM despacho_parihuelas
        WHERE UPPER(codigo_parihuela) = UPPER(:codigoParihuela)
        LIMIT 1
        """
    )
    suspend fun obtenerCargaPorCodigo(codigoParihuela: String): DespachoParihuelaEntity?

    @Query(
        """
        SELECT dp.* FROM despacho_parihuelas dp
        INNER JOIN despachos d ON d.id = dp.despacho_id
        WHERE UPPER(d.placa_furgon) = UPPER(:placaFurgon)
          AND d.estado = :estadoDespacho
        ORDER BY dp.fecha_hora_carga ASC, dp.id ASC
        """
    )
    suspend fun obtenerCargasActivasPorPlaca(
        placaFurgon: String,
        estadoDespacho: String = DespachoEntity.ESTADO_EN_CARGA
    ): List<DespachoParihuelaEntity>

    @Query(
        """
        DELETE FROM despacho_parihuelas
        WHERE UPPER(codigo_parihuela) = UPPER(:codigoParihuela)
          AND despacho_id = :despachoId
        """
    )
    suspend fun eliminarCargaPorCodigoYDespacho(codigoParihuela: String, despachoId: Long): Int

    @Query("DELETE FROM despacho_parihuelas WHERE despacho_id = :despachoId")
    suspend fun eliminarCargasPorDespacho(despachoId: Long): Int

    @Query(
        """
        UPDATE parihuelas
        SET estado = :nuevoEstado
        WHERE UPPER(codigo) = UPPER(:codigoParihuela)
        """
    )
    suspend fun actualizarEstadoParihuelaPorCodigo(
        codigoParihuela: String,
        nuevoEstado: EstadoParihuela
    ): Int

    /**
     * Registra la carga de una parihuela y la marca como DESPACHADA en una sola transacción.
     */
    @Transaction
    suspend fun registrarCargaYMarcarDespachada(carga: DespachoParihuelaEntity): Long {
        val idCarga = insertarCargaParihuela(carga)
        actualizarEstadoParihuelaPorCodigo(carga.codigoParihuela, EstadoParihuela.DESPACHADA)
        return idCarga
    }

    /**
     * Quita una parihuela cargada por error y restaura su estado original sellado (AGV-018).
     */
    @Transaction
    suspend fun quitarCargaYRestaurarSellada(codigoParihuela: String, despachoId: Long): Boolean {
        val carga = obtenerCargaPorCodigo(codigoParihuela) ?: return false
        if (carga.despachoId != despachoId) return false
        val eliminadas = eliminarCargaPorCodigoYDespacho(codigoParihuela, despachoId)
        if (eliminadas > 0) {
            actualizarEstadoParihuelaPorCodigo(carga.codigoParihuela, carga.estadoOriginal)
            return true
        }
        return false
    }

    /**
     * Limpia todas las cargas en curso de un despacho y restaura las parihuelas a su estado sellado.
     */
    @Transaction
    suspend fun limpiarCargasYRestaurarSelladas(placaFurgon: String) {
        val despacho = obtenerDespachoPorPlacaYEstado(placaFurgon) ?: return
        val cargas = obtenerCargasActivasPorPlaca(placaFurgon)
        for (carga in cargas) {
            actualizarEstadoParihuelaPorCodigo(carga.codigoParihuela, carga.estadoOriginal)
        }
        eliminarCargasPorDespacho(despacho.id)
    }
}
