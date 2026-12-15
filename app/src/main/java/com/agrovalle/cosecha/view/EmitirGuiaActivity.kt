package com.agrovalle.cosecha.view

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.agrovalle.cosecha.R
import com.agrovalle.cosecha.data.repository.EmitirGuiaRepositorioMemoria
import com.agrovalle.cosecha.data.repository.TipoConformidad
import com.agrovalle.cosecha.databinding.ActivityEmitirGuiaBinding
import com.agrovalle.cosecha.util.FeedbackUtil
import com.agrovalle.cosecha.viewmodel.DespachoViewModel
import com.agrovalle.cosecha.viewmodel.EmitirGuiaViewModel
import com.agrovalle.cosecha.viewmodel.EmitirGuiaViewModelFactory
import com.agrovalle.cosecha.viewmodel.EstadoEmitirGuiaUi
import com.agrovalle.cosecha.viewmodel.ResultadoEmisionGuia
import kotlinx.coroutines.launch

/**
 * Pantalla de emisión de guía electrónica con número de precinto y constancia interna (AGV-017).
 *
 * Sigue el patrón del curso (S09-S13):
 * - Intent explícito mediante [newIntent] con extras `EXTRA_...` (S13).
 * - ViewBinding con `binding.<vista>`.
 * - Toolbar con navegación superior (S12).
 * - ViewModel con `SavedStateHandle` + `StateFlow` observado con `repeatOnLifecycle(STARTED)` (S09-S10).
 * - Intent implícito `ACTION_SEND` con `createChooser` para compartir la constancia (S13).
 */
class EmitirGuiaActivity : AppCompatActivity() {

    private lateinit var binding: ActivityEmitirGuiaBinding

    private val emitirGuiaViewModel: EmitirGuiaViewModel by viewModels {
        EmitirGuiaViewModelFactory(
            owner = this,
            repositorio = EmitirGuiaRepositorioMemoria()
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEmitirGuiaBinding.inflate(layoutInflater)
        setContentView(binding.root)

        configurarToolbar()
        configurarExtrasIniciales()
        configurarEventos()
        observarEstadoGuia()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun configurarToolbar() {
        setSupportActionBar(binding.toolbarEmitirGuia)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    private fun configurarExtrasIniciales() {
        val placaFurgon = intent.getStringExtra(EXTRA_PLACA_FURGON)
            ?: DespachoViewModel.PLACA_POR_DEFECTO
        val operador = intent.getStringExtra(EXTRA_OPERADOR).orEmpty()
        val conteoParihuelas = intent.getIntExtra(EXTRA_CONTEO_PARIHUELAS, 0)

        emitirGuiaViewModel.configurarContextoGuia(
            placaFurgon = placaFurgon,
            operador = operador,
            conteoParihuelas = conteoParihuelas
        )
        emitirGuiaViewModel.cargarRequisitosDespacho()
    }

    private fun configurarEventos() {
        binding.apply {
            etNumeroPrecinto.doOnTextChanged { texto, _, _, _ ->
                emitirGuiaViewModel.actualizarNumeroPrecinto(texto?.toString().orEmpty())
            }

            btnEmitirGuia.setOnClickListener {
                emitirGuiaViewModel.emitirGuiaElectronica()
            }

            btnCompartirConstancia.setOnClickListener {
                val textoConstancia = emitirGuiaViewModel.estadoGuia.value.constanciaTexto
                if (textoConstancia.isNotBlank()) {
                    compartirConstanciaDespacho(textoConstancia)
                }
            }
        }
    }

    private fun observarEstadoGuia() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                emitirGuiaViewModel.estadoGuia.collect { estado ->
                    actualizarUI(estado)
                }
            }
        }
    }

