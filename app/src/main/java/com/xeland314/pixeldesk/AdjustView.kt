package com.xeland314.pixeldesk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/** Encima del inicio, para ajustar un widget: un tirador por lado y sus opciones. */
@SuppressLint("ViewConstructor")
class AdjustView(context: Context, private val style: Style, private val actions: Actions) : FrameLayout(context) {
    interface Actions {
        /** Intenta dejar el widget en [to] con ese tamaño; false si no cabe. */
        fun resize(from: Spot, to: Spot, w: Int, h: Int): Boolean
        fun pixelate(at: Spot, on: Boolean)
        fun configure(at: Spot)
        fun cellsRect(at: Spot, w: Int, h: Int): Rect
    }

    private val paint = Paint()
    private var at: Spot? = null
    private var now = Widget(0, 1, 1)
    private var least = Widgets.Span(1, 1)
    private var wide = false               // si se deja estirar a lo ancho
    private var tall = false
    private var side = -1                  // lado que se arrastra
    private val pixelate: Button = pixelButton(context, style, R.string.pixelate) {
        now = now.copy(pixel = !now.pixel)
        at?.let { actions.pixelate(it, now.pixel) }
        name()
    }
    private val options = pixelButton(context, style, R.string.options) { at?.let(actions::configure) }
    private val bar = LinearLayout(context)

    val isOpen get() = at != null

    init {
        setWillNotDraw(false)
        visibility = GONE
        for (b in listOf(pixelate, options, pixelButton(context, style, R.string.done, ::close))) {
            bar.addView(b, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(2 * style.u, 0, 2 * style.u, 0) })
        }
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (Build.VERSION.SDK_INT < 28) pixelate.visibility = GONE
    }

    fun setBars(top: Int) = setPadding(2 * style.u, style.snapUp(top) + 4 * style.u, 2 * style.u, 0)

    fun open(at: Spot, widget: Widget, least: Widgets.Span, wide: Boolean, tall: Boolean, configurable: Boolean) {
        this.at = at
        now = widget
        this.least = least
        this.wide = wide
        this.tall = tall
        options.visibility = if (configurable) VISIBLE else GONE
        name()
        visibility = VISIBLE
        invalidate()
    }

    fun close() {
        at = null
        visibility = GONE
    }

    private fun name() { pixelate.setText(if (now.pixel) R.string.unpixelate else R.string.pixelate) }

    private fun area() = actions.cellsRect(at!!, now.w, now.h)

    /** Centro de cada tirador: izquierda, arriba, derecha y abajo. */
    private fun handles(r: Rect) = listOf(r.left to r.centerY(), r.centerX() to r.top, r.right to r.centerY(), r.centerX() to r.bottom)
    private fun usable(i: Int) = if (i % 2 == 0) wide else tall

    @SuppressLint("ClickableViewAccessibility")      // solo arrastres y tocar fuera
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val at = at ?: return false
        val reach = 12 * style.u
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val r = area()
                side = handles(r).withIndex().indexOfFirst { (i, p) -> usable(i) && abs(ev.x - p.first) < reach && abs(ev.y - p.second) < reach }
                if (side < 0 && !r.contains(ev.x.toInt(), ev.y.toInt())) close()
            }
            MotionEvent.ACTION_MOVE -> if (side >= 0) pull(at, ev.x, ev.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> side = -1
        }
        return true
    }

    /** Lleva el lado que se arrastra al hueco más cercano al dedo. */
    private fun pull(at: Spot, x: Float, y: Float) {
        val r = area()
        val dx = { edge: Int -> ((x - edge) / style.cellW).roundToInt() }
        val dy = { edge: Int -> ((y - edge) / style.cellH).roundToInt() }
        var to = at
        var w = now.w
        var h = now.h
        when (side) {
            0 -> { val d = dx(r.left).coerceAtMost(w - least.w); to = at.copy(x = at.x + d); w -= d }
            1 -> { val d = dy(r.top).coerceAtMost(h - least.h); to = at.copy(y = at.y + d); h -= d }
            2 -> w = (w + dx(r.right)).coerceAtLeast(least.w)
            3 -> h = (h + dy(r.bottom)).coerceAtLeast(least.h)
        }
        if ((to == at && w == now.w && h == now.h) || !actions.resize(at, to, w, h)) return
        this.at = to
        now = now.copy(w = w, h = h)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (at == null) return
        val u = style.u
        val r = area()
        paint.color = style.accent
        for (e in listOf(Rect(r.left, r.top, r.right, r.top + u), Rect(r.left, r.bottom - u, r.right, r.bottom), Rect(r.left, r.top, r.left + u, r.bottom), Rect(r.right - u, r.top, r.right, r.bottom))) canvas.drawRect(e, paint)
        handles(r).forEachIndexed { i, (x, y) ->
            if (!usable(i)) return@forEachIndexed
            val cx = style.snap(x.coerceIn(3 * u, width - 3 * u))
            val cy = style.snap(y)
            paint.color = style.outline
            canvas.drawRect(Rect(cx - 4 * u, cy - 4 * u, cx + 4 * u, cy + 4 * u), paint)
            paint.color = style.accent
            canvas.drawRect(Rect(cx - 3 * u, cy - 3 * u, cx + 3 * u, cy + 3 * u), paint)
        }
    }
}
