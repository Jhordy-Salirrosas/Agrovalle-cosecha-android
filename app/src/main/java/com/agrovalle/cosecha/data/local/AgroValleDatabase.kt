package com.agrovalle.cosecha.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.agrovalle.cosecha.data.local.converter.Converters
import com.agrovalle.cosecha.data.local.dao.BitacoraDao
import com.agrovalle.cosecha.data.local.dao.CierreDiarioDao
import com.agrovalle.cosecha.data.local.dao.ConformidadDespachoDao
import com.agrovalle.cosecha.data.local.dao.ControlTermicoDao
import com.agrovalle.cosecha.data.local.dao.DespachoDao
import com.agrovalle.cosecha.data.local.dao.GuiaDespachoDao
import com.agrovalle.cosecha.data.local.dao.IncidenciaDao
import com.agrovalle.cosecha.data.local.dao.ParihuelaDao
import com.agrovalle.cosecha.data.local.dao.PesajeDao
import com.agrovalle.cosecha.data.local.dao.ReasignacionDao
import com.agrovalle.cosecha.data.local.dao.SincronizacionDao
import com.agrovalle.cosecha.data.local.entity.BitacoraEntity
import com.agrovalle.cosecha.data.local.entity.CierreDestajoOperadorEntity
import com.agrovalle.cosecha.data.local.entity.CierreDiarioEntity
import com.agrovalle.cosecha.data.local.entity.ColaSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.ConformidadDespachoEntity
import com.agrovalle.cosecha.data.local.entity.DespachoEntity
import com.agrovalle.cosecha.data.local.entity.DespachoParihuelaEntity
import com.agrovalle.cosecha.data.local.entity.GuiaDespachoEntity
import com.agrovalle.cosecha.data.local.entity.IncidenciaEntity
import com.agrovalle.cosecha.data.local.entity.LogSincronizacionEntity
import com.agrovalle.cosecha.data.local.entity.MedicionTermicaEntity
import com.agrovalle.cosecha.data.local.entity.ParihuelaEntity
import com.agrovalle.cosecha.data.local.entity.PesajeEntity
import com.agrovalle.cosecha.data.local.entity.ReasignacionEntity
import com.agrovalle.cosecha.data.repository.ConformidadDespachoRepositorioRoom
import com.agrovalle.cosecha.data.repository.ControlTermicoRepositorioRoom
import com.agrovalle.cosecha.data.repository.DespachoRepositorioRoom
import com.agrovalle.cosecha.data.repository.EmitirGuiaRepositorioRoom
import com.agrovalle.cosecha.data.repository.ParihuelaRepository
import com.agrovalle.cosecha.data.repository.SincronizacionRepositorioRoom
import com.agrovalle.cosecha.data.repository.TransaccionRunner

/**
 * Base de datos Room de AgroValle Cosecha (Sprint 2 y Sprint 3).
 */
