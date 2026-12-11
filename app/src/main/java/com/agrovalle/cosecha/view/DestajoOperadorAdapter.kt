package com.agrovalle.cosecha.view

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.agrovalle.cosecha.databinding.ItemDestajoOperadorBinding
import com.agrovalle.cosecha.util.FilaDestajoOperador
import java.util.Locale

/**
 * ViewHolder para una fila de destajo por operador (patrón RecyclerView + ViewBinding S09).
 */
class DestajoOperadorHolder(
    private val binding: ItemDestajoOperadorBinding
) : RecyclerView.ViewHolder(binding.root) {

    fun vincular(fila: FilaDestajoOperador) {
        binding.apply {
            tvOperadorDestajo.text = fila.operador
            val cuadrillaTxt = fila.cuadrilla.ifBlank { "Sin cuadrilla" }
            tvDetalleDestajo.text =
                "$cuadrillaTxt • ${fila.totalJabas} jabas • " +
                    "${String.format(Locale.US, "%.2f", fila.totalKilosNetos)} kg • " +
                    "${fila.totalParihuelas} parihuela(s)"
            tvMontoDestajoItem.text = "S/ ${String.format(Locale.US, "%.2f", fila.montoDestajo)}"
        }
    }
}

/**
 * Adaptador para mostrar el destajo consolidado por operador en [ReporteCierreDiarioActivity].
 */
class DestajoOperadorAdapter(
    private val filas: List<FilaDestajoOperador>
) : RecyclerView.Adapter<DestajoOperadorHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DestajoOperadorHolder {
        val inflater = LayoutInflater.from(parent.context)
        val binding = ItemDestajoOperadorBinding.inflate(inflater, parent, false)
        return DestajoOperadorHolder(binding)
    }

    override fun onBindViewHolder(holder: DestajoOperadorHolder, position: Int) {
        holder.vincular(filas[position])
    }

    override fun getItemCount(): Int = filas.size
}
