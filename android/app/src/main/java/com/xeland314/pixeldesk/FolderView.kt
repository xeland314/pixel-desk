package com.xeland314.pixeldesk

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.ceil

/** Una carpeta abierta: un cajón de la mesa que se desliza hacia fuera. */
@SuppressLint("ViewConstructor")
class FolderView(context: Context, private val style: Style, private val actions: Actions) : FrameLayout(context) {
    interface Actions {
        fun launch(app: App, from: View)
        fun folderClosed(at: Spot, name: String)
    }

    private val u = style.u
    private val paint = Paint()

    /** Hueco de la carpeta abierta, o null. */
    var at: Spot? = null
        private set
    val isOpen get() = at != null

    private val grid = AppGrid(context, style, COLS, actions::launch) { app, v ->
        v.startDragAndDrop(null, v.shadow(), Drag(One(app.key), app, at, inside = true), 0).also { if (it) close() }
    }

    /** El interior, con sus paredes de madera. */
    private val inside = object : FrameLayout(context) {
        override fun onDraw(canvas: Canvas) {
            box(canvas, 0, 0, width, height, style.outline)
            box(canvas, 3 * u, 3 * u, width - 3 * u, height, style.panel)
        }
    }.apply {
        setWillNotDraw(false)
        setPadding(3 * u, 5 * u, 3 * u, 2 * u)
        addView(grid)
    }

    /** La etiqueta del frente: el nombre, que se edita al tocarlo. */
    private val label = object : EditText(context) {
        // Un EditText acepta arrastres aunque ya no se vea, y se los quitaría al inicio.
        override fun onDragEvent(event: DragEvent) = false
    }.apply {
        hint = context.getString(R.string.folder)
        contentDescription = context.getString(R.string.folder_name)
        typeface = style.term
        setTextSize(TypedValue.COMPLEX_UNIT_PX, style.termSize)
        setTextColor(style.outline)
        setHintTextColor(style.rust)
        setBackgroundColor(style.cream)
        paint.isAntiAlias = false
        gravity = Gravity.CENTER
        isSingleLine = true
        filters = arrayOf(InputFilter.LengthFilter(24))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
        setPadding(4 * u, 2 * u, 4 * u, 2 * u)
        setOnEditorActionListener { _, _, _ -> hideKeyboard(); true }
    }

    private val front = object : LinearLayout(context) {
        override fun onDraw(canvas: Canvas) {
            box(canvas, 0, 0, width, height, style.rust)
            box(canvas, 0, 0, width, u, style.orange)
            box(canvas, 0, height - u, width, height, style.outline)
            // Tirador
            val x = style.snap(width / 2) - 10 * u
            box(canvas, x, height - 9 * u, x + 20 * u, height - 5 * u, style.orange)
            box(canvas, x, height - 5 * u, x + 20 * u, height - 4 * u, style.outline)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        setWillNotDraw(false)
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        setPadding(6 * u, 5 * u, 6 * u, 13 * u)
        addView(label, LinearLayout.LayoutParams(style.snap(style.cellW * 2), LayoutParams.WRAP_CONTENT))
    }

    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        isFocusableInTouchMode = true        // para quitarle el foco a la etiqueta
        addView(inside)
        addView(front, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private var slide: ValueAnimator? = null
    private val clip = Rect()

    init {
        visibility = GONE
        setBackgroundColor(Color.argb(120, 0, 0, 0))
        setOnClickListener { close() }
        contentDescription = null
        addView(panel, LayoutParams(style.snap(style.cellW * COLS) + 6 * u, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    fun setBars(top: Int, bottom: Int) = setPadding(0, top, 0, bottom)

    fun open(at: Spot, name: String, apps: List<App>) {
        slide?.cancel()
        this.at = at
        label.setText(name)
        show(apps)
        grid.setSelection(0)
        visibility = VISIBLE
        panel.alpha = 0f
        // Cuando ya se sabe cuánto mide.
        post {
            if (!isOpen) return@post
            panel.alpha = 1f
            panel.requestFocus()
            animate(0f, 1f) {}
        }
    }

    fun show(apps: List<App>) {
        grid.apps = apps
        val rows = ((apps.size + COLS - 1) / COLS).coerceIn(1, 4)
        inside.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, rows * style.cellH + inside.paddingTop + inside.paddingBottom)
    }

    fun close(animate: Boolean = true) {
        val spot = at ?: return
        at = null
        hideKeyboard()
        actions.folderClosed(spot, label.text.toString())
        slide?.cancel()
        if (animate) animate(1f, 0f) { visibility = GONE } else visibility = GONE
    }

    /** El frente sube o baja y va destapando el interior, a saltos. */
    private fun animate(from: Float, to: Float, end: () -> Unit) {
        slide = ValueAnimator.ofFloat(from, to).apply {
            duration = 160
            setInterpolator { t -> ceil(t * 6) / 6 }
            addUpdateListener { pull(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(a: Animator) { cancelled = true }
                override fun onAnimationEnd(a: Animator) { if (!cancelled) end() }
            })
            start()
        }
    }

    private fun pull(open: Float) {
        val h = style.snap((inside.height * open).toInt())
        clip.set(0, 0, inside.width, h)
        inside.clipBounds = if (open == 1f) null else clip
        front.translationY = if (open == 1f) 0f else (h - inside.height).toFloat()
    }

    private fun hideKeyboard() {
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        panel.requestFocus()
    }

    private fun box(c: Canvas, l: Int, t: Int, r: Int, b: Int, color: Int) {
        paint.color = color
        c.drawRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat(), paint)
    }

    private companion object {
        const val COLS = 3
    }
}