@Database(
    entities = [
        ParihuelaEntity::class,
        IncidenciaEntity::class,
        BitacoraEntity::class,
        PesajeEntity::class,
        ReasignacionEntity::class,
        DespachoEntity::class,
        DespachoParihuelaEntity::class,
        MedicionTermicaEntity::class,
        ConformidadDespachoEntity::class,
        GuiaDespachoEntity::class,
        ColaSincronizacionEntity::class,
        LogSincronizacionEntity::class,
        CierreDiarioEntity::class,
        CierreDestajoOperadorEntity::class
    ],
    version = 10,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AgroValleDatabase : RoomDatabase() {

    abstract fun parihuelaDao(): ParihuelaDao
    abstract fun incidenciaDao(): IncidenciaDao
    abstract fun bitacoraDao(): BitacoraDao
    abstract fun pesajeDao(): PesajeDao
    abstract fun reasignacionDao(): ReasignacionDao
    abstract fun despachoDao(): DespachoDao
    abstract fun controlTermicoDao(): ControlTermicoDao
    abstract fun conformidadDespachoDao(): ConformidadDespachoDao
    abstract fun guiaDespachoDao(): GuiaDespachoDao
    abstract fun sincronizacionDao(): SincronizacionDao
    abstract fun cierreDiarioDao(): CierreDiarioDao

    fun crearParihuelaRepository(): ParihuelaRepository {
        return ParihuelaRepository(
            parihuelaDao = parihuelaDao(),
            bitacoraDao = bitacoraDao(),
            incidenciaDao = incidenciaDao(),
            pesajeDao = pesajeDao(),
            reasignacionDao = reasignacionDao(),
            transaccionRunner = object : TransaccionRunner {
                override suspend fun <T> ejecutar(bloque: suspend () -> T): T {
                    return withTransaction { bloque() }
                }
            }
        )
    }

    fun crearDespachoRepositorio(): DespachoRepositorioRoom {
        return DespachoRepositorioRoom(
            parihuelaDao = parihuelaDao(),
            despachoDao = despachoDao(),
            bitacoraDao = bitacoraDao()
        )
    }

    fun crearControlTermicoRepositorio(): ControlTermicoRepositorioRoom {
        return ControlTermicoRepositorioRoom(
            controlTermicoDao = controlTermicoDao(),
            despachoDao = despachoDao(),
            sincronizacionDao = sincronizacionDao()
        )
    }

    fun crearConformidadDespachoRepositorio(): ConformidadDespachoRepositorioRoom {
        return ConformidadDespachoRepositorioRoom(
            conformidadDao = conformidadDespachoDao(),
            despachoDao = despachoDao(),
            sincronizacionDao = sincronizacionDao()
        )
    }

    fun crearEmitirGuiaRepositorio(): EmitirGuiaRepositorioRoom {
        return EmitirGuiaRepositorioRoom(
            guiaDao = guiaDespachoDao(),
            controlTermicoDao = controlTermicoDao(),
            conformidadDao = conformidadDespachoDao(),
            despachoDao = despachoDao(),
            sincronizacionDao = sincronizacionDao()
        )
    }

    fun crearSincronizacionRepositorio(
        clienteSincronizacion: com.agrovalle.cosecha.data.remote.ClienteSincronizacion =
            com.agrovalle.cosecha.data.remote.ClienteSincronizacionHttp(),
        endpointUrl: String = com.agrovalle.cosecha.data.remote.ConfiguracionSincronizacion.ENDPOINT_POR_DEFECTO,
        tokenJwt: String? = null
    ): SincronizacionRepositorioRoom {
        return SincronizacionRepositorioRoom(
            sincronizacionDao = sincronizacionDao(),
            clienteSincronizacion = clienteSincronizacion,
            endpointUrl = endpointUrl,
            tokenJwt = tokenJwt
        )
    }

    fun crearCierreDiarioRepositorio(): com.agrovalle.cosecha.data.repository.CierreDiarioRepositorioRoom {
        return com.agrovalle.cosecha.data.repository.CierreDiarioRepositorioRoom(
            cierreDiarioDao = cierreDiarioDao(),
            sincronizacionDao = sincronizacionDao()
        )
    }

    companion object {
        private const val DATABASE_NAME = "agrovalle_cosecha.db"

        @Volatile
        private var instance: AgroValleDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pesajes` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `parihuela_id` INTEGER NOT NULL,
                        `jornalero` TEXT NOT NULL,
                        `cantidad_jabas` INTEGER NOT NULL,
                        `fecha_hora` INTEGER NOT NULL,
                        FOREIGN KEY(`parihuela_id`) REFERENCES `parihuelas`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pesajes_parihuela_id` ON `pesajes` (`parihuela_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pesajes_jornalero` ON `pesajes` (`jornalero`)"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `parihuelas_temp` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `codigo` TEXT NOT NULL,
                        `estado` TEXT NOT NULL,
                        `variedad` TEXT NOT NULL,
                        `cuartel` TEXT NOT NULL,
                        `conteo_jabas` INTEGER NOT NULL,
                        `pisos` INTEGER NOT NULL,
                        `hora_inicio` INTEGER,
                        `hora_sellado` INTEGER,
                        `motivo_sellado_anticipado` TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `parihuelas_temp` (`id`, `codigo`, `estado`, `variedad`, `cuartel`, `conteo_jabas`, `pisos`, `hora_inicio`, `hora_sellado`, `motivo_sellado_anticipado`)
                    SELECT `id`, `codigo`, `estado`, `variedad`, `cuartel`, `conteo_jabas`, `pisos`, `hora_inicio`, `hora_sellado`, `motivo_sellado_anticipado`
                    FROM `parihuelas`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `parihuelas`")
                db.execSQL("ALTER TABLE `parihuelas_temp` RENAME TO `parihuelas`")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_parihuelas_codigo` ON `parihuelas` (`codigo`)"
                )

                db.execSQL(
                    "ALTER TABLE `incidencias` ADD COLUMN `estado` TEXT NOT NULL DEFAULT 'PENDIENTE'"
                )
                db.execSQL(
                    "ALTER TABLE `incidencias` ADD COLUMN `accion_tomada` TEXT"
                )
                db.execSQL(
                    "ALTER TABLE `incidencias` ADD COLUMN `hora_revision` INTEGER"
                )
                db.execSQL(
                    "ALTER TABLE `incidencias` ADD COLUMN `responsable` TEXT"
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reasignaciones` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `jornalero` TEXT NOT NULL,
                        `cuartel_origen` TEXT NOT NULL,
                        `cuartel_destino` TEXT NOT NULL,
                        `motivo` TEXT NOT NULL,
                        `hora` INTEGER NOT NULL,
                        `sincronizado` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reasignaciones_jornalero` ON `reasignaciones` (`jornalero`)"
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `pesajes` ADD COLUMN `peso_kg` REAL NOT NULL DEFAULT 0.0"
                )
            }
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `parihuelas` ADD COLUMN `clp` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE `parihuelas` ADD COLUMN `cuadrilla` TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        /**
         * Migración de Sprint 3 (lote v2): tablas de despacho, carga de parihuelas,
         * control térmico en 3 puntos, conformidad y guía electrónica con precinto.
         */
        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `despachos` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `placa_furgon` TEXT NOT NULL,
                        `operador` TEXT NOT NULL,
                        `estado` TEXT NOT NULL,
                        `fecha_inicio` INTEGER NOT NULL,
                        `fecha_cierre` INTEGER,
                        `sincronizado` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_despachos_placa_furgon` ON `despachos` (`placa_furgon`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `despacho_parihuelas` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `despacho_id` INTEGER NOT NULL,
                        `parihuela_id` INTEGER NOT NULL,
                        `codigo_parihuela` TEXT NOT NULL,
                        `variedad` TEXT NOT NULL,
                        `cuartel` TEXT NOT NULL,
                        `conteo_jabas` INTEGER NOT NULL,
                        `estado_original` TEXT NOT NULL,
                        `fecha_hora_carga` INTEGER NOT NULL,
                        FOREIGN KEY(`despacho_id`) REFERENCES `despachos`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`parihuela_id`) REFERENCES `parihuelas`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_despacho_parihuelas_despacho_id` ON `despacho_parihuelas` (`despacho_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_despacho_parihuelas_parihuela_id` ON `despacho_parihuelas` (`parihuela_id`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_despacho_parihuelas_codigo_parihuela` ON `despacho_parihuelas` (`codigo_parihuela`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mediciones_termicas` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `despacho_id` INTEGER,
                        `placa_furgon` TEXT NOT NULL,
                        `codigo_parihuela` TEXT NOT NULL,
                        `operador` TEXT NOT NULL,
                        `temp_punto_1` REAL NOT NULL,
                        `temp_punto_2` REAL NOT NULL,
                        `temp_punto_3` REAL NOT NULL,
                        `temp_promedio` REAL NOT NULL,
                        `fecha_hora_registro` INTEGER NOT NULL,
                        `sincronizado` INTEGER NOT NULL,
                        FOREIGN KEY(`despacho_id`) REFERENCES `despachos`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mediciones_termicas_despacho_id` ON `mediciones_termicas` (`despacho_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mediciones_termicas_placa_furgon` ON `mediciones_termicas` (`placa_furgon`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `conformidades_despacho` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `despacho_id` INTEGER,
                        `placa_furgon` TEXT NOT NULL,
                        `operador` TEXT NOT NULL,
                        `conteo_parihuelas` INTEGER NOT NULL,
                        `temp_promedio` REAL,
                        `tipo_conformidad` TEXT NOT NULL,
                        `motivo_excepcion` TEXT,
                        `firma_responsable` TEXT NOT NULL,
                        `fecha_hora_conformidad` INTEGER NOT NULL,
                        `sincronizado` INTEGER NOT NULL,
                        FOREIGN KEY(`despacho_id`) REFERENCES `despachos`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_conformidades_despacho_despacho_id` ON `conformidades_despacho` (`despacho_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_conformidades_despacho_placa_furgon` ON `conformidades_despacho` (`placa_furgon`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `guias_despacho` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `despacho_id` INTEGER,
                        `numero_guia` TEXT NOT NULL,
                        `numero_precinto` TEXT NOT NULL,
                        `placa_furgon` TEXT NOT NULL,
                        `operador` TEXT NOT NULL,
                        `conteo_parihuelas` INTEGER NOT NULL,
                        `temp_promedio` REAL NOT NULL,
                        `tipo_conformidad` TEXT NOT NULL,
                        `motivo_excepcion` TEXT,
                        `firma_responsable` TEXT NOT NULL,
                        `fecha_hora_emision` INTEGER NOT NULL,
                        `sincronizado` INTEGER NOT NULL,
                        FOREIGN KEY(`despacho_id`) REFERENCES `despachos`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_guias_despacho_despacho_id` ON `guias_despacho` (`despacho_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_guias_despacho_placa_furgon` ON `guias_despacho` (`placa_furgon`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_guias_despacho_numero_guia` ON `guias_despacho` (`numero_guia`)"
                )
            }
        }

        /**
         * Migración de Sprint 3 (lote v3): tablas de sincronización (cola y log)
         * y cierre diario con detalle de destajo por operador.
         */
        val MIGRATION_7_8: Migration = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cola_sincronizacion` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `tipo_entidad` TEXT NOT NULL,
                        `entidad_id` INTEGER NOT NULL,
                        `referencia_legible` TEXT NOT NULL,
                        `payload_json` TEXT NOT NULL,
                        `estado` TEXT NOT NULL,
                        `intentos` INTEGER NOT NULL,
                        `ultimo_error` TEXT,
                        `fecha_creacion` INTEGER NOT NULL,
                        `fecha_actualizacion` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cola_sincronizacion_estado` ON `cola_sincronizacion` (`estado`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cola_sincronizacion_tipo_entidad_entidad_id` ON `cola_sincronizacion` (`tipo_entidad`, `entidad_id`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `log_sincronizacion` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `cola_id` INTEGER NOT NULL,
                        `codigo_http` INTEGER NOT NULL,
                        `resultado` TEXT NOT NULL,
                        `detalle` TEXT NOT NULL,
                        `fecha_intento` INTEGER NOT NULL,
                        FOREIGN KEY(`cola_id`) REFERENCES `cola_sincronizacion`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_log_sincronizacion_cola_id` ON `log_sincronizacion` (`cola_id`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cierres_diarios` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `fecha_cierre` TEXT NOT NULL,
                        `fundo` TEXT NOT NULL,
                        `jornada` TEXT NOT NULL,
                        `operador_cierre` TEXT NOT NULL,
                        `total_jabas` INTEGER NOT NULL,
                        `total_kilos_netos` REAL NOT NULL,
                        `total_parihuelas` INTEGER NOT NULL,
                        `total_monto_destajo` REAL NOT NULL,
                        `fecha_hora_generacion` INTEGER NOT NULL,
                        `sincronizado` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_cierres_diarios_fecha_cierre` ON `cierres_diarios` (`fecha_cierre`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cierre_destajo_operador` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `cierre_diario_id` INTEGER NOT NULL,
                        `operador` TEXT NOT NULL,
                        `cuadrilla` TEXT NOT NULL,
                        `total_jabas` INTEGER NOT NULL,
                        `total_kilos_netos` REAL NOT NULL,
                        `total_parihuelas` INTEGER NOT NULL,
                        `tarifa_kg` REAL NOT NULL,
                        `monto_destajo` REAL NOT NULL,
                        FOREIGN KEY(`cierre_diario_id`) REFERENCES `cierres_diarios`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cierre_destajo_operador_cierre_diario_id` ON `cierre_destajo_operador` (`cierre_diario_id`)"
                )
            }
        }

        /**
         * Migración 8 -> 9: agrega columna `firma_base64` (PNG Base64 del Canvas)
         * en `conformidades_despacho` y `guias_despacho`.
         */
        val MIGRATION_8_9: Migration = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `conformidades_despacho` ADD COLUMN `firma_base64` TEXT"
                )
                db.execSQL(
                    "ALTER TABLE `guias_despacho` ADD COLUMN `firma_base64` TEXT"
                )
            }
        }

        /**
         * Migración 9 -> 10 (auditoría Sprint 3): agrega el umbral térmico crítico
         * de 28 °C (AGV-011 escenario 2) a `mediciones_termicas`:
         *  - `temp_maxima_c`: máximo de los 3 puntos para comparación rápida.
         *  - `alerta_termica`: `1` cuando `temp_maxima_c >= 28.0` (alerta crítica).
         *  - `observacion`: motivo/texto obligatorio cuando se activa la alerta.
         */
        val MIGRATION_9_10: Migration = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `mediciones_termicas` ADD COLUMN `temp_maxima_c` REAL NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `mediciones_termicas` ADD COLUMN `alerta_termica` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `mediciones_termicas` ADD COLUMN `observacion` TEXT"
                )
            }
        }

        fun inicializar(context: Context) {
            getInstance(context)
        }

        fun obtenerInstanciaInicializada(): AgroValleDatabase {
            return instance ?: throw IllegalStateException(
                "Debe inicializar AgroValleDatabase desde AgroValleApp"
            )
        }

        fun getInstance(context: Context): AgroValleDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AgroValleDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10
                    )
                    .build()
                    .also { instance = it }
            }
        }
    }
}
