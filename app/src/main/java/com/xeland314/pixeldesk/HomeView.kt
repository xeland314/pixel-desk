package com.xeland314.pixeldesk

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.view.DragEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

/** El inicio: los cuartos, uno al lado del otro, y el dock, que es común. */
@SuppressLint("ViewConstructor")
class HomeView(context: Context, private val style: Style, private val actions: Actions) : ViewGroup(context) {
    interface Actions {
        fun launch(app: App, from: View)
        fun openDrawer()
        /** Soltar en un hueco; con [merge], juntando con lo que ya hay. */
        fun drop(drag: Drag, to: Spot, merge: Boolean)
        fun openFolder(at: Spot)
        /** Tocar un objeto de la escena. */
        fun touch(id: String)
        /** Mantenerlo pulsado; false si no hace nada propio. */
        fun hold(id: String): Boolean
        /** Mantener pulsado un sitio libre. */
        fun menu(at: Spot, x: Int, y: Int)
        /** El marco con el widget [id]. */
        fun frame(id: Int): WidgetFrame
        /** Cambiar el tamaño del widget de [at]. */
        fun adjust(at: Spot)
        /** La vista se ha apartado [px] píxeles del primer cuarto. */
        fun panned(px: Int)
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

    /** Objeto de la escena que se puede tocar: no dibuja nada hasta que se pulsa. */
    private inner class Hotspot(val id: String, val area: Rect) : View(context) {
        init {
            isFocusable = true
            defaultFocusHighlightEnabled = false
            contentDescription = context.getString(OBJECTS.getValue(id))
            setOnClickListener { actions.touch(id) }
            setOnLongClickListener { if (!actions.hold(id)) openMenu(); true }
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (!isPressed && !isFocused) return
            // Cuatro esquinas, como un visor.
            val u = style.u.toFloat()
            val n = 5 * u
            val w = width.toFloat()
            val h = height.toFloat()
            paint.color = style.accent
            for (x in floatArrayOf(0f, w - n)) for (y in floatArrayOf(0f, h - u)) canvas.drawRect(x, y, x + n, y + u, paint)
            for (x in floatArrayOf(0f, w - u)) for (y in floatArrayOf(0f, h - n)) canvas.drawRect(x, y, x + u, y + n, paint)
        }
    }

    /** Hueco bajo el dedo al arrastrar. */
    private data class Cell(val spot: Spot, val merge: Boolean)

    private val paint = Paint()
    private val text = style.paint(style.display, style.displaySize)
    private val spots = HashMap<View, Spot>()
    private val frames = HashMap<Int, WidgetFrame>()      // por id, para no rehacerlos
    private var hotspots: List<Hotspot> = emptyList()
    private var slots: Slots? = null
    private val zones = listOf(R.string.remove to Rect(), R.string.info to Rect())
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 2
    private var downX = 0f
    private var downY = 0f
    private var swiped = false
    private var rows = 0

    // Cuartos
    private var rooms = 2
    var room = 0
        private set
    private var pan = 0                    // píxeles hacia la derecha
    private var panFrom = 0
    private var paging = false
    private var tracker: VelocityTracker? = null
    private var settle: ValueAnimator? = null
    private val fling = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
    private var edge = 0                   // borde que se toca al arrastrar: -1, 0 o 1
    private val flip = Runnable {
        val to = (room + edge).coerceIn(0, rooms - 1)
        if (to != room) goTo(to)
        edge = 0
    }

    private var drag: Drag? = null
    private var over: Any? = null          // Cell o Int (zona) bajo el dedo

    init {
        setWillNotDraw(false)
        setOnLongClickListener { openMenu(); true }
        addView(handle)
    }

    fun setBars(l: Int, t: Int, r: Int, b: Int) {
        bars.set(l, t, r, b)
        requestLayout()
    }

    /** Los objetos de la escena, o ninguno si el fondo puesto es otro. */
    fun setObjects(objects: Map<String, Rect>) {
        if (hotspots.map { it.id to it.area } == objects.toList()) return
        hotspots.forEach(::removeView)
        // Los primeros hijos: quedan debajo de los iconos.
        hotspots = objects.map { (id, r) -> Hotspot(id, r) }
        hotspots.forEachIndexed { i, v -> addView(v, i) }
        requestLayout()
    }

