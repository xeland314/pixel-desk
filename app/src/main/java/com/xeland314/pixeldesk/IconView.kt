package com.xeland314.pixeldesk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Point
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.text.TextPaint
import android.text.TextUtils
import android.view.View

/** Una app o carpeta: su icono y, en la cuadrícula, su nombre. */
@SuppressLint("ViewConstructor")
class IconView(context: Context, private val style: Style, private val named: Boolean, private val halo: Boolean) : View(context) {
    private val text = TextPaint(style.paint(style.term, style.termSize))
    private val edge = android.graphics.Paint()
    private val fill = android.graphics.Paint()
    private val dst = Rect()
    private var name = ""
    private var label: CharSequence = ""      // el nombre, recortado a lo que cabe
    private var icon: Icon? = null
    private var work = false

    fun show(app: App) = show(app.label, app.icon, app.work)

    fun show(name: String, icon: Icon?, work: Boolean = false) {
        this.name = name
        this.icon = icon
        this.work = work
        contentDescription = name
        label = ""
        invalidate()
    }

    init {
        isClickable = true
        isFocusable = true
        isLongClickable = true
        defaultFocusHighlightEnabled = false
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { label = "" }

    override fun onDraw(canvas: Canvas) {
        val u = style.u
        val lit = isPressed || isFocused
        val x = iconLeft()
        // Al pulsar salta un píxel y se contornea en naranja, como en la escena.
        drawIcon(canvas, x, if (lit) 0 else u, lit)
        if (!named) return
        if (label.isEmpty()) label = TextUtils.ellipsize(name, text, (width - 2 * u).toFloat(), TextUtils.TruncateAt.END)
        val cx = (width / 2).toFloat()
        val base = (u + style.icon + 3 * u - text.ascent().toInt()).toFloat()
        if (halo) {
            // Borde duro alrededor de la letra: se lee sobre cualquier parte de la escena.
            text.color = style.halo
            val d = (style.termSize / 16).toInt()
            for (dx in -d..d step d) for (dy in -d..d step d) canvas.drawText(label, 0, label.length, cx + dx, base + dy, text)
        }
        text.color = if (lit) style.accent else style.ink
        canvas.drawText(label, 0, label.length, cx, base, text)
    }

    private fun iconLeft() = style.snap(left + (width - style.icon) / 2) - left

    private fun drawIcon(canvas: Canvas, x: Int, y: Int, lit: Boolean) {
        dst.set(x, y, x + style.icon, y + style.icon)
        val icon = icon
        if (icon == null) {
            fill.color = style.line
            dst.inset(2 * style.u, 2 * style.u)
            canvas.drawRect(dst, fill)
            return
        }
        edge.colorFilter = PorterDuffColorFilter(if (lit) style.accent else style.outline, PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(icon.edge, null, dst, edge)
        canvas.drawBitmap(icon.art, null, dst, null)
        if (work) {
            val s = 6 * style.u
            fill.color = style.outline
            canvas.drawRect((dst.right - s).toFloat(), (dst.bottom - s).toFloat(), dst.right.toFloat(), dst.bottom.toFloat(), fill)
            fill.color = style.work
            canvas.drawRect((dst.right - s + style.u).toFloat(), (dst.bottom - s + style.u).toFloat(),
                (dst.right - style.u).toFloat(), (dst.bottom - style.u).toFloat(), fill)
        }
    }

    /** Sombra del arrastre: solo el icono, sujeto por el centro. */
    fun shadow() = object : DragShadowBuilder(this) {
        override fun onProvideShadowMetrics(size: Point, touch: Point) {
            size.set(style.icon, style.icon)
            touch.set(style.icon / 2, style.icon / 2)
        }
        override fun onDrawShadow(canvas: Canvas) = drawIcon(canvas, 0, 0, true)
    }
}

/**
 * Lo que se arrastra: sale del hueco [from], o del cajón de apps si es null;
 * con [inside], de dentro de la carpeta de ese hueco. [app] es null si es una
 * carpeta entera o un widget, que además recuerda por dónde se sujetó.
 */
class Drag(val item: Item, val app: App?, val from: Spot?, val inside: Boolean = false, val grabX: Int = 0, val grabY: Int = 0)
