package com.agrovalle.cosecha.view

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.agrovalle.cosecha.R
import com.agrovalle.cosecha.data.repository.SincronizacionRepositorioMemoria
import com.agrovalle.cosecha.databinding.ActivityCierreSincronizacionBinding
import com.agrovalle.cosecha.util.FeedbackUtil
import com.agrovalle.cosecha.viewmodel.CierreSincronizacionViewModel
import com.agrovalle.cosecha.viewmodel.CierreSincronizacionViewModelFactory
import com.agrovalle.cosecha.viewmodel.EstadoProcesoSincronizacion
import com.agrovalle.cosecha.viewmodel.EstadoSincronizacionUi
import com.agrovalle.cosecha.worker.SincronizacionCierreWorker
import kotlinx.coroutines.launch

/**
 * Pantalla de cierre de turno y sincronización (AGV-013).
 *
 * Sigue el patrón del curso (S09-S13):
 * - Intent explícito mediante [newIntent] con extras `EXTRA_...` (S13).
 * - ViewBinding con `binding.<vista>`.
 * - Toolbar con menú de opciones (`onCreateOptionsMenu` / `onOptionsItemSelected`, S12).
 * - RecyclerView con [RegistroSincronizacionAdapter] (S09).
 * - ViewModel con `SavedStateHandle` + `StateFlow` observado con `repeatOnLifecycle(STARTED)` (S09-S10).
 * - Disparo y observación real de [SincronizacionCierreWorker] vía WorkManager.
 */
class CierreSincronizacionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCierreSincronizacionBinding

    private val cierreSincronizacionViewModel: CierreSincronizacionViewModel by viewModels {
        CierreSincronizacionViewModelFactory(
            owner = this,
            repositorio = SincronizacionRepositorioMemoria()
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCierreSincronizacionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        configurarToolbar()
        configurarLista()
        configurarExtrasIniciales()
        configurarEventos()
        observarEstadoSincronizacion()
        observarWorkerSincronizacion()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_cierre_sincronizacion, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            R.id.accion_actualizar_sync -> {
                cierreSincronizacionViewModel.cargarResumen()
                true
            }
            R.id.accion_reporte_cierre -> {
                val estado = cierreSincronizacionViewModel.estadoSincronizacion.value
                val intentReporte = ReporteCierreDiarioActivity.newIntent(
                    context = this,
                    operador = estado.operador,
                    jornada = estado.jornada,
                    fundo = estado.fundo
                )
                startActivity(intentReporte)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun configurarToolbar() {
        setSupportActionBar(binding.toolbarSincronizacion)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    private fun configurarLista() {
        binding.sincronizacionRecyclerView.layoutManager = LinearLayoutManager(this)
    }

    private fun configurarExtrasIniciales() {
        val operador = intent.getStringExtra(EXTRA_OPERADOR).orEmpty()
        val jornada = intent.getStringExtra(EXTRA_JORNADA).orEmpty()
        val fundo = intent.getStringExtra(EXTRA_FUNDO).orEmpty()
        cierreSincronizacionViewModel.configurarContextoTurno(operador, jornada, fundo)
        cierreSincronizacionViewModel.cargarResumen()
    }

    private fun configurarEventos() {
        binding.apply {
            btnSincronizarAhora.setOnClickListener {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this@CierreSincronizacionActivity, esAlerta = false)
                cierreSincronizacionViewModel.notificarEstadoWorker(
                    EstadoProcesoSincronizacion.SINCRONIZANDO,
                    "Sincronización encolada. Se ejecutará automáticamente al haber red..."
                )
                SincronizacionCierreWorker.programarSincronizacionConRed(
                    context = this@CierreSincronizacionActivity,
                    reintentarFallidos = false
                )
            }

            btnReintentarFallidos.setOnClickListener {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this@CierreSincronizacionActivity, esAlerta = false)
                cierreSincronizacionViewModel.notificarEstadoWorker(
                    EstadoProcesoSincronizacion.SINCRONIZANDO,
                    "Reintento de fallidos programado con backoff exponencial..."
                )
                SincronizacionCierreWorker.programarSincronizacionConRed(
                    context = this@CierreSincronizacionActivity,
                    reintentarFallidos = true
                )
            }
        }
    }

    private fun observarWorkerSincronizacion() {
        WorkManager.getInstance(applicationContext)
            .getWorkInfosForUniqueWorkLiveData(SincronizacionCierreWorker.NOMBRE_TRABAJO_UNICO)
            .observe(this) { listaTrabajos ->
                val trabajo = listaTrabajos?.firstOrNull() ?: return@observe
                when (trabajo.state) {
                    WorkInfo.State.ENQUEUED -> {
                        cierreSincronizacionViewModel.notificarEstadoWorker(
                            EstadoProcesoSincronizacion.SINCRONIZANDO,
                            "Esperando conexión de red para sincronizar cola..."
                        )
                    }
                    WorkInfo.State.RUNNING -> {
                        cierreSincronizacionViewModel.notificarEstadoWorker(
                            EstadoProcesoSincronizacion.SINCRONIZANDO,
                            "Enviando registros pendientes al servidor..."
                        )
                    }
                    WorkInfo.State.SUCCEEDED,
                    WorkInfo.State.CANCELLED -> {
                        cierreSincronizacionViewModel.cargarResumen()
                    }
                    WorkInfo.State.FAILED -> {
                        val sesionExpirada = trabajo.outputData.getBoolean(
                            SincronizacionCierreWorker.CLAVE_SALIDA_SESION_EXPIRADA,
                            false
                        )
                        cierreSincronizacionViewModel.cargarResumen()
                        if (sesionExpirada) {
                            FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = true)
                            android.widget.Toast.makeText(
                                this,
                                getString(R.string.login_aviso_sesion_expirada),
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                            startActivity(LoginActivity.newIntentSesionExpirada(this))
                            finish()
                        }
                    }
                    else -> Unit
                }
            }
    }

    private fun observarEstadoSincronizacion() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                cierreSincronizacionViewModel.estadoSincronizacion.collect { estado ->
                    actualizarUI(estado)
                }
            }
        }
    }

    private fun actualizarUI(estado: EstadoSincronizacionUi) {
        binding.apply {
            val textoContexto = listOf(estado.operador, estado.jornada, estado.fundo)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
            tvContextoTurnoSync.text = textoContexto.ifBlank { "Turno activo" }

            tvConteoPendientes.text = estado.conteoPendientes.toString()
            tvConteoSubidos.text = estado.conteoSubidos.toString()
            tvConteoFallidos.text = estado.conteoFallidos.toString()
            tvMensajeEstadoSync.text = estado.mensajeEstado

            val colorBorde = when (estado.estadoProceso) {
                EstadoProcesoSincronizacion.COMPLETADO ->
                    ContextCompat.getColor(this@CierreSincronizacionActivity, R.color.color_success)
                EstadoProcesoSincronizacion.CON_ERRORES ->
                    ContextCompat.getColor(this@CierreSincronizacionActivity, R.color.color_error)
                else ->
                    ContextCompat.getColor(this@CierreSincronizacionActivity, R.color.card_border)
            }
            cardEstadoSync.strokeColor = colorBorde

            val estaSincronizando = estado.estadoProceso == EstadoProcesoSincronizacion.SINCRONIZANDO
            btnSincronizarAhora.isEnabled = !estaSincronizando
            btnReintentarFallidos.visibility = if (estado.hayFallidos) View.VISIBLE else View.GONE
            btnReintentarFallidos.isEnabled = !estaSincronizando

            val hayRegistros = estado.registros.isNotEmpty()
            tvSinRegistrosSync.visibility = if (hayRegistros) View.GONE else View.VISIBLE
            sincronizacionRecyclerView.visibility = if (hayRegistros) View.VISIBLE else View.GONE
            sincronizacionRecyclerView.adapter = RegistroSincronizacionAdapter(estado.registros)
        }
    }

    companion object {
        const val EXTRA_OPERADOR = "com.agrovalle.cosecha.EXTRA_SYNC_OPERADOR"
        const val EXTRA_JORNADA = "com.agrovalle.cosecha.EXTRA_SYNC_JORNADA"
        const val EXTRA_FUNDO = "com.agrovalle.cosecha.EXTRA_SYNC_FUNDO"

        fun newIntent(
            context: Context,
            operador: String = "",
            jornada: String = "",
            fundo: String = ""
        ): Intent {
            return Intent(context, CierreSincronizacionActivity::class.java).apply {
                putExtra(EXTRA_OPERADOR, operador)
                putExtra(EXTRA_JORNADA, jornada)
                putExtra(EXTRA_FUNDO, fundo)
            }
        }
    }
}
