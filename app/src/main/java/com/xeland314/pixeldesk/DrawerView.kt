package com.xeland314.pixeldesk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.DragEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.ceil

/** El cajón: todas las apps por orden alfabético, con buscador. */
@SuppressLint("ViewConstructor")
class DrawerView(context: Context, private val style: Style, private val actions: Actions) : LinearLayout(context) {
    interface Actions {
        fun launch(app: App, from: View)
        fun closeDrawer()
        /** El cajón ha terminado de abrirse (tapa el fondo) o empieza a cerrarse. */
        fun drawerCovers(covers: Boolean)
    }

    private val paint = Paint()
    private var all: List<App> = emptyList()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 2
    private var downX = 0f
    private var downY = 0f

    val isOpen get() = visibility == VISIBLE && !closing
    private var closing = false

    private val search = object : EditText(context) {
        // Un EditText acepta arrastres aunque ya no se vea, y se los quitaría al inicio.
        override fun onDragEvent(event: DragEvent) = false
    }.apply {
        hint = context.getString(R.string.search)
        background = null
        typeface = style.term
        setTextSize(TypedValue.COMPLEX_UNIT_PX, style.termSize * 1.5f)
        setTextColor(style.ink)
        setHintTextColor(style.muted)
        paint.isAntiAlias = false
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_FULLSCREEN
        setPadding(6 * style.u, 5 * style.u, 6 * style.u, 5 * style.u)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) = filter()
        })
        setOnEditorActionListener { v, _, _ ->
            grid.apps.firstOrNull()?.let { actions.launch(it, v) }
            true
        }
    }

    private val grid = AppGrid(context, style, style.cols, actions::launch) { app, v ->
        v.startDragAndDrop(null, v.shadow(), Drag(One(app.key), app, null), 0).also { if (it) actions.closeDrawer() }
    }

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        isClickable = true              // que los toques no lleguen al inicio
        visibility = GONE
        addView(search, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = 2 * style.u })
    }

    fun setBars(l: Int, t: Int, r: Int, b: Int) {
        setPadding(l, style.snapUp(t) + 2 * style.u, r, 0)
        grid.setPadding(0, 2 * style.u, 0, b + 4 * style.u)
    }

    fun setApps(apps: List<App>) {
        all = apps
        filter()
    }

    private fun filter() {
        val q = plain(search.text.toString())
        // Primero las que empiezan por lo escrito; luego, las que lo contienen.
        grid.apps = if (q.isEmpty()) all else all.filter { q in plain(it.label) }.sortedBy { !plain(it.label).startsWith(q) }
    }

    fun open(animate: Boolean = true) {
        if (isOpen) return
        closing = false
        visibility = VISIBLE
        grid.setSelection(0)
        animate().cancel()
        if (animate) {
            translationY = rootView.height.toFloat()
            slide(0f) { actions.drawerCovers(true) }
        } else {
            translationY = 0f
            actions.drawerCovers(true)
        }
    }

    fun close(animate: Boolean = true) {
        if (!isOpen) return
        actions.drawerCovers(false)
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        search.clearFocus()
        animate().cancel()
        val done = {
            closing = false
            visibility = GONE
            search.text.clear()
        }
        if (animate) { closing = true; slide(height.toFloat(), done) } else done()
    }

    /** A saltos, como todo lo demás. */
    private fun slide(to: Float, end: () -> Unit) {
        animate().translationY(to).setDuration(160).setInterpolator { t -> ceil(t * STEPS) / STEPS }.withEndAction(end).start()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y }
            // Con la lista arriba del todo, tirar hacia abajo cierra.
            MotionEvent.ACTION_MOVE -> if (ev.y - downY > slop && ev.y - downY > abs(ev.x - downX) && !grid.canScrollVertically(-1)) {
                actions.closeDrawer()
                return true
            }
        }
        return false
    }

    override fun onDraw(canvas: Canvas) {
        val u = style.u.toFloat()
        paint.color = style.panel
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.color = style.panel2
        canvas.drawRect(0f, 0f, width.toFloat(), search.bottom.toFloat(), paint)
        paint.color = style.accent
        canvas.drawRect(0f, search.bottom.toFloat(), width.toFloat(), search.bottom + u, paint)
    }

    private companion object {
        const val STEPS = 6f
        val MARKS = Regex("\\p{Mn}+")
        /** Minúsculas y sin tildes. */
        fun plain(s: String) = MARKS.replace(Normalizer.normalize(s.trim().lowercase(), Normalizer.Form.NFD), "")
    }
}
