package com.agrovalle.cosecha.view

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.agrovalle.cosecha.R
import com.agrovalle.cosecha.data.repository.EstadoRegistroSincronizacion
import com.agrovalle.cosecha.data.repository.RegistroSincronizacion
import com.agrovalle.cosecha.databinding.ItemRegistroSincronizacionBinding

/**
 * ViewHolder de un registro de sincronización (patrón RecyclerView + ViewBinding del curso).
 */
class RegistroSincronizacionHolder(
    private val binding: ItemRegistroSincronizacionBinding
) : RecyclerView.ViewHolder(binding.root) {

    fun vincular(registro: RegistroSincronizacion) {
        val context = binding.root.context
        binding.apply {
            tvTipoRegistroSync.text = registro.tipoEntidad
            tvReferenciaRegistroSync.text = registro.referencia
            tvEstadoRegistroSync.text = registro.estado.name

            val colorEstado = when (registro.estado) {
                EstadoRegistroSincronizacion.PENDIENTE ->
                    ContextCompat.getColor(context, R.color.color_warning)
                EstadoRegistroSincronizacion.SUBIDO ->
                    ContextCompat.getColor(context, R.color.color_success)
                EstadoRegistroSincronizacion.FALLIDO ->
                    ContextCompat.getColor(context, R.color.color_error)
            }
            tvEstadoRegistroSync.setTextColor(colorEstado)

            if (!registro.ultimoError.isNullOrBlank()) {
                tvErrorRegistroSync.visibility = View.VISIBLE
                tvErrorRegistroSync.text = "Error: ${registro.ultimoError}"
            } else {
                tvErrorRegistroSync.visibility = View.GONE
            }
        }
    }
}

/**
 * Adaptador para la lista de registros de sincronización en [CierreSincronizacionActivity].
 */
class RegistroSincronizacionAdapter(
    private val registros: List<RegistroSincronizacion>
) : RecyclerView.Adapter<RegistroSincronizacionHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RegistroSincronizacionHolder {
        val inflater = LayoutInflater.from(parent.context)
        val binding = ItemRegistroSincronizacionBinding.inflate(inflater, parent, false)
        return RegistroSincronizacionHolder(binding)
    }

    override fun onBindViewHolder(holder: RegistroSincronizacionHolder, position: Int) {
        holder.vincular(registros[position])
    }

    override fun getItemCount(): Int = registros.size
}
