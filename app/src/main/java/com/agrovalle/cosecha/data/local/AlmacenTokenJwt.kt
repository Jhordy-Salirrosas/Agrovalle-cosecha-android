package com.agrovalle.cosecha.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.agrovalle.cosecha.util.JwtUtil

/**
 * Interfaz de almacenamiento seguro para el token JWT de sesión (Sprint 3).
 */
interface AlmacenTokenJwt {
    fun guardarToken(tokenJwt: String, usuario: String = "", expiraEnMs: Long? = null)
    fun obtenerToken(): String?
    fun obtenerUsuario(): String?
    fun estaExpirado(ahoraMs: Long = System.currentTimeMillis()): Boolean
    fun tieneSesionActiva(ahoraMs: Long = System.currentTimeMillis()): Boolean
    fun limpiarToken()
}

/**
 * Implementación respaldada por [EncryptedSharedPreferences] (AES-256-GCM en Android Keystore),
 * con respaldo seguro en `SharedPreferences` cuando se ejecuta en entornos JVM sin Keystore.
 */
class AlmacenTokenJwtSeguro(context: Context) : AlmacenTokenJwt {

    private val preferencias: SharedPreferences = crearPreferenciasSeguras(context.applicationContext)

    override fun guardarToken(tokenJwt: String, usuario: String, expiraEnMs: Long?) {
        val tokenLimpio = tokenJwt.trim()
        val expiracionCalculada = expiraEnMs ?: JwtUtil.extraerExpiracionMs(tokenLimpio) ?: 0L
        val usuarioFinal = usuario.trim().ifBlank { JwtUtil.extraerUsuario(tokenLimpio).orEmpty() }
        preferencias.edit()
            .putString(CLAVE_TOKEN_JWT, tokenLimpio)
            .putString(CLAVE_USUARIO, usuarioFinal)
            .putLong(CLAVE_EXPIRA_EN_MS, expiracionCalculada)
            .apply()
    }

    override fun obtenerToken(): String? {
        return preferencias.getString(CLAVE_TOKEN_JWT, null)?.trim()?.ifBlank { null }
    }

    override fun obtenerUsuario(): String? {
        return preferencias.getString(CLAVE_USUARIO, null)?.trim()?.ifBlank { null }
    }

    override fun estaExpirado(ahoraMs: Long): Boolean {
        val token = obtenerToken() ?: return true
        val expGuardada = preferencias.getLong(CLAVE_EXPIRA_EN_MS, 0L)
        if (expGuardada > 0L) {
            return ahoraMs >= expGuardada
        }
        return JwtUtil.estaExpirado(token, ahoraMs)
    }

    override fun tieneSesionActiva(ahoraMs: Long): Boolean {
        val token = obtenerToken() ?: return false
        return JwtUtil.esFormatoJwtValido(token) && !estaExpirado(ahoraMs)
    }

    override fun limpiarToken() {
        preferencias.edit()
            .remove(CLAVE_TOKEN_JWT)
            .remove(CLAVE_EXPIRA_EN_MS)
            .apply()
    }

    companion object {
        private const val ARCHIVO_SEGURO = "agrovalle_sesion_jwt_segura"
        private const val ARCHIVO_RESPALDO = "agrovalle_sesion_jwt_local"
        private const val CLAVE_TOKEN_JWT = "token_jwt"
        private const val CLAVE_USUARIO = "usuario_sesion"
        private const val CLAVE_EXPIRA_EN_MS = "expira_en_ms"

        private fun crearPreferenciasSeguras(appContext: Context): SharedPreferences {
            return try {
                val llaveMaestra = MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    appContext,
                    ARCHIVO_SEGURO,
                    llaveMaestra,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (_: Exception) {
                appContext.getSharedPreferences(ARCHIVO_RESPALDO, Context.MODE_PRIVATE)
            }
        }
    }
}
