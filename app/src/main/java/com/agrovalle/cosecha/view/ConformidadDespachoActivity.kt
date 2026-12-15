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
import com.agrovalle.cosecha.data.repository.ConformidadDespachoRepositorioMemoria
import com.agrovalle.cosecha.data.repository.TipoConformidad
import com.agrovalle.cosecha.databinding.ActivityConformidadDespachoBinding
import com.agrovalle.cosecha.util.FeedbackUtil
import com.agrovalle.cosecha.viewmodel.ConformidadDespachoViewModel
import com.agrovalle.cosecha.viewmodel.ConformidadDespachoViewModelFactory
import com.agrovalle.cosecha.viewmodel.DespachoViewModel
import com.agrovalle.cosecha.viewmodel.EstadoConformidadUi
import com.agrovalle.cosecha.viewmodel.ResultadoConformidad
import kotlinx.coroutines.launch

/**
 * Pantalla de conformidad normal o por excepción del despacho (AGV-012).
 *
 * Sigue el patrón del curso (S09-S13):
 * - Intent explícito mediante [newIntent] con extras `EXTRA_...` (S13).
 * - ViewBinding con `binding.<vista>`.
 * - Toolbar con navegación superior (S12).
 * - Confirmación con [ConfirmarDespachoDialogFragment] y `setFragmentResultListener` (S11).
 * - ViewModel con `SavedStateHandle` + `StateFlow` observado con `repeatOnLifecycle(STARTED)` (S09-S10).
 */
class ConformidadDespachoActivity : AppCompatActivity() {

    private lateinit var binding: ActivityConformidadDespachoBinding

    private val conformidadViewModel: ConformidadDespachoViewModel by viewModels {
        ConformidadDespachoViewModelFactory(
            owner = this,
            repositorio = ConformidadDespachoRepositorioMemoria()
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityConformidadDespachoBinding.inflate(layoutInflater)
        setContentView(binding.root)

        configurarToolbar()
        configurarExtrasIniciales()
        configurarEventos()
        configurarResultadoDialogo()
        observarEstadoConformidad()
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
        setSupportActionBar(binding.toolbarConformidad)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    private fun configurarExtrasIniciales() {
        val placaFurgon = intent.getStringExtra(EXTRA_PLACA_FURGON)
            ?: DespachoViewModel.PLACA_POR_DEFECTO
        val operador = intent.getStringExtra(EXTRA_OPERADOR).orEmpty()
        val conteoParihuelas = intent.getIntExtra(EXTRA_CONTEO_PARIHUELAS, 0)
        val tienePromedio = intent.hasExtra(EXTRA_TEMP_PROMEDIO)
        val temperaturaPromedio = if (tienePromedio) {
            intent.getDoubleExtra(EXTRA_TEMP_PROMEDIO, 0.0)
        } else {
            null
        }

        conformidadViewModel.configurarDatosIniciales(
            placaFurgon = placaFurgon,
            operador = operador,
            conteoParihuelas = conteoParihuelas,
            temperaturaPromedio = temperaturaPromedio
        )
    }

    private fun configurarEventos() {
        binding.apply {
            rgTipoConformidad.setOnCheckedChangeListener { _, checkedId ->
                val tipo = if (checkedId == R.id.rbConformeExcepcion) {
                    TipoConformidad.CONFORME_EXCEPCION
                } else {
                    TipoConformidad.CONFORME_NORMAL
                }
                conformidadViewModel.seleccionarTipoConformidad(tipo)
            }

            etMotivoExcepcion.doOnTextChanged { texto, _, _, _ ->
                conformidadViewModel.actualizarMotivoExcepcion(texto?.toString().orEmpty())
            }

            etFirmaResponsable.doOnTextChanged { texto, _, _, _ ->
                conformidadViewModel.actualizarFirmaResponsable(texto?.toString().orEmpty())
            }

            lienzoFirma.asignarEscuchadorCambio { tieneTrazos ->
                if (tieneTrazos) {
                    tvEstadoFirmaCanvas.text = getString(R.string.conformidad_firma_capturada)
                } else {
                    tvEstadoFirmaCanvas.text = getString(R.string.conformidad_firma_pendiente)
                }
            }

            btnLimpiarFirma.setOnClickListener {
                lienzoFirma.limpiarFirma()
                conformidadViewModel.limpiarFirmaBase64()
            }

            btnRegistrarConformidad.setOnClickListener {
                if (lienzoFirma.tieneTrazos()) {
                    conformidadViewModel.actualizarFirmaBase64(lienzoFirma.exportarBase64())
                }
                conformidadViewModel.solicitarConfirmacion()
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
            if (confirmado && tipoAccion == ConfirmarDespachoDialogFragment.ACCION_REGISTRAR_CONFORMIDAD) {
                conformidadViewModel.confirmarRegistroConformidad()
            }
        }
    }

    private fun observarEstadoConformidad() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                conformidadViewModel.estadoConformidad.collect { estado ->
                    actualizarUI(estado)
                }
            }
        }
    }

