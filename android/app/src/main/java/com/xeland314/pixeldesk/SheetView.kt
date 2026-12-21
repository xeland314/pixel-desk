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
import android.widget.AbsListView
import android.widget.EditText
import android.widget.LinearLayout
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Panel que sube desde abajo, con buscador y una lista que se desplaza: el
 * cajón de apps y el de widgets. Se cierra tirando hacia abajo.
 */
@SuppressLint("ViewConstructor")
abstract class SheetView(context: Context, private val style: Style, hint: Int, private val actions: Actions) : LinearLayout(context) {
    interface Actions {
        /** El usuario quiere cerrar el panel. */
        fun closeSheet(sheet: SheetView)
        /** Ha terminado de abrirse (tapa el fondo) o empieza a cerrarse. */
        fun sheetCovers(covers: Boolean)
    }

    private val paint = Paint()
    private lateinit var list: AbsListView
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 2
    private var downX = 0f
    private var downY = 0f

    val isOpen get() = visibility == VISIBLE && !closing
    private var closing = false

    private val search: EditText = object : EditText(context) {
        // Un EditText acepta arrastres aunque ya no se vea, y se los quitaría al inicio.
        override fun onDragEvent(event: DragEvent) = false
    }.apply {
        this.hint = context.getString(hint)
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
            onGo(v)
            true
        }
    }

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        isClickable = true              // que los toques no lleguen al inicio
        visibility = GONE
        addView(search, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    /** La lista, una vez creada por la subclase. */
    protected fun fill(list: AbsListView) {
        this.list = list
        list.clipToPadding = false
        list.isVerticalScrollBarEnabled = false
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = 2 * style.u })
    }

    /** Lo escrito en el buscador ha cambiado; [query] va en minúsculas y sin tildes. */
    protected abstract fun onSearch(query: String)
    /** Intro en el buscador. */
    protected open fun onGo(from: View) = hideKeyboard()

    fun setBars(l: Int, t: Int, r: Int, b: Int) {
        setPadding(l, style.snapUp(t) + 2 * style.u, r, 0)
        list.setPadding(0, 2 * style.u, 0, b + 4 * style.u)
    }

    protected fun filter() { onSearch(plain(search.text.toString())) }

    open fun open(animate: Boolean = true) {
        if (isOpen) return
        closing = false
        visibility = VISIBLE
        list.setSelection(0)
        animate().cancel()
        if (animate) {
            translationY = rootView.height.toFloat()
            slide(0f) { actions.sheetCovers(true) }
        } else {
            translationY = 0f
            actions.sheetCovers(true)
        }
    }

    fun close(animate: Boolean = true) {
        if (!isOpen) return
        actions.sheetCovers(false)
        hideKeyboard()
        animate().cancel()
        val done = {
            closing = false
            visibility = GONE
            search.text.clear()
        }
        if (animate) { closing = true; slide(height.toFloat(), done) } else done()
    }

    private fun hideKeyboard() {
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        search.clearFocus()
    }

    /** A saltos, como todo lo demás. */
    private fun slide(to: Float, end: () -> Unit) {
        animate().translationY(to).setDuration(160).setInterpolator { t -> ceil(t * STEPS) / STEPS }.withEndAction(end).start()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y }
            // Con la lista arriba del todo, tirar hacia abajo cierra.
            MotionEvent.ACTION_MOVE -> if (ev.y - downY > slop && ev.y - downY > abs(ev.x - downX) && !list.canScrollVertically(-1)) {
                actions.closeSheet(this)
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

    protected companion object {
        private const val STEPS = 6f
        private val MARKS = Regex("\\p{Mn}+")
        /** Minúsculas y sin tildes. */
        fun plain(s: String) = MARKS.replace(Normalizer.normalize(s.trim().lowercase(), Normalizer.Form.NFD), "")
    }
}
