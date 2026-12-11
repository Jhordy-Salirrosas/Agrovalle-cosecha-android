package com.agrovalle.cosecha.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.agrovalle.cosecha.util.FirmaUtil

/**
 * Vista personalizada con Canvas propio para capturar la firma manuscrita del responsable (AGV-012 / AGV-017).
 */
class LienzoFirmaView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trazos: Path = Path()
    private val pincel: Paint = Paint().apply {
        color = Color.parseColor("#1A1C19")
        isAntiAlias = true
        strokeWidth = 6f
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    private var tieneDibujo: Boolean = false
    private var alCambiarFirma: ((Boolean) -> Unit)? = null

    fun asignarEscuchadorCambio(escuchador: (Boolean) -> Unit) {
        alCambiarFirma = escuchador
    }

    fun tieneTrazos(): Boolean = tieneDibujo

    fun limpiarFirma() {
        trazos.reset()
        tieneDibujo = false
        invalidate()
        alCambiarFirma?.invoke(false)
    }

    /**
     * Registra un trazo lineal de forma programática (útil para pruebas o trazos asistidos).
     */
    fun agregarTrazo(xInicio: Float, yInicio: Float, xFin: Float, yFin: Float) {
        trazos.moveTo(xInicio, yInicio)
        trazos.lineTo(xFin, yFin)
        tieneDibujo = true
        invalidate()
        alCambiarFirma?.invoke(true)
    }

    /**
     * Exporta la firma dibujada a un [Bitmap] con fondo blanco, o `null` si el lienzo está vacío.
     */
    fun exportarBitmap(anchoPorDefecto: Int = 480, altoPorDefecto: Int = 220): Bitmap? {
        if (!tieneDibujo) return null
        val anchoFinal = if (width > 0) width else anchoPorDefecto
        val altoFinal = if (height > 0) height else altoPorDefecto
        val bitmap = Bitmap.createBitmap(anchoFinal, altoFinal, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.drawPath(trazos, pincel)
        return bitmap
    }

    /**
     * Exporta la firma dibujada en formato PNG codificado en Base64, o `null` si está vacía.
     */
    fun exportarBase64(): String? {
        val bitmap = exportarBitmap() ?: return null
        return FirmaUtil.bitmapABase64Png(bitmap)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.WHITE)
        canvas.drawPath(trazos, pincel)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                trazos.moveTo(x, y)
                trazos.lineTo(x + 0.5f, y + 0.5f)
                tieneDibujo = true
                invalidate()
                alCambiarFirma?.invoke(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                trazos.lineTo(x, y)
                tieneDibujo = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }
}
