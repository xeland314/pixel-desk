package com.xeland314.pixeldesk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.Rect
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.abs

/**
 * Un widget colgado en la pared, con su marco. [content] es lo que dibuja la
 * otra app, o null si ahora no está; [onSize] avisa de lo que mide por dentro.
 */
@SuppressLint("ViewConstructor")
class WidgetFrame(
    context: Context, private val style: Style, private val content: View?, private val onSize: (Int, Int) -> Unit,
) : ViewGroup(context) {
    /** Pixelado: se dibuja a la resolución de la escena. Necesita Android 9. */
    var pixel = false
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint()
    private val text = style.paint(style.term, style.termSize)
    private val inner = Rect()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var held = false
    private val hold = Runnable {
        if (performLongClick()) {
            held = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    /** Dónde se sujetó al mantenerlo pulsado. */
    val grabX get() = downX.toInt()
    val grabY get() = downY.toInt()

    init {
        setWillNotDraw(false)
        if (content != null) addView(content)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val i = inset(style)
        val before = Rect(inner)
        inner.set(i, i, r - l - i, b - t - i)
        content?.measure(MeasureSpec.makeMeasureSpec(inner.width(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(inner.height(), MeasureSpec.EXACTLY))
        content?.layout(inner.left, inner.top, inner.right, inner.bottom)
        if (content != null && (inner.width() != before.width() || inner.height() != before.height())) onSize(inner.width(), inner.height())
    }

    // ── Mantener pulsado, también sobre los botones del widget ──
    private fun watch(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                held = false
                postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(hold)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        watch(ev)
        return held
    }

    @SuppressLint("ClickableViewAccessibility")      // el marco no tiene clic propio
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        // El ACTION_DOWN ya pasó por onInterceptTouchEvent.
        if (ev.actionMasked != MotionEvent.ACTION_DOWN) watch(ev)
        return true
    }

    /** Una lista del widget que se desplaza se queda con el gesto: ya no es pulsación larga. */
    override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
        if (disallow) removeCallbacks(hold)
        super.requestDisallowInterceptTouchEvent(disallow)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hold)
        super.onDetachedFromWindow()
    }

    // ── Dibujo ──
    override fun onDraw(canvas: Canvas) {
        val u = style.u
        val w = width
        val h = height
        box(canvas, 2 * u, u, w - 2 * u, h - u, style.outline)
        box(canvas, u, 2 * u, w - u, h - 2 * u, style.outline)
        box(canvas, 2 * u, 2 * u, w - 2 * u, h - 2 * u, style.rust)
        box(canvas, 2 * u, 2 * u, w - 2 * u, 3 * u, style.orange)
        box(canvas, 3 * u, 3 * u, w - 3 * u, h - 3 * u, style.outline)
        box(canvas, inner.left, inner.top, inner.right, inner.bottom, style.panel)
        if (content == null) {
            text.color = style.muted
            canvas.drawText(contentDescription?.toString().orEmpty(), w / 2f, h / 2f + style.termSize / 3, text)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        val view = content ?: return
        val w = inner.width() / style.u
        val h = inner.height() / style.u
        if (!pixel || Build.VERSION.SDK_INT < 28 || w <= 0 || h <= 0) return super.dispatchDraw(canvas)
        // Por un Picture, que admite las imágenes que solo viven en la GPU.
        val picture = Picture()
        val c = picture.beginRecording(w, h)
        c.scale(1f / style.u, 1f / style.u)
        view.draw(c)
        picture.endRecording()
        canvas.drawBitmap(Bitmap.createBitmap(picture, w, h, Bitmap.Config.HARDWARE), null, inner, paint)
    }

    /** Pixelado, lo que cambie dentro obliga a repetir la reducción. */
    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        if (pixel) invalidate()
    }

    private fun box(c: Canvas, l: Int, t: Int, r: Int, b: Int, color: Int) {
        paint.color = color
        c.drawRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat(), paint)
    }

    companion object {
        /** Del borde del hueco al contenido: un píxel de aire y tres de marco. */
        fun inset(style: Style) = 4 * style.u
    }
}