    private fun actualizarUI(estado: EstadoEmitirGuiaUi) {
        binding.apply {
            val placa = estado.placaFurgon.ifBlank { DespachoViewModel.PLACA_POR_DEFECTO }
            tvResumenFurgonGuia.text = "Furgón: $placa • Parihuelas: ${estado.conteoParihuelas}"

            val medicion = estado.medicionTermica
            if (medicion != null) {
                tvEstadoTermicoGuia.text =
                    "✓ Control térmico (3 puntos): ${"%.1f".format(medicion.temperaturaPromedio)} °C"
                tvEstadoTermicoGuia.setTextColor(
                    ContextCompat.getColor(this@EmitirGuiaActivity, R.color.color_success)
                )
            } else {
                tvEstadoTermicoGuia.text = "✕ Control térmico: Pendiente (requerido)"
                tvEstadoTermicoGuia.setTextColor(
                    ContextCompat.getColor(this@EmitirGuiaActivity, R.color.color_error)
                )
            }

            val conformidad = estado.conformidad
            if (conformidad != null) {
                val etiqueta = if (conformidad.tipoConformidad == TipoConformidad.CONFORME_EXCEPCION) {
                    "POR EXCEPCIÓN (${conformidad.motivoExcepcion.orEmpty()})"
                } else {
                    "NORMAL"
                }
                tvEstadoConformidadGuia.text = "✓ Conformidad: $etiqueta"
                tvEstadoConformidadGuia.setTextColor(
                    ContextCompat.getColor(this@EmitirGuiaActivity, R.color.color_success)
                )
            } else {
                tvEstadoConformidadGuia.text = "✕ Conformidad: Pendiente (requerida)"
                tvEstadoConformidadGuia.setTextColor(
                    ContextCompat.getColor(this@EmitirGuiaActivity, R.color.color_error)
                )
            }

            tilNumeroPrecinto.error = estado.errorPrecinto
            if (etNumeroPrecinto.text?.toString().orEmpty() != estado.numeroPrecinto) {
                etNumeroPrecinto.setText(estado.numeroPrecinto)
            }

            if (estado.constanciaTexto.isNotBlank()) {
                cardConstanciaDespacho.visibility = View.VISIBLE
                tvConstanciaDespacho.text = estado.constanciaTexto
                val firmaBase64 = estado.guiaEmitida?.firmaBase64 ?: estado.conformidad?.firmaBase64
                val bitmapFirma = com.agrovalle.cosecha.util.FirmaUtil.base64ABitmap(firmaBase64)
                if (bitmapFirma != null) {
                    ivFirmaConstancia.setImageBitmap(bitmapFirma)
                    ivFirmaConstancia.visibility = View.VISIBLE
                } else {
                    ivFirmaConstancia.visibility = View.GONE
                }
            } else {
                cardConstanciaDespacho.visibility = View.GONE
                ivFirmaConstancia.visibility = View.GONE
            }
        }

        val resultado = estado.ultimoResultado ?: return
        manejarResultadoEmision(resultado)
        emitirGuiaViewModel.consumirUltimoResultado()
    }

    private fun manejarResultadoEmision(resultado: ResultadoEmisionGuia) {
        if (resultado.esExitoso && resultado is ResultadoEmisionGuia.Emitida) {
            FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = false)
            binding.tvMensajeEstadoGuia.text = resultado.mensaje
            binding.tvMensajeEstadoGuia.setTextColor(
                ContextCompat.getColor(this, R.color.color_success)
            )
            Toast.makeText(this, resultado.mensaje, Toast.LENGTH_LONG).show()
        } else {
            FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = true)
            binding.tvMensajeEstadoGuia.text = resultado.mensaje
            binding.tvMensajeEstadoGuia.setTextColor(
                ContextCompat.getColor(this, R.color.color_error)
            )
            Toast.makeText(this, resultado.mensaje, Toast.LENGTH_LONG).show()
        }
    }

    /** Comparte la constancia usando Intent implícito ACTION_SEND + createChooser (patrón S13). */
    private fun compartirConstanciaDespacho(constanciaTexto: String) {
        val intentReporte = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, constanciaTexto)
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.guia_constancia_titulo))
        }
        val intentSelector = Intent.createChooser(
            intentReporte,
            getString(R.string.guia_compartir_constancia)
        )
        startActivity(intentSelector)
    }

    companion object {
        const val EXTRA_PLACA_FURGON = "com.agrovalle.cosecha.EXTRA_GUIA_PLACA_FURGON"
        const val EXTRA_OPERADOR = "com.agrovalle.cosecha.EXTRA_GUIA_OPERADOR"
        const val EXTRA_CONTEO_PARIHUELAS = "com.agrovalle.cosecha.EXTRA_GUIA_CONTEO_PARIHUELAS"

        fun newIntent(
            context: Context,
            placaFurgon: String = DespachoViewModel.PLACA_POR_DEFECTO,
            operador: String = "",
            conteoParihuelas: Int = 0
        ): Intent {
            return Intent(context, EmitirGuiaActivity::class.java).apply {
                putExtra(EXTRA_PLACA_FURGON, placaFurgon)
                putExtra(EXTRA_OPERADOR, operador)
                putExtra(EXTRA_CONTEO_PARIHUELAS, conteoParihuelas)
            }
        }
    }
}
