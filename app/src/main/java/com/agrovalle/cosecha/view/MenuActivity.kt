package com.agrovalle.cosecha.view

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.agrovalle.cosecha.databinding.ActivityMenuBinding
import com.agrovalle.cosecha.util.SesionTurno

/**
 * Pantalla 02 - Menu principal (hub por rol).
 * Lee el rol/jornada/fundo desde la sesion compartida, no de Intents, para que
 * el estado del turno no se pierda al navegar entre pantallas.
 */
class MenuActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMenuBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMenuBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val rol = SesionTurno.rol.value ?: SesionTurno.ROL_CAPATAZ
        val jornada = SesionTurno.jornada.value ?: SesionTurno.JORNADA_MANANA_TXT
        val fundo = SesionTurno.fundo.value ?: "Fundo Principal Virú"

        configurarEncabezado(rol, jornada, fundo)
        configurarVisibilidadPorRol(rol)
        configurarNavegacion()
    }

    private fun configurarEncabezado(rol: String, jornada: String, fundo: String) {
        binding.tvRolActivo.text = "Operador: $rol"
        binding.tvDetalleTurno.text = "$jornada • $fundo"
    }

    private fun configurarVisibilidadPorRol(rol: String) {
        val esCapataz = rol == SesionTurno.ROL_CAPATAZ
        binding.layoutOpcionesCapataz.visibility = if (esCapataz) View.VISIBLE else View.GONE
        binding.layoutOpcionesAsistente.visibility = if (esCapataz) View.GONE else View.VISIBLE
    }

    private fun configurarNavegacion() {
        // Modulo Capataz
        binding.btnRegistrarAsistencia.setOnClickListener {
            startActivity(Intent(this, AsistenciaQRActivity::class.java))
        }
        binding.btnBuscarDni.setOnClickListener {
            startActivity(Intent(this, BusquedaDNIActivity::class.java))
        }

        // Modulo Asistente
        binding.btnContextoTurno.setOnClickListener {
            startActivity(Intent(this, ContextoAgronomicoActivity::class.java))
        }
        binding.btnRegistrarPesaje.setOnClickListener {
            startActivity(Intent(this, RegistrarPesajeActivity::class.java))
        }
        // AGV-015: acceso directo a la calibracion de tara (se habia perdido
        // en la refactorizacion; antes solo se llegaba por el flujo de pesaje).
        binding.btnCalibrarTara.setOnClickListener {
            startActivity(Intent(this, CalibrarTaraActivity::class.java))
        }

        // Sprint 2: Gestión de Parihuela, Incidencias, Panel y Consulta de Origen
        binding.btnParihuela.setOnClickListener {
            startActivity(Intent(this, ParihuelaActivity::class.java))
        }
        binding.btnIncidencias.setOnClickListener {
            startActivity(Intent(this, IncidenciasActivity::class.java))
        }
        binding.btnPanelCapataz.setOnClickListener {
            startActivity(Intent(this, PanelCapatazActivity::class.java))
        }
        binding.btnConsultaOrigen.setOnClickListener {
            startActivity(Intent(this, ConsultaOrigenActivity::class.java))
        }
        binding.btnCierreIngresosManuales.setOnClickListener {
            startActivity(Intent(this, CierreTurnoActivity::class.java))
        }
        binding.btnReclamosPeso.setOnClickListener {
            startActivity(Intent(this, ReclamosPesoActivity::class.java))
        }

        // Sprint 3: Despacho al Furgón (AGV-010) con Intent explícito newIntent()
        binding.btnDespachoFurgon.setOnClickListener {
            val rolActivo = SesionTurno.rol.value ?: SesionTurno.ROL_CAPATAZ
            val intentDespacho = DespachoActivity.newIntent(
                context = this,
                operador = rolActivo
            )
            startActivity(intentDespacho)
        }

        // Sprint 3: Cierre de Turno y Sincronización (AGV-013) con Intent explícito newIntent()
        binding.btnCierreSincronizacion.setOnClickListener {
            val rolActivo = SesionTurno.rol.value ?: SesionTurno.ROL_CAPATAZ
            val jornadaActiva = SesionTurno.jornada.value ?: SesionTurno.JORNADA_MANANA_TXT
            val fundoActivo = SesionTurno.fundo.value ?: "Fundo Principal Virú"
            val intentSync = CierreSincronizacionActivity.newIntent(
                context = this,
                operador = rolActivo,
                jornada = jornadaActiva,
                fundo = fundoActivo
            )
            startActivity(intentSync)
        }

        // Sprint 3: Reporte de Cierre Diario y CSV (AGV-014) con Intent explícito newIntent()
        binding.btnReporteCierreDiario.setOnClickListener {
            val rolActivo = SesionTurno.rol.value ?: SesionTurno.ROL_CAPATAZ
            val jornadaActiva = SesionTurno.jornada.value ?: SesionTurno.JORNADA_MANANA_TXT
            val fundoActivo = SesionTurno.fundo.value ?: "Fundo Principal Virú"
            val intentReporte = ReporteCierreDiarioActivity.newIntent(
                context = this,
                operador = rolActivo,
                jornada = jornadaActiva,
                fundo = fundoActivo
            )
            startActivity(intentReporte)
        }

        // Cerrar turno -> limpia token JWT (sin perder cola en Room) y vuelve a Login
        binding.btnCerrarTurno.setOnClickListener {
            SesionTurno.cerrar()
            com.agrovalle.cosecha.data.local.AlmacenTokenJwtSeguro(this).limpiarToken()
            val intent = Intent(this, LoginActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(intent)
            finish()
        }
    }
}
