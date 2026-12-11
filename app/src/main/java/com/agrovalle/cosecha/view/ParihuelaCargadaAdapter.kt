package com.agrovalle.cosecha.view

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.agrovalle.cosecha.data.repository.RegistroCargaParihuela
import com.agrovalle.cosecha.databinding.ItemParihuelaCargadaBinding

/**
 * ViewHolder de una parihuela cargada al furgón (patrón ViewBinding + RecyclerView del curso).
 */
class ParihuelaCargadaHolder(
    private val binding: ItemParihuelaCargadaBinding
) : RecyclerView.ViewHolder(binding.root) {

    fun vincular(
        registro: RegistroCargaParihuela,
        alSolicitarQuitar: (String) -> Unit
    ) {
        binding.apply {
            tvCodigoParihuelaItem.text = registro.codigoParihuela
            tvDetalleParihuelaItem.text =
                "${registro.variedad} • ${registro.cuartel} • ${registro.conteoJabas} jabas"
            btnQuitarParihuela.setOnClickListener {
                alSolicitarQuitar(registro.codigoParihuela)
            }
        }
    }
}

/**
 * Adaptador para la lista de parihuelas cargadas en [DespachoActivity] (AGV-018).
 */
class ParihuelaCargadaAdapter(
    private val parihuelas: List<RegistroCargaParihuela>,
    private val alSolicitarQuitar: (String) -> Unit
) : RecyclerView.Adapter<ParihuelaCargadaHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ParihuelaCargadaHolder {
        val inflater = LayoutInflater.from(parent.context)
        val binding = ItemParihuelaCargadaBinding.inflate(inflater, parent, false)
        return ParihuelaCargadaHolder(binding)
    }

    override fun onBindViewHolder(holder: ParihuelaCargadaHolder, position: Int) {
        val registro = parihuelas[position]
        holder.vincular(registro, alSolicitarQuitar)
    }

    override fun getItemCount(): Int = parihuelas.size
}
