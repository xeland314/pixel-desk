package com.xeland314.pixeldesk

import android.content.Context
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.roundToInt

/** Medidas, letras y colores del launcher. Todo es múltiplo de [u]. */
class Style(private val context: Context) {
    /** Un píxel de escena: el mismo que usa el fondo. */
    val u: Int
    /** El encaje de la escena en la pantalla, igual que en el fondo. */
    val layout: Layout
    val ink = context.getColor(R.color.ink)
    val muted = context.getColor(R.color.muted)
    val halo = context.getColor(R.color.halo)
    val panel = context.getColor(R.color.panel)
    val panel2 = context.getColor(R.color.panel_2)
    val line = context.getColor(R.color.line)
    val accent = context.getColor(R.color.accent)
    val outline = context.getColor(R.color.outline)
    val rust = context.getColor(R.color.rust)
    val orange = context.getColor(R.color.orange)
    val cream = context.getColor(R.color.cream)
    val work = context.getColor(R.color.work)

    val term: Typeface = context.resources.getFont(R.font.vt323)
    val display: Typeface = context.resources.getFont(R.font.silkscreen)
    /** Cuerpos en múltiplos de la rejilla de cada letra, para que salga nítida. */
    val termSize = fit(18f, 16)
    val displaySize = fit(12f, 8)

    val icon: Int
    val cols: Int
    val cellW: Int
    val cellH: Int

    init {
        val wm = context.getSystemService(WindowManager::class.java)
        val size = if (Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.bounds.let { Point(it.width(), it.height()) }
        else Point().also { @Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(it) }
        layout = Layout.fit(size.x, size.y)
        u = layout.scale
        icon = PixelArt.GRID * u
        cols = if (size.x / context.resources.displayMetrics.density >= 600) 6 else 4
        cellW = size.x / cols
        cellH = snapUp(icon + 4 * u + termSize.roundToInt() + 4 * u)
    }

    fun snap(v: Int) = Math.floorDiv(v, u) * u
    fun snapUp(v: Int) = -snap(-v)

    /** Letra sin suavizado. */
    fun paint(face: Typeface, size: Float) = Paint().apply {
        isAntiAlias = false
        typeface = face
        textSize = size
        textAlign = Paint.Align.CENTER
    }

    private fun fit(sp: Float, grid: Int): Float {
        val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)
        return (max(1, (px / grid).roundToInt()) * grid).toFloat()
    }
}
