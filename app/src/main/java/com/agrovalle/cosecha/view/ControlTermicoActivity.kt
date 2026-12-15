package com.agrovalle.cosecha.view

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.agrovalle.cosecha.R
import com.agrovalle.cosecha.data.repository.ControlTermicoRepositorioMemoria
import com.agrovalle.cosecha.databinding.ActivityControlTermicoBinding
import com.agrovalle.cosecha.util.FeedbackUtil
import com.agrovalle.cosecha.viewmodel.ControlTermicoViewModel
import com.agrovalle.cosecha.viewmodel.ControlTermicoViewModelFactory
import com.agrovalle.cosecha.viewmodel.DespachoViewModel
import com.agrovalle.cosecha.viewmodel.EstadoControlTermicoUi
import com.agrovalle.cosecha.viewmodel.ResultadoControlTermico
import kotlinx.coroutines.launch

/**
 * Pantalla de control térmico de pulpa en 3 puntos por parihuela/despacho (AGV-011).
 *
 * Sigue el patrón del curso (S09-S13):
 * - Intent explícito mediante [newIntent] con extras `EXTRA_...` (S13).
 * - ViewBinding con `binding.<vista>` y `layout-land` compatible.
 * - Toolbar con menú de opciones (`onCreateOptionsMenu` / `onOptionsItemSelected`, S12).
 * - `doOnTextChanged` para actualizar el ViewModel (S11).
 * - ViewModel con `SavedStateHandle` + `StateFlow` observado con `repeatOnLifecycle(STARTED)` (S09-S10).
 */
class ControlTermicoActivity : AppCompatActivity() {

    private lateinit var binding: ActivityControlTermicoBinding

