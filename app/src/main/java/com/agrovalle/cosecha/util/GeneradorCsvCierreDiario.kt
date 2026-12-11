package com.agrovalle.cosecha.util

import java.util.Locale

/**
 * Fila de destajo consolidado por operador para el reporte CSV de cierre diario (AGV-014).
 * Clase pura en Kotlin (sin dependencias de Android ni de Room).
 */
data class FilaDestajoOperador(
    val operador: String,
    val cuadrilla: String,
    val totalJabas: Int,
    val totalKilosNetos: Double,
    val totalParihuelas: Int,
    val tarifaPorKilo: Double
) {
    val montoDestajo: Double
        get() = totalKilosNetos * tarifaPorKilo
}

/**
 * Generador CSV puro para el cierre diario con columnas de destajo por operador (AGV-014).
 */
object GeneradorCsvCierreDiario {

    const val ENCABEZADO_CSV =
        "fecha,operador,cuadrilla,jabas,kilos_netos,parihuelas,tarifa_kg,monto_destajo"

    /**
     * Genera el contenido CSV completo del cierre diario:
     * - Encabezado estándar.
     * - Una fila por operador con su destajo.
     * - Fila final de totales (`TOTAL`) sumando jabas, kilos netos, parihuelas y monto de destajo.
     */
    fun generarCsvCierreDiario(
        fechaCierre: String,
        filas: List<FilaDestajoOperador>
    ): String {
        val fechaLimpia = escaparCampoCsv(fechaCierre.trim())
        val lineas = mutableListOf(ENCABEZADO_CSV)

        var sumaJabas = 0
        var sumaKilos = 0.0
        var sumaParihuelas = 0
        var sumaMontoDestajo = 0.0

        for (fila in filas) {
            val monto = fila.montoDestajo
            sumaJabas += fila.totalJabas
            sumaKilos += fila.totalKilosNetos
            sumaParihuelas += fila.totalParihuelas
            sumaMontoDestajo += monto

            lineas.add(
                listOf(
                    fechaLimpia,
                    escaparCampoCsv(fila.operador.trim()),
                    escaparCampoCsv(fila.cuadrilla.trim()),
                    fila.totalJabas.toString(),
                    formatearDecimal(fila.totalKilosNetos),
                    fila.totalParihuelas.toString(),
                    formatearDecimal(fila.tarifaPorKilo),
                    formatearDecimal(monto)
                ).joinToString(",")
            )
        }

        lineas.add(
            listOf(
                fechaLimpia,
                "TOTAL",
                "",
                sumaJabas.toString(),
                formatearDecimal(sumaKilos),
                sumaParihuelas.toString(),
                "",
                formatearDecimal(sumaMontoDestajo)
            ).joinToString(",")
        )

        return lineas.joinToString("\n")
    }

    private fun formatearDecimal(valor: Double): String {
        return String.format(Locale.US, "%.2f", valor)
    }

    private fun escaparCampoCsv(valor: String): String {
        val requiereComillas = valor.contains(',') ||
            valor.contains('"') ||
            valor.contains('\n') ||
            valor.contains('\r')
        if (!requiereComillas) return valor
        return "\"${valor.replace("\"", "\"\"")}\""
    }
}
