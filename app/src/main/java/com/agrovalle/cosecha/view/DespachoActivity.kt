package com.agrovalle.cosecha.view

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.agrovalle.cosecha.R
import com.agrovalle.cosecha.data.local.AgroValleDatabase
import com.agrovalle.cosecha.data.repository.DespachoRepositorioLocal
import com.agrovalle.cosecha.databinding.ActivityDespachoBinding
import com.agrovalle.cosecha.util.FeedbackUtil
import com.agrovalle.cosecha.viewmodel.DespachoViewModel
import com.agrovalle.cosecha.viewmodel.DespachoViewModelFactory
import com.agrovalle.cosecha.viewmodel.EstadoDespachoUi
import com.agrovalle.cosecha.viewmodel.ResultadoValidacionParihuela
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch

/**
 * Pantalla de validación y carga de parihuelas al furgón (AGV-010 y AGV-018).
 *
 * Sigue el patrón del curso (S09-S14):
 * - Intent explícito mediante [newIntent] con extras `EXTRA_...`.
 * - ViewBinding con `binding.<vista>`.
 * - Toolbar con menú de opciones (`onCreateOptionsMenu` / `onOptionsItemSelected`, S12).
 * - RecyclerView con [ParihuelaCargadaAdapter] para listar y quitar parihuelas (S09).
 * - DialogFragment para confirmaciones (`ConfirmarDespachoDialogFragment`, S11).
 * - ViewModel con `StateFlow` y `SavedStateHandle` observado con `repeatOnLifecycle(STARTED)` (S09-S10).
 * - Escáner QR ZXing reutilizado del flujo de asistencia y feedback sensorial con [FeedbackUtil].
 */
class DespachoActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDespachoBinding

    private val despachoViewModel: DespachoViewModel by viewModels {
        val parihuelaDao = AgroValleDatabase.getInstance(applicationContext).parihuelaDao()
        DespachoViewModelFactory(
            owner = this,
            repositorio = DespachoRepositorioLocal(parihuelaDao)
        )
    }

    private val permisoCamaraLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { concedido ->
        if (concedido) {
            abrirEscanerParihuela()
        } else {
            FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = true)
            Toast.makeText(
                this,
                "Permiso de cámara denegado. No se puede escanear el QR de la parihuela.",
                Toast.LENGTH_LONG
            ).show()
            binding.tvEstadoEscaneoDespacho.text = "Sin permiso de cámara"
        }
    }

    private val escanerQrLauncher = registerForActivityResult(ScanContract()) { result ->
        val contenido = result.contents
        if (contenido.isNullOrBlank()) {
            binding.tvEstadoEscaneoDespacho.text = "Escaneo cancelado"
        } else {
            despachoViewModel.validarParihuelaEscaneada(contenido)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDespachoBinding.inflate(layoutInflater)
        setContentView(binding.root)

        configurarToolbar()
        configurarListaParihuelas()
        configurarExtrasIniciales()
        configurarEventos()
        configurarResultadoDialogo()
        observarEstadoDespacho()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_despacho, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            R.id.accion_control_termico -> {
                val estadoActual = despachoViewModel.estadoDespacho.value
                val codigoUltima = estadoActual.codigosCargados.lastOrNull().orEmpty()
                val intentTermico = ControlTermicoActivity.newIntent(
                    context = this,
                    placaFurgon = estadoActual.placaFurgon.ifBlank { DespachoViewModel.PLACA_POR_DEFECTO },
                    codigoParihuela = codigoUltima,
                    operador = estadoActual.operador
                )
                startActivity(intentTermico)
                true
            }
            R.id.accion_conformidad_despacho -> {
                val estadoActual = despachoViewModel.estadoDespacho.value
                val intentConformidad = ConformidadDespachoActivity.newIntent(
                    context = this,
                    placaFurgon = estadoActual.placaFurgon.ifBlank { DespachoViewModel.PLACA_POR_DEFECTO },
                    operador = estadoActual.operador,
                    conteoParihuelas = estadoActual.conteoParihuelasCargadas
                )
                startActivity(intentConformidad)
                true
            }
            R.id.accion_emitir_guia -> {
                val estadoActual = despachoViewModel.estadoDespacho.value
                val intentGuia = EmitirGuiaActivity.newIntent(
                    context = this,
                    placaFurgon = estadoActual.placaFurgon.ifBlank { DespachoViewModel.PLACA_POR_DEFECTO },
                    operador = estadoActual.operador,
                    conteoParihuelas = estadoActual.conteoParihuelasCargadas
                )
                startActivity(intentGuia)
                true
            }
            R.id.accion_reiniciar_despacho -> {
                mostrarDialogoReiniciar()
                true
            }
            R.id.accion_finalizar_despacho -> {
                mostrarDialogoFinalizar()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun configurarToolbar() {
        setSupportActionBar(binding.toolbarDespacho)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    private fun configurarListaParihuelas() {
        binding.parihuelasCargadasRecyclerView.layoutManager = LinearLayoutManager(this)
    }

    private fun configurarExtrasIniciales() {
        val placaFurgon = intent.getStringExtra(EXTRA_PLACA_FURGON)
            ?: DespachoViewModel.PLACA_POR_DEFECTO
        val operador = intent.getStringExtra(EXTRA_OPERADOR).orEmpty()
        despachoViewModel.configurarDatosDespacho(placaFurgon, operador)
        despachoViewModel.cargarParihuelasCargadas()
    }

    private fun configurarEventos() {
        binding.apply {
            btnEscanearParihuela.setOnClickListener {
                solicitarCamaraYAbrirEscaner()
            }
            btnFinalizarDespacho.setOnClickListener {
                mostrarDialogoFinalizar()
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
            if (!confirmado) return@setFragmentResultListener

            when (tipoAccion) {
                ConfirmarDespachoDialogFragment.ACCION_REINICIAR -> {
                    despachoViewModel.reiniciarConteoDespacho()
                    binding.tvTituloResultado.text = getString(R.string.despacho_esperando_escaneo)
                    binding.tvDetalleResultado.text = getString(R.string.despacho_detalle_inicial)
                    binding.tvEstadoEscaneoDespacho.text = getString(R.string.despacho_estado_listo)
                    binding.cardResultadoDespacho.strokeColor =
                        ContextCompat.getColor(this, R.color.card_border)
                    Toast.makeText(this, "Conteo de despacho reiniciado", Toast.LENGTH_SHORT).show()
                }
                ConfirmarDespachoDialogFragment.ACCION_QUITAR_PARIHUELA -> {
                    val codigo = bundle.getString(ConfirmarDespachoDialogFragment.CLAVE_CODIGO_PARIHUELA).orEmpty()
                    if (codigo.isNotBlank()) {
                        despachoViewModel.quitarParihuelaCargada(codigo)
                    }
                }
                ConfirmarDespachoDialogFragment.ACCION_FINALIZAR -> {
                    val total = despachoViewModel.conteoParihuelasCargadas
                    FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = false)
                    Toast.makeText(
                        this,
                        "Carga confirmada: $total parihuela(s) validadas al furgón.",
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                }
            }
        }
    }

    private fun observarEstadoDespacho() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                despachoViewModel.estadoDespacho.collect { estado ->
                    actualizarUI(estado)
                }
            }
        }
    }

    private fun actualizarUI(estado: EstadoDespachoUi) {
        binding.apply {
            tvPlacaFurgon.text = "Furgón: ${estado.placaFurgon.ifBlank { DespachoViewModel.PLACA_POR_DEFECTO }}"
            tvOperadorDespacho.text =
                if (estado.operador.isBlank()) "Operador: Turno activo"
                else "Operador: ${estado.operador}"

            val etiquetaConteo =
                if (estado.conteoParihuelasCargadas == 1) "1 cargada"
                else "${estado.conteoParihuelasCargadas} cargadas"
            val totalJabas = estado.totalJabasCargadas
            val etiquetaJabas = " • $totalJabas jabas"
            val tiempoMin = estado.tiempoBajoToldoMin
            val etiquetaTiempo = if (tiempoMin != null) " • $tiempoMin min bajo toldo" else ""
            tvConteoParihuelas.text = etiquetaConteo + etiquetaJabas + etiquetaTiempo

            val hayCargadas = estado.parihuelasCargadas.isNotEmpty()
            tvSinParihuelasCargadas.visibility = if (hayCargadas) View.GONE else View.VISIBLE
            parihuelasCargadasRecyclerView.visibility = if (hayCargadas) View.VISIBLE else View.GONE
            parihuelasCargadasRecyclerView.adapter = ParihuelaCargadaAdapter(
                parihuelas = estado.parihuelasCargadas
            ) { codigoParihuela ->
                mostrarDialogoQuitarParihuela(codigoParihuela)
            }
        }

        val resultado = estado.ultimoResultado ?: return
        mostrarResultadoValidacion(resultado)
        despachoViewModel.consumirUltimoResultado()
    }

    private fun mostrarResultadoValidacion(resultado: ResultadoValidacionParihuela) {
        when (resultado) {
            is ResultadoValidacionParihuela.Aceptada -> {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = false)
                val parihuela = resultado.parihuela
                binding.apply {
                    cardResultadoDespacho.strokeColor =
                        ContextCompat.getColor(this@DespachoActivity, R.color.color_success)
                    tvTituloResultado.text = "✓ Parihuela aceptada: ${parihuela.codigo}"
                    tvTituloResultado.setTextColor(
                        ContextCompat.getColor(this@DespachoActivity, R.color.color_success)
                    )
                    tvDetalleResultado.text =
                        "${parihuela.variedad} • ${parihuela.cuartel} • ${parihuela.conteoJabas} jabas • Estado: ${parihuela.estado.name}"
                    tvEstadoEscaneoDespacho.text = resultado.mensaje
                }
                Toast.makeText(this, "Parihuela ${parihuela.codigo} cargada al furgón", Toast.LENGTH_SHORT).show()
            }
            is ResultadoValidacionParihuela.Quitada -> {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = false)
                binding.apply {
                    cardResultadoDespacho.strokeColor =
                        ContextCompat.getColor(this@DespachoActivity, R.color.color_success)
                    tvTituloResultado.text = "✓ Parihuela quitada: ${resultado.codigo}"
                    tvTituloResultado.setTextColor(
                        ContextCompat.getColor(this@DespachoActivity, R.color.color_success)
                    )
                    tvDetalleResultado.text = resultado.mensaje
                    tvEstadoEscaneoDespacho.text = resultado.mensaje
                }
                Toast.makeText(this, resultado.mensaje, Toast.LENGTH_SHORT).show()
            }
            else -> {
                FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = true)
                binding.apply {
                    cardResultadoDespacho.strokeColor =
                        ContextCompat.getColor(this@DespachoActivity, R.color.color_error)
                    tvTituloResultado.text = "✕ Parihuela rechazada"
                    tvTituloResultado.setTextColor(
                        ContextCompat.getColor(this@DespachoActivity, R.color.color_error)
                    )
                    tvDetalleResultado.text = resultado.mensaje
                    tvEstadoEscaneoDespacho.text = resultado.mensaje
                }
                Toast.makeText(this, resultado.mensaje, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun solicitarCamaraYAbrirEscaner() {
        val concedido = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (concedido) {
            abrirEscanerParihuela()
        } else {
            permisoCamaraLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun abrirEscanerParihuela() {
        val opciones = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("Apunte la cámara al código QR de la parihuela")
            setBeepEnabled(false) // el sonido y vibración los emite FeedbackUtil
            setOrientationLocked(false)
        }
        escanerQrLauncher.launch(opciones)
    }

    private fun mostrarDialogoQuitarParihuela(codigoParihuela: String) {
        val dialogo = ConfirmarDespachoDialogFragment.nuevaInstancia(
            titulo = "Quitar parihuela del furgón",
            mensaje = "¿Desea quitar la parihuela $codigoParihuela escaneada por error? Volverá a estado SELLADA.",
            textoConfirmar = "Quitar",
            tipoAccion = ConfirmarDespachoDialogFragment.ACCION_QUITAR_PARIHUELA,
            codigoParihuela = codigoParihuela
        )
        dialogo.show(supportFragmentManager, ConfirmarDespachoDialogFragment.TAG)
    }

    private fun mostrarDialogoReiniciar() {
        val dialogo = ConfirmarDespachoDialogFragment.nuevaInstancia(
            titulo = "Reiniciar conteo de despacho",
            mensaje = "¿Desea reiniciar a 0 el conteo de parihuelas cargadas en este furgón?",
            textoConfirmar = "Reiniciar",
            tipoAccion = ConfirmarDespachoDialogFragment.ACCION_REINICIAR
        )
        dialogo.show(supportFragmentManager, ConfirmarDespachoDialogFragment.TAG)
    }

    private fun mostrarDialogoFinalizar() {
        val total = despachoViewModel.conteoParihuelasCargadas
        val placa = despachoViewModel.estadoDespacho.value.placaFurgon
            .ifBlank { DespachoViewModel.PLACA_POR_DEFECTO }
        val dialogo = ConfirmarDespachoDialogFragment.nuevaInstancia(
            titulo = "Finalizar carga del furgón",
            mensaje = "Se han validado $total parihuela(s) para el furgón $placa. ¿Desea confirmar y salir?",
            textoConfirmar = "Confirmar",
            tipoAccion = ConfirmarDespachoDialogFragment.ACCION_FINALIZAR
        )
        dialogo.show(supportFragmentManager, ConfirmarDespachoDialogFragment.TAG)
    }

    companion object {
        const val EXTRA_PLACA_FURGON = "com.agrovalle.cosecha.EXTRA_PLACA_FURGON"
        const val EXTRA_OPERADOR = "com.agrovalle.cosecha.EXTRA_OPERADOR"

        fun newIntent(
            context: Context,
            placaFurgon: String = DespachoViewModel.PLACA_POR_DEFECTO,
            operador: String = ""
        ): Intent {
            return Intent(context, DespachoActivity::class.java).apply {
                putExtra(EXTRA_PLACA_FURGON, placaFurgon)
                putExtra(EXTRA_OPERADOR, operador)
            }
        }
    }
}
