package com.xeland314.pixeldesk

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button

/** Botón de letra pixelada con un píxel de borde. */
fun pixelButton(context: Context, style: Style, text: Int, action: () -> Unit) = Button(context, null, 0).apply {
    val u = style.u
    setText(text)
    typeface = style.display
    paint.isAntiAlias = false
    gravity = Gravity.CENTER
    setTextSize(TypedValue.COMPLEX_UNIT_PX, style.displaySize)
    setTextColor(ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_pressed), intArrayOf()),
        intArrayOf(style.muted, style.accent, style.ink),
    ))
    background = LayerDrawable(arrayOf(ColorDrawable(style.accent), InsetDrawable(ColorDrawable(style.panel), u)))
    setPadding(4 * u, 6 * u, 4 * u, 6 * u)
    setOnClickListener { action() }
}
