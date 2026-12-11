package com.agrovalle.cosecha.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.agrovalle.cosecha.data.local.entity.GuiaDespachoEntity

/**
 * DAO para la emisión y consulta de guías electrónicas con precinto (AGV-017).
 */
@Dao
interface GuiaDespachoDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertarGuia(guia: GuiaDespachoEntity): Long

    @Query("SELECT COUNT(*) FROM guias_despacho")
    suspend fun contarGuiasEmitidas(): Int

    @Query("SELECT * FROM guias_despacho WHERE numero_guia = :numeroGuia LIMIT 1")
    suspend fun obtenerGuiaPorNumero(numeroGuia: String): GuiaDespachoEntity?

    @Query("SELECT * FROM guias_despacho ORDER BY fecha_hora_emision DESC, id DESC")
    suspend fun obtenerGuiasEmitidas(): List<GuiaDespachoEntity>
}