    private val controlTermicoViewModel: ControlTermicoViewModel by viewModels {
        ControlTermicoViewModelFactory(
            owner = this,
            repositorio = ControlTermicoRepositorioMemoria()
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityControlTermicoBinding.inflate(layoutInflater)
        setContentView(binding.root)

        configurarToolbar()
        configurarExtrasIniciales()
        configurarEventos()
        observarEstadoTermico()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_control_termico, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            R.id.accion_limpiar_termico -> {
                limpiarFormulario()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun configurarToolbar() {
        setSupportActionBar(binding.toolbarTermico)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    private fun configurarExtrasIniciales() {
        val placaFurgon = intent.getStringExtra(EXTRA_PLACA_FURGON)
            ?: DespachoViewModel.PLACA_POR_DEFECTO
        val codigoParihuela = intent.getStringExtra(EXTRA_CODIGO_PARIHUELA).orEmpty()
        val operador = intent.getStringExtra(EXTRA_OPERADOR).orEmpty()
        controlTermicoViewModel.configurarContextoTermico(placaFurgon, codigoParihuela, operador)
    }

    private fun configurarEventos() {
        binding.apply {
            etCodigoParihuelaTermico.doOnTextChanged { texto, _, _, _ ->
                controlTermicoViewModel.actualizarCodigoParihuela(texto?.toString().orEmpty())
            }
            etTemperaturaPunto1.doOnTextChanged { texto, _, _, _ ->
                controlTermicoViewModel.registrarTemperaturaPunto(1, texto?.toString().orEmpty())
            }
            etTemperaturaPunto2.doOnTextChanged { texto, _, _, _ ->
                controlTermicoViewModel.registrarTemperaturaPunto(2, texto?.toString().orEmpty())
            }
            etTemperaturaPunto3.doOnTextChanged { texto, _, _, _ ->
                controlTermicoViewModel.registrarTemperaturaPunto(3, texto?.toString().orEmpty())
            }
            etObservacionTermico.doOnTextChanged { texto, _, _, _ ->
                controlTermicoViewModel.actualizarObservacion(texto?.toString().orEmpty())
            }
            btnGuardarYAvanzar.setOnClickListener {
                controlTermicoViewModel.guardarYAvanzar()
            }
        }
    }

    private fun observarEstadoTermico() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                controlTermicoViewModel.estadoTermico.collect { estado ->
                    actualizarUI(estado)
                }
            }
        }
    }

    private fun actualizarUI(estado: EstadoControlTermicoUi) {
        binding.apply {
            tvPlacaFurgonTermico.text =
                "Furgón: ${estado.placaFurgon.ifBlank { DespachoViewModel.PLACA_POR_DEFECTO }}"
            tvProgresoPuntos.text = "${estado.puntosCompletados} / 3 puntos"

            if (etCodigoParihuelaTermico.text?.toString().orEmpty() != estado.codigoParihuela &&
                estado.codigoParihuela.isNotBlank()
            ) {
                etCodigoParihuelaTermico.setText(estado.codigoParihuela)
            }

            tilPunto1.error = estado.errorPunto1
            tilPunto2.error = estado.errorPunto2
            tilPunto3.error = estado.errorPunto3
            tilObservacionTermico.error = estado.errorObservacion

            if (etObservacionTermico.text?.toString().orEmpty() != estado.observacion &&
                estado.observacion.isNotBlank()
            ) {
                etObservacionTermico.setText(estado.observacion)
            }

            val promedio = estado.temperaturaPromedio
            if (promedio != null && estado.puedeAvanzar) {
                tvPromedioPulpa.text = "Promedio de pulpa: ${"%.1f".format(promedio)} °C"
                tvEstadoTermico.text = "3 puntos completos y dentro de rango. Listo para avanzar."
                cardResumenTermico.strokeColor =
                    ContextCompat.getColor(this@ControlTermicoActivity, R.color.color_success)
            } else {
                tvPromedioPulpa.text = getString(R.string.termico_promedio_pendiente)
                if (estado.errorPunto1 != null || estado.errorPunto2 != null || estado.errorPunto3 != null) {
                    tvEstadoTermico.text =
                        estado.errorPunto1 ?: estado.errorPunto2 ?: estado.errorPunto3
                    cardResumenTermico.strokeColor =
                        ContextCompat.getColor(this@ControlTermicoActivity, R.color.color_error)
                } else {
                    tvEstadoTermico.text = getString(R.string.termico_estado_pendiente)
                    cardResumenTermico.strokeColor =
                        ContextCompat.getColor(this@ControlTermicoActivity, R.color.card_border)
                }
            }
        }

        val resultado = estado.ultimoResultado ?: return
        mostrarResultadoTermico(resultado)
        controlTermicoViewModel.consumirUltimoResultado()
    }

    private fun mostrarResultadoTermico(resultado: ResultadoControlTermico) {
        when (resultado) {
            is ResultadoControlTermico.GuardadoExitoso -> {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = false)
                binding.cardResumenTermico.strokeColor =
                    ContextCompat.getColor(this, R.color.color_success)
                binding.tvEstadoTermico.text = resultado.mensaje
                Toast.makeText(this, resultado.mensaje, Toast.LENGTH_LONG).show()
                val medicion = resultado.medicion
                val intentConformidad = ConformidadDespachoActivity.newIntent(
                    context = this,
                    placaFurgon = medicion.placaFurgon,
                    operador = medicion.operador,
                    temperaturaPromedio = medicion.temperaturaPromedio
                )
                startActivity(intentConformidad)
                finish()
            }
            is ResultadoControlTermico.BloqueadoPuntosFaltantes -> {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = true)
                binding.cardResumenTermico.strokeColor =
                    ContextCompat.getColor(this, R.color.color_error)
                binding.tvEstadoTermico.text = resultado.mensaje
                Toast.makeText(this, resultado.mensaje, Toast.LENGTH_LONG).show()
            }
            is ResultadoControlTermico.RechazadoFueraDeRango -> {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = true)
                binding.cardResumenTermico.strokeColor =
                    ContextCompat.getColor(this, R.color.color_error)
                binding.tvEstadoTermico.text = resultado.mensaje
            }
            is ResultadoControlTermico.BloqueadoSinObservacionCritica -> {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = true)
                binding.cardResumenTermico.strokeColor =
                    ContextCompat.getColor(this, R.color.color_error)
                binding.tvEstadoTermico.text = resultado.mensaje
                Toast.makeText(this, resultado.mensaje, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun limpiarFormulario() {
        controlTermicoViewModel.limpiarMediciones()
        binding.apply {
            etTemperaturaPunto1.setText("")
            etTemperaturaPunto2.setText("")
            etTemperaturaPunto3.setText("")
            etObservacionTermico.setText("")
        }
        Toast.makeText(this, "Lecturas térmicas limpiadas", Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_PLACA_FURGON = "com.agrovalle.cosecha.EXTRA_TERMICO_PLACA_FURGON"
        const val EXTRA_CODIGO_PARIHUELA = "com.agrovalle.cosecha.EXTRA_TERMICO_CODIGO_PARIHUELA"
        const val EXTRA_OPERADOR = "com.agrovalle.cosecha.EXTRA_TERMICO_OPERADOR"

        fun newIntent(
            context: Context,
            placaFurgon: String = DespachoViewModel.PLACA_POR_DEFECTO,
            codigoParihuela: String = "",
            operador: String = ""
        ): Intent {
            return Intent(context, ControlTermicoActivity::class.java).apply {
                putExtra(EXTRA_PLACA_FURGON, placaFurgon)
                putExtra(EXTRA_CODIGO_PARIHUELA, codigoParihuela)
                putExtra(EXTRA_OPERADOR, operador)
            }
        }
    }
}
