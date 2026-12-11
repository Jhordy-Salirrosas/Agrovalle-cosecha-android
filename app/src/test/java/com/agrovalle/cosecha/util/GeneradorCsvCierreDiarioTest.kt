package com.agrovalle.cosecha.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeneradorCsvCierreDiarioTest {

    @Test
    fun encabezadoCoincideConColumnasDeDestajoPorOperador() {
        val csv = GeneradorCsvCierreDiario.generarCsvCierreDiario(
            fechaCierre = "2026-12-10",
            filas = emptyList()
        )
        val lineas = csv.lines()

        assertEquals(
            "fecha,operador,cuadrilla,jabas,kilos_netos,parihuelas,tarifa_kg,monto_destajo",
            lineas.first()
        )
    }

    @Test
    fun generaFilasYCalculaTotalesDeDestajoCorrectamente() {
        val filas = listOf(
            FilaDestajoOperador(
                operador = "Juan Perez",
                cuadrilla = "C-01",
                totalJabas = 40,
                totalKilosNetos = 120.5,
                totalParihuelas = 1,
                tarifaPorKilo = 1.50
            ),
            FilaDestajoOperador(
                operador = "Maria Lopez",
                cuadrilla = "C-02",
                totalJabas = 60,
                totalKilosNetos = 180.0,
                totalParihuelas = 2,
                tarifaPorKilo = 1.50
            )
        )

        val csv = GeneradorCsvCierreDiario.generarCsvCierreDiario(
            fechaCierre = "2026-12-10",
            filas = filas
        )
        val lineas = csv.lines()

        assertEquals(4, lineas.size)
        assertEquals(GeneradorCsvCierreDiario.ENCABEZADO_CSV, lineas[0])
        assertEquals("2026-12-10,Juan Perez,C-01,40,120.50,1,1.50,180.75", lineas[1])
        assertEquals("2026-12-10,Maria Lopez,C-02,60,180.00,2,1.50,270.00", lineas[2])
        assertEquals("2026-12-10,TOTAL,,100,300.50,3,,450.75", lineas[3])
    }

    @Test
    fun casoVacioMantieneEncabezadoYFilaDeTotalesEnCero() {
        val csv = GeneradorCsvCierreDiario.generarCsvCierreDiario(
            fechaCierre = "2026-12-10",
            filas = emptyList()
        )
        val lineas = csv.lines()

        assertEquals(2, lineas.size)
        assertEquals(GeneradorCsvCierreDiario.ENCABEZADO_CSV, lineas[0])
        assertEquals("2026-12-10,TOTAL,,0,0.00,0,,0.00", lineas[1])
    }

    @Test
    fun escapaCorrectamenteComasYComillasEnCamposDeTexto() {
        val filas = listOf(
            FilaDestajoOperador(
                operador = "Perez, \"El Capataz\" Juan",
                cuadrilla = "Cuadrilla, Norte",
                totalJabas = 10,
                totalKilosNetos = 30.0,
                totalParihuelas = 1,
                tarifaPorKilo = 2.0
            )
        )

        val csv = GeneradorCsvCierreDiario.generarCsvCierreDiario(
            fechaCierre = "2026-12-10",
            filas = filas
        )
        val filaDatos = csv.lines()[1]

        assertTrue(filaDatos.contains("\"Perez, \"\"El Capataz\"\" Juan\""))
        assertTrue(filaDatos.contains("\"Cuadrilla, Norte\""))
    }
}
