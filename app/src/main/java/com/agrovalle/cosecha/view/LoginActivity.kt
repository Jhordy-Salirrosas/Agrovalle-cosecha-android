package com.agrovalle.cosecha.view

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.agrovalle.cosecha.databinding.ActivityLoginBinding
import com.agrovalle.cosecha.util.SesionTurno
import com.agrovalle.cosecha.viewmodel.LoginViewModel

/**
 * Pantalla 01 - Login / Seleccion de Rol (NavGraph Sprint 1).
 * Configura el turno (rol, jornada y fundo) y lo guarda en la sesion compartida
 * [SesionTurno], de modo que todas las pantallas lo conserven.
 *
 * Las posiciones de los Spinners viven en el SavedStateHandle de
 * [LoginViewModel]: la Activity ya no guarda estado en onSaveInstanceState.
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginBinding
    private val viewModel: LoginViewModel by viewModels()

    /**
     * Al restaurar las posiciones, `setSelection` dispara `onItemSelected` y
     * machacaria el SavedStateHandle antes de terminar de pintar. Mientras este
     * en `true` se ignoran esos eventos automaticos.
     */
    private var ignorarSeleccionInicial = true

    private var sesionExpiradaPor401: Boolean = false

    companion object {
        const val ROL_CAPATAZ = SesionTurno.ROL_CAPATAZ
        const val ROL_ASISTENTE = SesionTurno.ROL_ASISTENTE
        const val EXTRA_SESION_EXPIRADA = "com.agrovalle.cosecha.EXTRA_SESION_EXPIRADA"
        const val EXTRA_MENSAJE_EXPIRACION = "com.agrovalle.cosecha.EXTRA_MENSAJE_EXPIRACION"

        fun newIntentSesionExpirada(
            context: android.content.Context,
            mensaje: String = "Sesión expirada (401). Ingrese un token JWT vigente; la cola pendiente no se perdió."
        ): Intent {
            return Intent(context, LoginActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(EXTRA_SESION_EXPIRADA, true)
                putExtra(EXTRA_MENSAJE_EXPIRACION, mensaje)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        configurarAvisoExpiracion()
        configurarSpinners()
        configurarBotonIniciar()
        restaurarSeleccion()
    }

    private fun configurarAvisoExpiracion() {
        sesionExpiradaPor401 = intent.getBooleanExtra(EXTRA_SESION_EXPIRADA, false)
        if (sesionExpiradaPor401) {
            val mensaje = intent.getStringExtra(EXTRA_MENSAJE_EXPIRACION)
                ?: getString(com.agrovalle.cosecha.R.string.login_aviso_sesion_expirada)
            binding.cardAvisoSesionExpirada.visibility = View.VISIBLE
            binding.tvAvisoSesionExpirada.text = mensaje
        } else {
            binding.cardAvisoSesionExpirada.visibility = View.GONE
        }
    }

    private fun configurarSpinners() {
        binding.spnRol.adapter = crearAdapter(viewModel.roles)
        binding.spnJornada.adapter = crearAdapter(viewModel.jornadas)
        binding.spnFundo.adapter = crearAdapter(viewModel.fundos)

        binding.spnRol.onItemSelectedListener = selectorPara { posicion ->
            viewModel.posicionRol = posicion
        }
        binding.spnJornada.onItemSelectedListener = selectorPara { posicion ->
            viewModel.posicionJornada = posicion
        }
        binding.spnFundo.onItemSelectedListener = selectorPara { posicion ->
            viewModel.posicionFundo = posicion
        }
    }

    private fun crearAdapter(opciones: List<String>): ArrayAdapter<String> =
        ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, opciones)

    /** Listener que ignora el primer evento automatico del arranque/restauracion. */
    private fun selectorPara(onCambio: (Int) -> Unit) =
        object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                if (ignorarSeleccionInicial) return
                onCambio(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

    /** Pinta en los Spinners las posiciones recuperadas del SavedStateHandle. */
    private fun restaurarSeleccion() {
        binding.spnRol.setSelection(viewModel.posicionRol)
        binding.spnJornada.setSelection(viewModel.posicionJornada)
        binding.spnFundo.setSelection(viewModel.posicionFundo)
        if (viewModel.usuarioSesion.isNotBlank()) {
            binding.etUsuarioSesion.setText(viewModel.usuarioSesion)
        }
        if (viewModel.tokenJwtIngresado.isNotBlank()) {
            binding.etTokenJwt.setText(viewModel.tokenJwtIngresado)
        }

        // A partir de aqui el usuario ya manda: los cambios cuentan.
        ignorarSeleccionInicial = false
    }

    private fun configurarBotonIniciar() {
        binding.btnIniciarTurno.setOnClickListener {
            sincronizarPosiciones()
            val usuario = binding.etUsuarioSesion.text?.toString().orEmpty()
            val tokenJwt = binding.etTokenJwt.text?.toString().orEmpty()
            val almacenToken = com.agrovalle.cosecha.data.local.AlmacenTokenJwtSeguro(this)

            val resultadoToken = viewModel.validarYGuardarTokenJwt(
                tokenJwt = tokenJwt,
                usuario = usuario,
                exigirTokenObligatorio = sesionExpiradaPor401,
                almacenToken = almacenToken
            )
            if (resultadoToken is LoginViewModel.ResultadoValidacionTokenJwt.Invalido) {
                binding.tilTokenJwt.error = resultadoToken.mensaje
                com.agrovalle.cosecha.util.FeedbackUtil.ejecutarFeedbackConfirmacion(this, esAlerta = true)
                return@setOnClickListener
            }

            binding.tilTokenJwt.error = null
            viewModel.iniciarTurno()
            startActivity(Intent(this, MenuActivity::class.java))
        }
    }

    /**
     * Refresca el SavedStateHandle con lo que se ve en pantalla. Garantiza que
     * el turno iniciado coincida con la seleccion visible aunque el usuario haya
     * cambiado de Spinner sin disparar el listener.
     */
    private fun sincronizarPosiciones() {
        viewModel.posicionRol = binding.spnRol.selectedItemPosition
        viewModel.posicionJornada = binding.spnJornada.selectedItemPosition
        viewModel.posicionFundo = binding.spnFundo.selectedItemPosition
    }
}
