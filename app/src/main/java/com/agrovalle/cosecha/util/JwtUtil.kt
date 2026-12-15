package com.agrovalle.cosecha.util

import android.util.Base64
import org.json.JSONObject

/**
 * Utilidad para validar formato JWT (header.payload.signature) y verificar expiración (`exp`).
 * No contiene claves ni secretos reales.
 *
 * Usa `android.util.Base64` (disponible desde API 1) en vez de `java.util.Base64`
 * (que requiere API 26) para ser compatible con `minSdk = 24` de la app.
 */
object JwtUtil {

    private const val BASE64_URL_FLAGS: Int = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

    fun esFormatoJwtValido(token: String?): Boolean {
        val limpio = token?.trim().orEmpty()
        if (limpio.isEmpty()) return false
        val partes = limpio.split(".")
        if (partes.size != 3) return false
        if (partes.any { it.isBlank() }) return false
        return decodificarPayloadJson(limpio) != null
    }

    fun extraerExpiracionMs(token: String?): Long? {
        val payload = decodificarPayloadJson(token) ?: return null
        if (!payload.has("exp")) return null
        val expSegundos = payload.optLong("exp", -1L)
        if (expSegundos <= 0L) return null
        return expSegundos * 1000L
    }

    fun extraerUsuario(token: String?): String? {
        val payload = decodificarPayloadJson(token) ?: return null
        return payload.optString("sub", "").trim().ifBlank { null }
    }

    fun estaExpirado(token: String?, ahoraMs: Long = System.currentTimeMillis()): Boolean {
        val expMs = extraerExpiracionMs(token) ?: return false
        return ahoraMs >= expMs
    }

    /**
     * Construye un JWT estructuralmente válido (algoritmo `none`, sin clave secreta)
     * pensado únicamente para pruebas unitarias.
     */
    fun construirJwtDePrueba(
        usuario: String,
        rol: String,
        expiraEnEpochSegundos: Long
    ): String {
        val header = codificarBase64Url("""{"alg":"none","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val payload = codificarBase64Url(
            """{"sub":"$usuario","rol":"$rol","exp":$expiraEnEpochSegundos}""".toByteArray(Charsets.UTF_8)
        )
        val firmaSimulada = codificarBase64Url("firma-prueba".toByteArray(Charsets.UTF_8))
        return "$header.$payload.$firmaSimulada"
    }

    private fun codificarBase64Url(bytes: ByteArray): String =
        Base64.encodeToString(bytes, BASE64_URL_FLAGS)

    private fun decodificarPayloadJson(token: String?): JSONObject? {
        val limpio = token?.trim().orEmpty()
        val partes = limpio.split(".")
        if (partes.size != 3) return null
        return try {
            val bytes = Base64.decode(partes[1], BASE64_URL_FLAGS)
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }
}
