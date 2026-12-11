package com.agrovalle.cosecha.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream

/**
 * Utilidades para convertir firmas dibujadas en Canvas entre [Bitmap] y Base64 PNG.
 */
object FirmaUtil {

    fun bitmapABase64Png(bitmap: Bitmap): String {
        val salida = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, salida)
        return Base64.encodeToString(salida.toByteArray(), Base64.NO_WRAP)
    }

    private val PATRON_BASE64 = Regex("^[A-Za-z0-9+/=\\r\\n]+$")

    fun base64ABitmap(firmaBase64: String?): Bitmap? {
        if (!esFirmaBase64Valida(firmaBase64)) return null
        return try {
            val bytes = Base64.decode(firmaBase64!!.trim(), Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun esFirmaBase64Valida(firmaBase64: String?): Boolean {
        val limpia = firmaBase64?.trim().orEmpty()
        if (limpia.isEmpty() || !PATRON_BASE64.matches(limpia)) return false
        return try {
            val bytes = Base64.decode(limpia, Base64.DEFAULT)
            bytes.isNotEmpty()
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}
