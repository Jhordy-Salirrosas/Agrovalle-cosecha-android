package com.agrovalle.cosecha.view

import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment

/**
 * DialogFragment de confirmación para acciones de despacho (patrón S11).
 * Devuelve el resultado mediante FragmentResult con [CLAVE_SOLICITUD_CONFIRMACION].
 */
class ConfirmarDespachoDialogFragment : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val titulo = requireArguments().getString(ARG_TITULO).orEmpty()
        val mensaje = requireArguments().getString(ARG_MENSAJE).orEmpty()
        val textoConfirmar = requireArguments().getString(ARG_TEXTO_CONFIRMAR) ?: "Confirmar"
        val tipoAccion = requireArguments().getString(ARG_TIPO_ACCION).orEmpty()
        val codigoParihuela = requireArguments().getString(ARG_CODIGO_PARIHUELA).orEmpty()

        return AlertDialog.Builder(requireContext())
            .setTitle(titulo)
            .setMessage(mensaje)
            .setPositiveButton(textoConfirmar) { _, _ ->
                parentFragmentManager.setFragmentResult(
                    CLAVE_SOLICITUD_CONFIRMACION,
                    bundleOf(
                        CLAVE_CONFIRMADO to true,
                        CLAVE_TIPO_ACCION to tipoAccion,
                        CLAVE_CODIGO_PARIHUELA to codigoParihuela
                    )
                )
            }
            .setNegativeButton("Cancelar", null)
            .create()
    }

    companion object {
        const val TAG = "ConfirmarDespachoDialogFragment"
        const val CLAVE_SOLICITUD_CONFIRMACION = "clave_confirmacion_despacho"
        const val CLAVE_CONFIRMADO = "clave_confirmado"
        const val CLAVE_TIPO_ACCION = "clave_tipo_accion"
        const val CLAVE_CODIGO_PARIHUELA = "clave_codigo_parihuela"

        const val ACCION_REINICIAR = "ACCION_REINICIAR"
        const val ACCION_FINALIZAR = "ACCION_FINALIZAR"
        const val ACCION_QUITAR_PARIHUELA = "ACCION_QUITAR_PARIHUELA"
        const val ACCION_REGISTRAR_CONFORMIDAD = "ACCION_REGISTRAR_CONFORMIDAD"
        const val ACCION_GUARDAR_CIERRE_DIARIO = "ACCION_GUARDAR_CIERRE_DIARIO"

        private const val ARG_TITULO = "arg_titulo"
        private const val ARG_MENSAJE = "arg_mensaje"
        private const val ARG_TEXTO_CONFIRMAR = "arg_texto_confirmar"
        private const val ARG_TIPO_ACCION = "arg_tipo_accion"
        private const val ARG_CODIGO_PARIHUELA = "arg_codigo_parihuela"

        fun nuevaInstancia(
            titulo: String,
            mensaje: String,
            textoConfirmar: String,
            tipoAccion: String,
            codigoParihuela: String = ""
        ): ConfirmarDespachoDialogFragment {
            return ConfirmarDespachoDialogFragment().apply {
                arguments = bundleOf(
                    ARG_TITULO to titulo,
                    ARG_MENSAJE to mensaje,
                    ARG_TEXTO_CONFIRMAR to textoConfirmar,
                    ARG_TIPO_ACCION to tipoAccion,
                    ARG_CODIGO_PARIHUELA to codigoParihuela
                )
            }
        }
    }
}