    /** Con [widgets] en false, los widgets guardados no se dibujan, pero conservan su hueco. */
    fun show(slots: Slots, apps: Map<String, App>, widgets: Boolean = true) {
        this.slots = slots
        rooms = slots.rooms
        val hung = if (!widgets) emptyMap() else slots.items.entries.mapNotNull { (s, i) -> (i as? Widget)?.let { it.id to s } }.toMap()
        for (v in spots.keys) if (v !is WidgetFrame) removeView(v)
        for (id in frames.keys - hung.keys) removeView(frames.remove(id))
        spots.clear()
        for ((spot, item) in slots.items) {
            if (item is Widget) {
                if (!widgets) continue
                val v = frames.getOrPut(item.id) { actions.frame(item.id).also(::addView) }
                v.pixel = item.pixel
                v.setOnLongClickListener { v.startDragAndDrop(null, v.shadow(), Drag(item, null, spot, grabX = v.grabX, grabY = v.grabY), 0) }
                spots[v] = spot
                continue
            }
            val v = IconView(context, style, named = !spot.dock, halo = true)
            val app = (item as? One)?.let { apps[it.key] ?: continue }
            if (item is Folder) {
                val arts = item.keys.mapNotNull { apps[it]?.icon?.cells }
                val art = PixelArt.drawer(arts, style.rust, style.orange, style.outline)
                v.show(item.name.ifEmpty { context.getString(R.string.folder) }, Icon(art))
                v.setOnClickListener { actions.openFolder(spot) }
            } else if (app != null) {
                v.show(app)
                v.setOnClickListener { actions.launch(app, v) }
            }
            v.setOnLongClickListener { v.startDragAndDrop(null, v.shadow(), Drag(item, app, spot), 0) }
            spots[v] = spot
            addView(v)
        }
        requestLayout()
        if (room >= rooms) goTo(rooms - 1)
    }

    /** Vuelve a crear los marcos: ha cambiado alguna app que los llena. */
    fun dropFrames() {
        frames.values.forEach(::removeView)
        spots.keys.removeAll(frames.values.toSet())
        frames.clear()
    }

    /** Sombra del arrastre de un widget: él mismo, sujeto por donde se tocó. */
    private fun WidgetFrame.shadow() = object : DragShadowBuilder(this) {
        override fun onProvideShadowMetrics(size: Point, touch: Point) {
            size.set(width, height)
            touch.set(grabX.coerceIn(0, width), grabY.coerceIn(0, height))
        }
    }

    private fun openMenu() = actions.menu(nearest(downX.toInt(), downY.toInt()), downX.toInt(), downY.toInt())

    // ── Cuartos ──
    fun goTo(to: Int, animate: Boolean = true) {
        room = to.coerceIn(0, rooms - 1)
        settle?.cancel()
        val end = room * width
        if (!animate || pan == end) return panTo(end)
        settle = ValueAnimator.ofInt(pan, end).apply {
            duration = 220
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { panTo(it.animatedValue as Int) }
            start()
        }
    }

    /** La vista se mueve de píxel de escena en píxel de escena, a la vez que el fondo. */
    private fun panTo(px: Int) {
        val to = style.snap(px.coerceIn(0, (rooms - 1) * width))
        if (to == pan) return
        pan = to
        shiftViews()
        invalidate()
        actions.panned(pan)
    }

    private fun shiftViews() {
        for ((v, s) in spots) if (!s.dock) v.translationX = -pan.toFloat()
        for (v in hotspots) v.translationX = -pan.toFloat()
    }

    // ── Colocación ──
    private val dockTop get() = style.snap(height - bars.bottom - style.icon - 8 * style.u)
    private val gridTop get() = style.snapUp(bars.top + 4 * style.u)
    private val handleH get() = 12 * style.u
    private val gridBottom get() = dockTop - handleH

