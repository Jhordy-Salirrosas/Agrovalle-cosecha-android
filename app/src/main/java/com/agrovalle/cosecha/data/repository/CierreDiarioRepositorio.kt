package com.agrovalle.cosecha.data.repository

import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.local.dao.CierreDiarioDao
import com.agrovalle.cosecha.data.local.dao.ResumenVariedadCuartelQuery
import com.agrovalle.cosecha.data.local.dao.SincronizacionDao
import com.agrovalle.cosecha.data.local.entity.CierreDestajoOperadorEntity
import com.agrovalle.cosecha.data.local.entity.CierreDiarioEntity
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.util.FilaDestajoOperador
import com.agrovalle.cosecha.util.GeneradorCsvCierreDiario
import java.util.Date

/**
 * Resumen consolidado por variedad y cuartel para el reporte de cierre diario (AGV-014).
 */
data class ResumenVariedadCuartel(
    val variedad: String,
    val cuartel: String,
    val totalJabas: Int,
    val totalKilosNetos: Double
)

/**
 * Modelo completo del reporte de cierre diario construido desde las consultas SUM / GROUP BY.
 */
data class ReporteCierreDiario(
    val fechaCierre: String,
    val tarifaPorKilo: Double,
    val filasDestajo: List<FilaDestajoOperador>,
    val resumenVariedadCuartel: List<ResumenVariedadCuartel>,
    val totalJabas: Int,
    val totalKilosNetos: Double,
    val totalParihuelas: Int,
    val totalMontoDestajo: Double,
    val contenidoCsv: String
)

/**
 * Interfaz de persistencia para el reporte de cierre diario y destajo (AGV-014).
 */
interface CierreDiarioRepositorio {
    suspend fun consultarReporteDelDia(
        fechaCierre: String,
        inicioDiaMs: Long,
        finDiaMs: Long,
        tarifaPorKilo: Double
    ): ReporteCierreDiario

    suspend fun guardarCierreDiario(
        reporte: ReporteCierreDiario,
        fundo: String,
        jornada: String,
        operadorCierre: String,
        ahora: Date = Date()
    ): Long
}

/**
 * Implementación real sobre Room de [CierreDiarioRepositorio] usando las consultas
 * `SUM` / `GROUP BY` de [CierreDiarioDao] y [GeneradorCsvCierreDiario].
 */
