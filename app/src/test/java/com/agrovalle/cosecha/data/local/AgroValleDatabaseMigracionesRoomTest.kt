package com.agrovalle.cosecha.data.local

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pruebas unitarias en JVM (Robolectric + Room MigrationTestHelper) para validar
 * las migraciones de Sprint 3 (6 -> 7 lote v2, 7 -> 8 lote v3 y cadena completa 1 -> 8)
 * contra los esquemas JSON exportados en `app/schemas`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AgroValleDatabaseMigracionesRoomTest {

    companion object {
        private const val NOMBRE_BD_PRUEBA = "agrovalle_migracion_jvm_test.db"
    }

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AgroValleDatabase::class.java
    )

    @Test
    fun migrar6A7_creaTablasDeDespachoEIndicesUnicos() {
        helper.createDatabase(NOMBRE_BD_PRUEBA, 6).use { db ->
            db.execSQL(
                """
                INSERT INTO parihuelas (id, codigo, estado, variedad, cuartel, clp, cuadrilla, conteo_jabas, pisos, hora_inicio, hora_sellado, motivo_sellado_anticipado)
                VALUES (1, 'PAR-M67-001', 'SELLADA', 'Biloxi', 'Cuartel 01', 'CLP-01', 'C-01', 120, 4, 1700000000000, 1700001000000, NULL)
                """.trimIndent()
            )
        }

        val dbMigrada = helper.runMigrationsAndValidate(
            NOMBRE_BD_PRUEBA,
            7,
            true,
            AgroValleDatabase.MIGRATION_6_7
        )

        dbMigrada.execSQL(
            """
            INSERT INTO despachos (id, placa_furgon, operador, estado, fecha_inicio, fecha_cierre, sincronizado)
            VALUES (1, 'FURGON-01', 'Capataz', 'EN_CARGA', 1700002000000, NULL, 0)
            """.trimIndent()
        )
        dbMigrada.execSQL(
            """
            INSERT INTO despacho_parihuelas (despacho_id, parihuela_id, codigo_parihuela, variedad, cuartel, conteo_jabas, estado_original, fecha_hora_carga)
            VALUES (1, 1, 'PAR-M67-001', 'Biloxi', 'Cuartel 01', 120, 'SELLADA', 1700002100000)
            """.trimIndent()
        )

        // Índice único en codigo_parihuela debe impedir duplicados
        try {
            dbMigrada.execSQL(
                """
                INSERT INTO despacho_parihuelas (despacho_id, parihuela_id, codigo_parihuela, variedad, cuartel, conteo_jabas, estado_original, fecha_hora_carga)
                VALUES (1, 1, 'PAR-M67-001', 'Biloxi', 'Cuartel 01', 120, 'SELLADA', 1700002200000)
                """.trimIndent()
            )
            fail("Debió fallar por índice único en despacho_parihuelas.codigo_parihuela")
        } catch (_: SQLiteConstraintException) {
            // Esperado
        }

        dbMigrada.execSQL(
            """
            INSERT INTO mediciones_termicas (despacho_id, placa_furgon, codigo_parihuela, operador, temp_punto_1, temp_punto_2, temp_punto_3, temp_promedio, fecha_hora_registro, sincronizado)
            VALUES (1, 'FURGON-01', 'PAR-M67-001', 'Capataz', 12.0, 13.0, 14.0, 13.0, 1700002300000, 0)
            """.trimIndent()
        )
        dbMigrada.execSQL(
            """
            INSERT INTO conformidades_despacho (despacho_id, placa_furgon, operador, conteo_parihuelas, temp_promedio, tipo_conformidad, motivo_excepcion, firma_responsable, fecha_hora_conformidad, sincronizado)
            VALUES (1, 'FURGON-01', 'Capataz', 1, 13.0, 'CONFORME_NORMAL', NULL, 'Carlos Mendoza', 1700002400000, 0)
            """.trimIndent()
        )
        dbMigrada.execSQL(
            """
            INSERT INTO guias_despacho (despacho_id, numero_guia, numero_precinto, placa_furgon, operador, conteo_parihuelas, temp_promedio, tipo_conformidad, motivo_excepcion, firma_responsable, fecha_hora_emision, sincronizado)
            VALUES (1, 'GR-AV-20261210-0001', 'PREC-01', 'FURGON-01', 'Capataz', 1, 13.0, 'CONFORME_NORMAL', NULL, 'Carlos Mendoza', 1700002500000, 0)
            """.trimIndent()
        )

        // Índice único en numero_guia debe impedir duplicados
        try {
            dbMigrada.execSQL(
                """
                INSERT INTO guias_despacho (despacho_id, numero_guia, numero_precinto, placa_furgon, operador, conteo_parihuelas, temp_promedio, tipo_conformidad, motivo_excepcion, firma_responsable, fecha_hora_emision, sincronizado)
                VALUES (1, 'GR-AV-20261210-0001', 'PREC-02', 'FURGON-01', 'Capataz', 1, 13.0, 'CONFORME_NORMAL', NULL, 'Carlos Mendoza', 1700002600000, 0)
                """.trimIndent()
            )
            fail("Debió fallar por índice único en guias_despacho.numero_guia")
        } catch (_: SQLiteConstraintException) {
            // Esperado
        }

        dbMigrada.close()
    }

    @Test
    fun migrar7A8_creaTablasDeSincronizacionYCierreDiario() {
        helper.createDatabase(NOMBRE_BD_PRUEBA, 7).use { db ->
            db.execSQL(
                """
                INSERT INTO despachos (id, placa_furgon, operador, estado, fecha_inicio, fecha_cierre, sincronizado)
                VALUES (1, 'FURGON-02', 'Capataz', 'EMITIDO', 1700002000000, 1700003000000, 0)
                """.trimIndent()
            )
        }

        val dbMigrada = helper.runMigrationsAndValidate(
            NOMBRE_BD_PRUEBA,
            8,
            true,
            AgroValleDatabase.MIGRATION_7_8
        )

        dbMigrada.execSQL(
            """
            INSERT INTO cola_sincronizacion (id, tipo_entidad, entidad_id, referencia_legible, payload_json, estado, intentos, ultimo_error, fecha_creacion, fecha_actualizacion)
            VALUES (1, 'GUIA_DESPACHO', 1, 'GR-AV-0001', '{}', 'PENDIENTE', 0, NULL, 1700003100000, 1700003100000)
            """.trimIndent()
        )
        dbMigrada.execSQL(
            """
            INSERT INTO log_sincronizacion (cola_id, codigo_http, resultado, detalle, fecha_intento)
            VALUES (1, 200, 'EXITO', 'OK', 1700003200000)
            """.trimIndent()
        )
        dbMigrada.execSQL(
            """
            INSERT INTO cierres_diarios (id, fecha_cierre, fundo, jornada, operador_cierre, total_jabas, total_kilos_netos, total_parihuelas, total_monto_destajo, fecha_hora_generacion, sincronizado)
            VALUES (1, '2026-12-10', 'Fundo Principal Virú', 'Mañana', 'Capataz', 100, 300.5, 2, 450.75, 1700004000000, 0)
            """.trimIndent()
        )
        dbMigrada.execSQL(
            """
            INSERT INTO cierre_destajo_operador (cierre_diario_id, operador, cuadrilla, total_jabas, total_kilos_netos, total_parihuelas, tarifa_kg, monto_destajo)
            VALUES (1, 'Juan Perez', 'C-01', 100, 300.5, 2, 1.5, 450.75)
            """.trimIndent()
        )

        dbMigrada.query("SELECT operador, monto_destajo FROM cierre_destajo_operador WHERE cierre_diario_id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Juan Perez", cursor.getString(0))
            assertEquals(450.75, cursor.getDouble(1), 0.001)
        }
        dbMigrada.close()
    }

    @Test
    fun migrar8A9_agregaFirmaBase64EnConformidadYGuia() {
        helper.createDatabase(NOMBRE_BD_PRUEBA, 8).use { db ->
            db.execSQL(
                """
                INSERT INTO despachos (id, placa_furgon, operador, estado, fecha_inicio, fecha_cierre, sincronizado)
                VALUES (1, 'FURGON-09', 'Capataz', 'EMITIDO', 1700002000000, 1700003000000, 0)
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO conformidades_despacho (id, despacho_id, placa_furgon, operador, conteo_parihuelas, temp_promedio, tipo_conformidad, motivo_excepcion, firma_responsable, fecha_hora_conformidad, sincronizado)
                VALUES (1, 1, 'FURGON-09', 'Capataz', 2, 13.0, 'CONFORME_NORMAL', NULL, 'Carlos Mendoza', 1700002400000, 0)
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO guias_despacho (id, despacho_id, numero_guia, numero_precinto, placa_furgon, operador, conteo_parihuelas, temp_promedio, tipo_conformidad, motivo_excepcion, firma_responsable, fecha_hora_emision, sincronizado)
                VALUES (1, 1, 'GR-AV-20261210-0009', 'PREC-09', 'FURGON-09', 'Capataz', 2, 13.0, 'CONFORME_NORMAL', NULL, 'Carlos Mendoza', 1700002500000, 0)
                """.trimIndent()
            )
        }

        val dbMigrada = helper.runMigrationsAndValidate(
            NOMBRE_BD_PRUEBA,
            9,
            true,
            AgroValleDatabase.MIGRATION_8_9
        )

        dbMigrada.execSQL("UPDATE conformidades_despacho SET firma_base64 = 'ZmlybWEtY29uZm9ybWlkYWQ=' WHERE id = 1")
        dbMigrada.execSQL("UPDATE guias_despacho SET firma_base64 = 'ZmlybWEtZ3VpYQ==' WHERE id = 1")

        dbMigrada.query("SELECT firma_base64 FROM conformidades_despacho WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("ZmlybWEtY29uZm9ybWlkYWQ=", cursor.getString(0))
        }
        dbMigrada.query("SELECT firma_base64 FROM guias_despacho WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("ZmlybWEtZ3VpYQ==", cursor.getString(0))
        }
        dbMigrada.close()
    }

    @Test
    fun migrarCadenaCompleta1A9_conservaParihuelasPrevias() {
        helper.createDatabase(NOMBRE_BD_PRUEBA, 1).use { db ->
            db.execSQL(
                """
                INSERT INTO parihuelas (id, codigo, estado, variedad, cuartel, conteo_jabas, pisos, hora_inicio, hora_sellado, motivo_sellado_anticipado)
                VALUES (1, 'PAR-CADENA-01', 'SELLADA', 'Biloxi', 'Cuartel 01', 120, 4, 1700000000000, 1700001000000, NULL)
                """.trimIndent()
            )
        }

        val bd = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AgroValleDatabase::class.java,
            NOMBRE_BD_PRUEBA
        )
            .addMigrations(
                AgroValleDatabase.MIGRATION_1_2,
                AgroValleDatabase.MIGRATION_2_3,
                AgroValleDatabase.MIGRATION_3_4,
                AgroValleDatabase.MIGRATION_4_5,
                AgroValleDatabase.MIGRATION_5_6,
                AgroValleDatabase.MIGRATION_6_7,
                AgroValleDatabase.MIGRATION_7_8,
                AgroValleDatabase.MIGRATION_8_9,
                AgroValleDatabase.MIGRATION_9_10
            )
            .allowMainThreadQueries()
            .build()

        bd.openHelper.writableDatabase.query("SELECT codigo, estado FROM parihuelas WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("PAR-CADENA-01", cursor.getString(0))
            assertEquals("SELLADA", cursor.getString(1))
        }
        bd.close()
    }
}