    private fun actualizarUI(estado: EstadoConformidadUi) {
        binding.apply {
            val placa = estado.placaFurgon.ifBlank { DespachoViewModel.PLACA_POR_DEFECTO }
            tvPlacaConformidad.text = "Furgón: $placa"

            val textoTemp = estado.temperaturaPromedio?.let { "${"%.1f".format(it)} °C" } ?: "sin registro"
            tvDetalleConformidad.text =
                "Parihuelas: ${estado.conteoParihuelas} • Promedio pulpa: $textoTemp"

            val esExcepcion = estado.requiereMotivo
            if (esExcepcion && !rbConformeExcepcion.isChecked) {
                rbConformeExcepcion.isChecked = true
            } else if (!esExcepcion && !rbConformeNormal.isChecked) {
                rbConformeNormal.isChecked = true
            }

            tilMotivoExcepcion.visibility = if (esExcepcion) View.VISIBLE else View.GONE
            tilMotivoExcepcion.error = estado.errorMotivo

            if (etMotivoExcepcion.text?.toString().orEmpty() != estado.motivoExcepcion) {
                etMotivoExcepcion.setText(estado.motivoExcepcion)
            }
            if (etFirmaResponsable.text?.toString().orEmpty() != estado.firmaResponsable) {
                etFirmaResponsable.setText(estado.firmaResponsable)
            }
            if (estado.tieneFirmaDibujada) {
                tvEstadoFirmaCanvas.text = getString(R.string.conformidad_firma_capturada)
            }
        }

        val resultado = estado.ultimoResultado ?: return
        manejarResultado(resultado)
        conformidadViewModel.consumirUltimoResultado()
    }

    private fun manejarResultado(resultado: ResultadoConformidad) {
        when (resultado) {
            is ResultadoConformidad.ListaParaConfirmar -> {
                val titulo = if (resultado.tipoConformidad == TipoConformidad.CONFORME_EXCEPCION) {
                    "Confirmar conformidad por excepción"
                } else {
                    "Confirmar conformidad normal"
                }
                val dialogo = ConfirmarDespachoDialogFragment.nuevaInstancia(
                    titulo = titulo,
                    mensaje = resultado.mensaje,
                    textoConfirmar = "Registrar",
                    tipoAccion = ConfirmarDespachoDialogFragment.ACCION_REGISTRAR_CONFORMIDAD
                )
                dialogo.show(supportFragmentManager, ConfirmarDespachoDialogFragment.TAG)
            }
            is ResultadoConformidad.Registrada -> {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = false)
                binding.cardEstadoConformidad.strokeColor =
                    ContextCompat.getColor(this, R.color.color_success)
                binding.tvEstadoConformidad.text = resultado.mensaje
                Toast.makeText(this, resultado.mensaje, Toast.LENGTH_LONG).show()
                val reg = resultado.registro
                val intentGuia = EmitirGuiaActivity.newIntent(
                    context = this,
                    placaFurgon = reg.placaFurgon,
                    operador = reg.operador,
                    conteoParihuelas = reg.conteoParihuelas
                )
                startActivity(intentGuia)
                finish()
            }
            is ResultadoConformidad.BloqueadaSinMotivo -> {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = true)
                binding.cardEstadoConformidad.strokeColor =
                    ContextCompat.getColor(this, R.color.color_error)
                binding.tvEstadoConformidad.text = resultado.mensaje
                Toast.makeText(this, resultado.mensaje, Toast.LENGTH_LONG).show()
            }
            is ResultadoConformidad.BloqueadaSinFirma -> {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = true)
                binding.cardEstadoConformidad.strokeColor =
                    ContextCompat.getColor(this, R.color.color_error)
                binding.tvEstadoConformidad.text = resultado.mensaje
                binding.tvEstadoFirmaCanvas.text = resultado.mensaje
                Toast.makeText(this, resultado.mensaje, Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        const val EXTRA_PLACA_FURGON = "com.agrovalle.cosecha.EXTRA_CONF_PLACA_FURGON"
        const val EXTRA_OPERADOR = "com.agrovalle.cosecha.EXTRA_CONF_OPERADOR"
        const val EXTRA_CONTEO_PARIHUELAS = "com.agrovalle.cosecha.EXTRA_CONF_CONTEO_PARIHUELAS"
        const val EXTRA_TEMP_PROMEDIO = "com.agrovalle.cosecha.EXTRA_CONF_TEMP_PROMEDIO"

        fun newIntent(
            context: Context,
            placaFurgon: String = DespachoViewModel.PLACA_POR_DEFECTO,
            operador: String = "",
            conteoParihuelas: Int = 0,
            temperaturaPromedio: Double? = null
        ): Intent {
            return Intent(context, ConformidadDespachoActivity::class.java).apply {
                putExtra(EXTRA_PLACA_FURGON, placaFurgon)
                putExtra(EXTRA_OPERADOR, operador)
                putExtra(EXTRA_CONTEO_PARIHUELAS, conteoParihuelas)
                if (temperaturaPromedio != null) {
                    putExtra(EXTRA_TEMP_PROMEDIO, temperaturaPromedio)
                }
            }
        }
    }
}