    /** Dónde cae [s] en su cuarto; [w] y [h], si ocupa más de un hueco. */
    fun rect(s: Spot, w: Int = 1, h: Int = 1, out: Rect = Rect()): Rect {
        val x = s.x * style.cellW
        // Las filas se cuentan desde abajo del todo, pegadas al dock.
        val y = if (s.dock) dockTop else gridBottom - (rows - s.y) * style.cellH
        out.set(x, y, x + w * style.cellW, y + if (s.dock) style.icon + 2 * style.u else h * style.cellH)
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
        for ((v, s) in spots) {
            val size = slots?.get(s) as? Widget
            rect(s, size?.w ?: 1, size?.h ?: 1, rc).offset(s.room * width, 0)
            v.place(rc)
        }
        val u = style.u
        for (v in hotspots) v.place(Rect(v.area.left * u, v.area.top * u, v.area.right * u, v.area.bottom * u))
        if (changed && pan != room * width) panTo(room * width) else shiftViews()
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

    // ── Deslizar: hacia arriba abre el cajón; de lado, cambia de cuarto ──
    private fun track(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                swiped = false
                paging = false
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(ev.x - downX)
                if (paging) {
                    panTo(panFrom + (downX - ev.x).toInt())
                } else if (!swiped && drag == null && dx > slop && dx > abs(ev.y - downY)) {
                    paging = true
                    cancelLongPress()
                    settle?.cancel()
                    panFrom = pan - (downX - ev.x).toInt()      // sin salto al arrancar
                } else if (!swiped && drag == null && downY - ev.y > slop && downY - ev.y > dx) {
                    swiped = true
                    cancelLongPress()
                    actions.openDrawer()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (paging) {
                paging = false
                swiped = true                  // este gesto ya no es un toque
                tracker?.computeCurrentVelocity(1000)
                val v = tracker?.xVelocity ?: 0f
                val start = room
                goTo(when {
                    ev.actionMasked == MotionEvent.ACTION_CANCEL -> start
                    abs(v) > fling -> if (v < 0) pan / width + 1 else (pan - 1).coerceAtLeast(0) / width
                    else -> (pan + width / 2) / width
                })
            }
        }
        tracker?.addMovement(ev)
        return swiped || paging
    }

    override fun onInterceptTouchEvent(ev: MotionEvent) = track(ev)

    @SuppressLint("ClickableViewAccessibility")      // no hay clic propio, solo gestos
    override fun onTouchEvent(ev: MotionEvent) = track(ev) || super.onTouchEvent(ev)

    // ── Arrastrar ──
    /** El hueco de la cuadrícula más cercano a un punto de la pantalla. */
    private fun nearest(x: Int, y: Int) = Spot(false, (x / style.cellW).coerceIn(0, style.cols - 1),
        (rows - 1 - Math.floorDiv(gridBottom - 1 - y, style.cellH)).coerceIn(0, rows - 1), room)

    private fun targetAt(x: Int, y: Int): Any? {
        zones.forEachIndexed { i, (_, r) -> if (x in r.left until r.right && y < r.bottom && zoneShown(i)) return i }      // y hasta el borde de la pantalla
        (drag?.item as? Widget)?.let { w ->
            // Cuenta su esquina, no el dedo.
            val at = nearest(x - (drag?.grabX ?: 0) + style.cellW / 2, y - (drag?.grabY ?: 0) + style.cellH / 2)
            return Cell(at.copy(x = at.x.coerceAtMost(style.cols - w.w), y = at.y.coerceIn(0, (rows - w.h).coerceAtLeast(0))), false)
        }
        val col = (x / style.cellW).coerceIn(0, style.cols - 1)
        val row = rows - 1 - (gridBottom - 1 - y) / style.cellH
        val spot = if (y >= gridBottom) Spot(true, col, 0) else if (row in 0 until rows) Spot(false, col, row, room) else return null
        if (slots?.let { s -> s.owner(spot)?.let(s::get) } is Widget) return null     // ahí no cabe nada
        // Encima del icono se juntan; en los bordes del hueco se cambian de sitio.
        val busy = slots?.get(spot) != null && spot != drag?.from
        return Cell(spot, busy && drag?.item is One && iconRect(spot).contains(x, y))
    }

    private fun iconRect(s: Spot) = rect(s).apply {
        left = style.snap(left + (width() - style.icon) / 2)
        top += style.u
        right = left + style.icon
        bottom = top + style.icon
    }

    /** «Quitar», con lo que ya está en el inicio; «Info», con apps, o «Ajustar», con widgets. */
    private fun zoneShown(i: Int) = if (i == 0) drag?.from != null else drag?.app != null || drag?.item is Widget

    /** Sujetar algo contra un lado de la pantalla lleva al cuarto de ese lado. */
    private fun watchEdge(x: Int, y: Int) {
        val now = if (y >= gridBottom) 0 else if (x < width / 16) -1 else if (x > width - width / 16) 1 else 0
        if (now == edge) return
        edge = now
        removeCallbacks(flip)
        if (now != 0) postDelayed(flip, 600)
    }

    override fun onDragEvent(e: DragEvent): Boolean {
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> {
                drag = e.localState as? Drag ?: return false
                if (drag?.inside == false) spots.entries.firstOrNull { it.value == drag?.from }?.key?.visibility = INVISIBLE
            }
            DragEvent.ACTION_DRAG_LOCATION -> {
                over = targetAt(e.x.toInt(), e.y.toInt())
                watchEdge(e.x.toInt(), e.y.toInt())
            }
            DragEvent.ACTION_DRAG_EXITED -> {
                over = null
                watchEdge(width / 2, 0)
            }
            DragEvent.ACTION_DROP -> {
                val d = drag ?: return false
                when (val t = targetAt(e.x.toInt(), e.y.toInt())) {
                    // Un widget que no se ha movido de su sitio: se quiere ajustar.
                    is Cell -> if (d.item is Widget && t.spot == d.from) actions.adjust(t.spot) else actions.drop(d, t.spot, t.merge)
                    0 -> actions.remove(d)
                    1 -> if (d.item is Widget) d.from?.let(actions::adjust) else d.app?.let(actions::info)
                    else -> return false
                }
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                drag = null
                over = null
                edge = 0
                removeCallbacks(flip)
                for (v in spots.keys) v.visibility = VISIBLE
            }
        }
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val u = style.u
        // Un punto por cuarto, entre la flecha y el dock.
        val at = (pan + width / 2) / width.coerceAtLeast(1)
        val left = style.snap(width / 2) - (rooms * 4 - 2) * u / 2
        for (i in 0 until rooms) {
            val r = Rect(left + i * 4 * u, dockTop - 2 * u, left + i * 4 * u + 2 * u, dockTop)
            paint.color = style.halo
            canvas.drawRect(Rect(r).apply { inset(-u, -u) }, paint)
            paint.color = if (i == at) style.accent else style.muted
            canvas.drawRect(r, paint)
        }
        // Juntar en una carpeta: el recuadro va relleno, debajo del icono.
        if (drag != null) (over as? Cell)?.let {
            if (it.merge) frame(canvas, iconRect(it.spot).apply { inset(-2 * u, -2 * u) }, style.accent, style.rust)
        }
    }

    /** Mientras se arrastra: el destino y las zonas, por encima de los widgets. */
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (drag == null) return
        val u = style.u
        (over as? Cell)?.let {
            if (!it.merge) (drag?.item as? Widget).let { w -> frame(canvas, rect(it.spot, w?.w ?: 1, w?.h ?: 1), style.accent, null) }
        }
        zones.forEachIndexed { i, (name, r) ->
            if (!zoneShown(i)) return@forEachIndexed
            val on = over == i
            frame(canvas, r, if (on) style.accent else style.line, style.panel)
            text.color = if (on) style.accent else style.ink
            canvas.drawText(context.getString(if (i == 1 && drag?.item is Widget) R.string.adjust else name), r.exactCenterX(), r.centerY() + style.displaySize * 0.35f - u / 2, text)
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

    private companion object {
        val OBJECTS = mapOf(
            "window" to R.string.obj_window, "page" to R.string.obj_page, "shelf" to R.string.obj_shelf,
            "crt" to R.string.obj_crt, "deck" to R.string.obj_deck, "cat" to R.string.obj_cat, "drawers" to R.string.obj_drawers,
        )
    }
}
