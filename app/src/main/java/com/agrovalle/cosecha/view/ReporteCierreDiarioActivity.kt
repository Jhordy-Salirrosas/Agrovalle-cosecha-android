package com.agrovalle.cosecha.view

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.agrovalle.cosecha.R
import com.agrovalle.cosecha.data.repository.CierreDiarioRepositorioLocal
import com.agrovalle.cosecha.databinding.ActivityReporteCierreDiarioBinding
import com.agrovalle.cosecha.util.FeedbackUtil
import com.agrovalle.cosecha.viewmodel.EstadoReporteCierreUi
import com.agrovalle.cosecha.viewmodel.ReporteCierreDiarioViewModel
import com.agrovalle.cosecha.viewmodel.ReporteCierreDiarioViewModelFactory
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/**
 * Pantalla de Reporte de Cierre Diario con exportación CSV (AGV-014).
 *
 * Sigue el patrón del curso (S09-S13):
 * - Intent explícito mediante [newIntent] con extras `EXTRA_...` (S13).
 * - ViewBinding con `binding.<vista>`.
 * - Toolbar con menú (`onCreateOptionsMenu` / `onOptionsItemSelected`, S12).
 * - RecyclerView con [DestajoOperadorAdapter] (S09).
 * - Confirmación con [ConfirmarDespachoDialogFragment] y `setFragmentResultListener` (S11).
 * - Exportación/compartición del CSV con Intent implícito `ACTION_SEND` + `createChooser` (S13).
 */
class ReporteCierreDiarioActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReporteCierreDiarioBinding

    private val reporteViewModel: ReporteCierreDiarioViewModel by viewModels {
        ReporteCierreDiarioViewModelFactory(
            owner = this,
            repositorio = CierreDiarioRepositorioLocal()
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReporteCierreDiarioBinding.inflate(layoutInflater)
        setContentView(binding.root)

        configurarToolbar()
        configurarLista()
        configurarExtrasIniciales()
        configurarEventos()
        configurarResultadoDialogo()
        observarEstadoReporte()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_reporte_cierre_diario, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            R.id.accion_actualizar_reporte -> {
                reporteViewModel.cargarReporteDiario()
                true
            }
            R.id.accion_guardar_cierre -> {
                mostrarDialogoGuardarCierre()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun configurarToolbar() {
        setSupportActionBar(binding.toolbarReporteCierre)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    private fun configurarLista() {
        binding.destajoOperadoresRecyclerView.layoutManager = LinearLayoutManager(this)
    }

    private fun configurarExtrasIniciales() {
        val operador = intent.getStringExtra(EXTRA_OPERADOR).orEmpty()
        val jornada = intent.getStringExtra(EXTRA_JORNADA).orEmpty()
        val fundo = intent.getStringExtra(EXTRA_FUNDO).orEmpty()
        reporteViewModel.configurarContexto(operador, jornada, fundo)
        reporteViewModel.cargarReporteDiario()
    }

    private fun configurarEventos() {
        binding.apply {
            etTarifaKg.doOnTextChanged { texto, _, _, _ ->
                reporteViewModel.actualizarTarifaPorKilo(texto?.toString().orEmpty())
            }

            btnExportarCsv.setOnClickListener {
                val csv = reporteViewModel.obtenerCsvParaExportar()
                val fecha = reporteViewModel.estadoReporte.value.fechaCierre
                compartirCsvCierre(fecha, csv)
            }

            btnGuardarCierreDiario.setOnClickListener {
                mostrarDialogoGuardarCierre()
            }
        }
    }

    private fun configurarResultadoDialogo() {
        supportFragmentManager.setFragmentResultListener(
            ConfirmarDespachoDialogFragment.CLAVE_SOLICITUD_CONFIRMACION,
            this
        ) { _, bundle ->
            val confirmado = bundle.getBoolean(ConfirmarDespachoDialogFragment.CLAVE_CONFIRMADO, false)
            val tipoAccion = bundle.getString(ConfirmarDespachoDialogFragment.CLAVE_TIPO_ACCION).orEmpty()
            if (confirmado && tipoAccion == ConfirmarDespachoDialogFragment.ACCION_GUARDAR_CIERRE_DIARIO) {
                reporteViewModel.guardarCierreEnBd()
                FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = false)
                Toast.makeText(
                    this,
                    "Cierre diario guardado y encolado para sincronización.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun observarEstadoReporte() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                reporteViewModel.estadoReporte.collect { estado ->
                    actualizarUI(estado)
                }
            }
        }
    }

    private fun actualizarUI(estado: EstadoReporteCierreUi) {
        binding.apply {
            val encabezado = listOf("Cierre ${estado.fechaCierre}", estado.jornada, estado.fundo)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
            tvFechaYCierreContexto.text = encabezado

            tvTotalesCierreResumen.text =
                "Jabas: ${estado.totalJabas} • " +
                    "Kilos: ${String.format(Locale.US, "%.2f", estado.totalKilosNetos)} kg • " +
                    "Parihuelas: ${estado.totalParihuelas} • " +
                    "Destajo: S/ ${String.format(Locale.US, "%.2f", estado.totalMontoDestajo)}"

            tvResumenVariedadCuartel.text = if (estado.resumenVariedadCuartel.isEmpty()) {
                getString(R.string.reporte_sin_variedades)
            } else {
                estado.resumenVariedadCuartel.joinToString(" | ") { item ->
                    "${item.cuartel} (${item.variedad}): ${item.totalJabas} j / " +
                        "${String.format(Locale.US, "%.1f", item.totalKilosNetos)} kg"
                }
            }

            tvMensajeEstadoReporte.text = estado.mensajeEstado

            val hayFilas = estado.filasDestajo.isNotEmpty()
            tvSinDestajoOperadores.visibility = if (hayFilas) View.GONE else View.VISIBLE
            destajoOperadoresRecyclerView.visibility = if (hayFilas) View.VISIBLE else View.GONE
            destajoOperadoresRecyclerView.adapter = DestajoOperadorAdapter(estado.filasDestajo)
        }
    }

    private fun mostrarDialogoGuardarCierre() {
        val estado = reporteViewModel.estadoReporte.value
        val dialogo = ConfirmarDespachoDialogFragment.nuevaInstancia(
            titulo = "Guardar cierre diario",
            mensaje = "¿Desea guardar el cierre del ${estado.fechaCierre} " +
                "(${estado.totalJabas} jabas, ${String.format(Locale.US, "%.2f", estado.totalKilosNetos)} kg) " +
                "y encolarlo para sincronización?",
            textoConfirmar = "Guardar",
            tipoAccion = ConfirmarDespachoDialogFragment.ACCION_GUARDAR_CIERRE_DIARIO
        )
        dialogo.show(supportFragmentManager, ConfirmarDespachoDialogFragment.TAG)
    }

    /**
     * Exporta el CSV del cierre diario como archivo real (AGV-014 escenario 3):
     *   1. Guarda el contenido en un archivo `.csv` dentro de `cacheDir/cierres/`.
     *   2. Obtiene un `content://` URI firmado con [FileProvider].
     *   3. Envía el archivo con `Intent.ACTION_SEND` + `EXTRA_STREAM` y `type = "text/csv"`,
     *      otorgando permiso temporal de lectura.
     */
    private fun compartirCsvCierre(fechaCierre: String, contenidoCsv: String) {
        FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = false)
        val archivoCsv = try {
            guardarCsvEnCache(fechaCierre, contenidoCsv)
        } catch (error: Exception) {
            Toast.makeText(
                this,
                "No se pudo guardar el archivo CSV: ${error.message}",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val uri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            archivoCsv
        )

        val intentReporte = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "Cierre diario AgroValle $fechaCierre (CSV)")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val intentSelector = Intent.createChooser(
            intentReporte,
            getString(R.string.reporte_exportar_csv)
        ).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Toast.makeText(
            this,
            "CSV guardado en ${archivoCsv.name}",
            Toast.LENGTH_SHORT
        ).show()
        startActivity(intentSelector)
    }

    private fun guardarCsvEnCache(fechaCierre: String, contenidoCsv: String): File {
        val carpeta = File(cacheDir, "cierres").apply { if (!exists()) mkdirs() }
        val fechaSegura = fechaCierre.replace(Regex("[^0-9A-Za-z_-]"), "_")
        val nombreArchivo = "cierre_diario_$fechaSegura.csv"
        val archivo = File(carpeta, nombreArchivo)
        archivo.writeText(contenidoCsv, Charsets.UTF_8)
        return archivo
    }

    companion object {
        const val EXTRA_OPERADOR = "com.agrovalle.cosecha.EXTRA_REPORTE_OPERADOR"
        const val EXTRA_JORNADA = "com.agrovalle.cosecha.EXTRA_REPORTE_JORNADA"
        const val EXTRA_FUNDO = "com.agrovalle.cosecha.EXTRA_REPORTE_FUNDO"

        fun newIntent(
            context: Context,
            operador: String = "",
            jornada: String = "",
            fundo: String = ""
        ): Intent {
            return Intent(context, ReporteCierreDiarioActivity::class.java).apply {
                putExtra(EXTRA_OPERADOR, operador)
                putExtra(EXTRA_JORNADA, jornada)
                putExtra(EXTRA_FUNDO, fundo)
            }
        }
    }
}
