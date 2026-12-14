package com.xeland314.pixeldesk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.DragEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.abs

/** El inicio: cuadrícula y dock sobre el fondo. */
@SuppressLint("ViewConstructor")
class HomeView(context: Context, private val style: Style, private val actions: Actions) : ViewGroup(context) {
    interface Actions {
        fun launch(app: App, from: View)
        fun openDrawer()
        fun drop(drag: Drag, to: Spot)
        fun remove(drag: Drag)
        fun info(app: App)
        /** Ya se sabe cuántas filas caben. */
        fun onRows(rows: Int)
    }

    private val bars = Rect()
    private val handle = object : View(context) {
        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            // Flecha hacia arriba, en escalones.
            val u = style.u.toFloat()
            val cx = style.snap(width / 2).toFloat()
            for ((color, dy) in listOf(style.halo to u, style.ink to 0f)) {
                paint.color = if ((isPressed || isFocused) && color == style.ink) style.accent else color
                for (i in 0..3) for (s in intArrayOf(-1, 1)) {
                    val x = cx + s * i * u
                    val y = height / 2 + (i - 2) * u + dy
                    canvas.drawRect(x, y, x + u, y + u, paint)
                }
            }
        }
    }.apply {
        isClickable = true
        isFocusable = true
        defaultFocusHighlightEnabled = false
        contentDescription = context.getString(R.string.open_drawer)
        setOnClickListener { actions.openDrawer() }
    }
    private val paint = Paint()
    private val text = style.paint(style.display, style.displaySize)
    private val spots = HashMap<View, Spot>()
    private val zones = listOf(R.string.remove to Rect(), R.string.info to Rect())
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 2
    private var downX = 0f
    private var downY = 0f
    private var swiped = false
    private var rows = 0

    private var drag: Drag? = null
    private var over: Any? = null          // Spot o Int (zona) bajo el dedo

    init {
        setWillNotDraw(false)
        isLongClickable = true
        addView(handle)
    }

    fun setBars(l: Int, t: Int, r: Int, b: Int) {
        bars.set(l, t, r, b)
        requestLayout()
    }

    fun show(slots: Slots, apps: Map<String, App>) {
        for (v in spots.keys) removeView(v)
        spots.clear()
        for ((spot, key) in slots.items) {
            val app = apps[key] ?: continue
            val v = IconView(context, style, named = !spot.dock, halo = true)
            v.app = app
            v.setOnClickListener { actions.launch(app, v) }
            v.setOnLongClickListener { v.startDragAndDrop(null, v.shadow(), Drag(app, spot), 0) }
            spots[v] = spot
            addView(v)
        }
        requestLayout()
    }

    // ── Colocación ──
    private val dockTop get() = style.snap(height - bars.bottom - style.icon - 8 * style.u)
    private val gridTop get() = style.snapUp(bars.top + 4 * style.u)
    private val handleH get() = 12 * style.u
    private val gridBottom get() = dockTop - handleH

    private fun rect(s: Spot, out: Rect = Rect()): Rect {
        val x = s.x * style.cellW
        // Las filas se cuentan desde abajo del todo, pegadas al dock.
        val y = if (s.dock) dockTop else gridBottom - (rows - s.y) * style.cellH
        out.set(x, y, x + style.cellW, y + if (s.dock) style.icon + 2 * style.u else style.cellH)
        return out
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val n = ((gridBottom - gridTop) / style.cellH).coerceAtLeast(1)
        if (n != rows) {
            rows = n
            post { actions.onRows(n) }
        }
        val rc = Rect()
        for ((v, s) in spots) rect(s, rc).let { v.place(it) }
        handle.place(Rect(width / 2 - style.cellW / 2, gridBottom, width / 2 + style.cellW / 2, dockTop))
        val gap = 4 * style.u
        val zw = (width - 3 * gap) / 2
        zones.forEachIndexed { i, (_, z) ->
            z.set(gap + i * (zw + gap), gridTop, gap + i * (zw + gap) + zw, gridTop + 20 * style.u)
        }
    }

    private fun View.place(r: Rect) {
        measure(MeasureSpec.makeMeasureSpec(r.width(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(r.height(), MeasureSpec.EXACTLY))
        layout(r.left, r.top, r.right, r.bottom)
    }

    // ── Deslizar hacia arriba abre el cajón ──
    private fun track(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; swiped = false }
            MotionEvent.ACTION_MOVE -> if (!swiped && drag == null && downY - ev.y > slop && downY - ev.y > abs(ev.x - downX)) {
                swiped = true
                cancelLongPress()
                actions.openDrawer()
            }
        }
        return swiped
    }

    override fun onInterceptTouchEvent(ev: MotionEvent) = track(ev)

    @SuppressLint("ClickableViewAccessibility")      // no hay clic propio, solo gestos
    override fun onTouchEvent(ev: MotionEvent) = track(ev) || super.onTouchEvent(ev)

    // ── Arrastrar ──
    private fun targetAt(x: Int, y: Int): Any? {
        zones.forEachIndexed { i, (_, r) -> if (r.contains(x, y) && zoneShown(i)) return i }
        val col = (x / style.cellW).coerceIn(0, style.cols - 1)
        if (y >= gridBottom) return Spot(true, col, 0)
        val row = rows - 1 - (gridBottom - 1 - y) / style.cellH
        return if (row in 0 until rows) Spot(false, col, row) else null
    }

    /** «Quitar» solo tiene sentido con lo que ya está en el inicio. */
    private fun zoneShown(i: Int) = i == 1 || drag?.from != null

    override fun onDragEvent(e: DragEvent): Boolean {
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> {
                drag = e.localState as? Drag ?: return false
                spots.entries.firstOrNull { it.value == drag?.from }?.key?.visibility = INVISIBLE
            }
            DragEvent.ACTION_DRAG_LOCATION -> over = targetAt(e.x.toInt(), e.y.toInt())
            DragEvent.ACTION_DRAG_EXITED -> over = null
            DragEvent.ACTION_DROP -> {
                val d = drag ?: return false
                when (val t = targetAt(e.x.toInt(), e.y.toInt())) {
                    is Spot -> actions.drop(d, t)
                    0 -> actions.remove(d)
                    1 -> actions.info(d.app)
                    else -> return false
                }
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                drag = null
                over = null
                for (v in spots.keys) v.visibility = VISIBLE
            }
        }
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        if (drag == null) return
        val u = style.u
        (over as? Spot)?.let { frame(canvas, rect(it), style.accent, null) }
        zones.forEachIndexed { i, (name, r) ->
            if (!zoneShown(i)) return@forEachIndexed
            val on = over == i
            frame(canvas, r, if (on) style.accent else style.line, style.panel)
            text.color = if (on) style.accent else style.ink
            canvas.drawText(context.getString(name), r.exactCenterX(), r.centerY() + style.displaySize * 0.35f - u / 2, text)
        }
    }

    /** Recuadro de un píxel de borde, sin las esquinas. */
    private fun frame(c: Canvas, r: Rect, border: Int, fill: Int?) {
        val u = style.u
        fun box(l: Int, t: Int, rr: Int, b: Int) = c.drawRect(l.toFloat(), t.toFloat(), rr.toFloat(), b.toFloat(), paint)
        if (fill != null) { paint.color = fill; box(r.left + u, r.top + u, r.right - u, r.bottom - u) }
        paint.color = border
        box(r.left + u, r.top, r.right - u, r.top + u)
        box(r.left + u, r.bottom - u, r.right - u, r.bottom)
        box(r.left, r.top + u, r.left + u, r.bottom - u)
        box(r.right - u, r.top + u, r.right, r.bottom - u)
    }
}