class CierreDiarioRepositorioRoom(
    private val cierreDiarioDao: CierreDiarioDao,
    private val sincronizacionDao: SincronizacionDao
) : CierreDiarioRepositorio {

    override suspend fun consultarReporteDelDia(
        fechaCierre: String,
        inicioDiaMs: Long,
        finDiaMs: Long,
        tarifaPorKilo: Double
    ): ReporteCierreDiario {
        val tarifaValida = tarifaPorKilo.coerceAtLeast(0.0)
        val resumenOperadores = cierreDiarioDao.consultarDestajoPorOperador(inicioDiaMs, finDiaMs)
        val totales = cierreDiarioDao.consultarTotalesDiarios(inicioDiaMs, finDiaMs)
        val resumenVariedad = cierreDiarioDao
            .consultarResumenPorVariedadYCuartel(inicioDiaMs, finDiaMs)
            .map { it.aModelo() }

        val filas = resumenOperadores.map { fila ->
            FilaDestajoOperador(
                operador = fila.operador,
                cuadrilla = fila.cuadrilla,
                totalJabas = fila.totalJabas,
                totalKilosNetos = fila.totalKilosNetos,
                totalParihuelas = fila.totalParihuelas,
                tarifaPorKilo = tarifaValida
            )
        }

        val totalMonto = filas.sumOf { it.montoDestajo }
        val csv = GeneradorCsvCierreDiario.generarCsvCierreDiario(fechaCierre, filas)

        return ReporteCierreDiario(
            fechaCierre = fechaCierre,
            tarifaPorKilo = tarifaValida,
            filasDestajo = filas,
            resumenVariedadCuartel = resumenVariedad,
            totalJabas = totales.totalJabas,
            totalKilosNetos = totales.totalKilosNetos,
            totalParihuelas = totales.totalParihuelas,
            totalMontoDestajo = totalMonto,
            contenidoCsv = csv
        )
    }

    override suspend fun guardarCierreDiario(
        reporte: ReporteCierreDiario,
        fundo: String,
        jornada: String,
        operadorCierre: String,
        ahora: Date
    ): Long {
        val existente = cierreDiarioDao.obtenerCierrePorFecha(reporte.fechaCierre)
        if (existente != null) {
            return existente.id
        }

        val cierreEntity = CierreDiarioEntity(
            fechaCierre = reporte.fechaCierre,
            fundo = fundo.trim(),
            jornada = jornada.trim(),
            operadorCierre = operadorCierre.trim(),
            totalJabas = reporte.totalJabas,
            totalKilosNetos = reporte.totalKilosNetos,
            totalParihuelas = reporte.totalParihuelas,
            totalMontoDestajo = reporte.totalMontoDestajo,
            fechaHoraGeneracion = ahora,
            sincronizado = false
        )

        val destajosEntity = reporte.filasDestajo.map { fila ->
            CierreDestajoOperadorEntity(
                cierreDiarioId = 0L,
                operador = fila.operador,
                cuadrilla = fila.cuadrilla,
                totalJabas = fila.totalJabas,
                totalKilosNetos = fila.totalKilosNetos,
                totalParihuelas = fila.totalParihuelas,
                tarifaKg = fila.tarifaPorKilo,
                montoDestajo = fila.montoDestajo
            )
        }

        val cierreId = cierreDiarioDao.guardarCierreCompleto(cierreEntity, destajosEntity)
        sincronizacionDao.encolarRegistro(
            ColaSincronizacionEntity(
                tipoEntidad = ColaSincronizacionEntity.TIPO_CIERRE_DIARIO,
                entidadId = cierreId,
                referenciaLegible = "Cierre ${reporte.fechaCierre} • ${reporte.totalJabas} jabas",
                payloadJson = com.agrovalle.cosecha.data.remote.ContratoSincronizacionErp.construirPayloadCierreDiario(
                    cierreId = cierreId,
                    fechaCierre = reporte.fechaCierre,
                    fundo = fundo,
                    jornada = jornada,
                    totalJabas = reporte.totalJabas,
                    totalKilosNetos = reporte.totalKilosNetos,
                    totalParihuelas = reporte.totalParihuelas,
                    totalMontoDestajo = reporte.totalMontoDestajo
                ),
                estado = ColaSincronizacionEntity.ESTADO_PENDIENTE,
                fechaCreacion = ahora,
                fechaActualizacion = ahora
            )
        )
        return cierreId
    }

    private fun ResumenVariedadCuartelQuery.aModelo(): ResumenVariedadCuartel {
        return ResumenVariedadCuartel(
            variedad = variedad,
            cuartel = cuartel,
            totalJabas = totalJabas,
            totalKilosNetos = totalKilosNetos
        )
    }
}

/**
 * Fachada de acceso rápido al repositorio Room de cierre diario (patrón S09).
 */
class CierreDiarioRepositorioLocal : CierreDiarioRepositorio {

    private fun obtenerRoom(): CierreDiarioRepositorioRoom {
        return AgroValleDatabase.obtenerInstanciaInicializada().crearCierreDiarioRepositorio()
    }

    override suspend fun consultarReporteDelDia(
        fechaCierre: String,
        inicioDiaMs: Long,
        finDiaMs: Long,
        tarifaPorKilo: Double
    ): ReporteCierreDiario = obtenerRoom().consultarReporteDelDia(
        fechaCierre,
        inicioDiaMs,
        finDiaMs,
        tarifaPorKilo
    )

    override suspend fun guardarCierreDiario(
        reporte: ReporteCierreDiario,
        fundo: String,
        jornada: String,
        operadorCierre: String,
        ahora: Date
    ): Long = obtenerRoom().guardarCierreDiario(reporte, fundo, jornada, operadorCierre, ahora)
}
