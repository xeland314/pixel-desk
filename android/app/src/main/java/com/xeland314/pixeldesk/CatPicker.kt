package com.xeland314.pixeldesk

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

/** El diálogo de elegir gato: los de serie, el propio si lo hay, traer otro o diseñarlo en la web. */
class CatPicker(private val activity: Activity, private val style: Style, private val import: () -> Unit, private val web: () -> Unit) {
    fun show() {
        val dialog = Dialog(activity, R.style.Pin)
        val u = style.u
        val assets = activity.assets
        val now = CatLook.current(activity)
        val presets = CatLook.presets(assets)
        val looks = if (presets.any { it.same(now) }) presets else listOf(now) + presets
        val frames = JSONObject(assets.open("dark/scene.json").use { it.readBytes().decodeToString() }).getJSONArray("frames").let { a ->
            Array(a.length()) { i -> a.getJSONArray(i).let { f -> IntArray(f.length()) { f.getInt(it) } } }
        }
        val theme = if (activity.resources.getBoolean(R.bool.light)) "light" else "dark"
        // Tan grande como quepan cuatro por fila, en píxeles enteros.
        val room = activity.resources.displayMetrics.widthPixels - 40 * u
        val scale = (room / 4 / (frames[0][2] + 4)).coerceIn(1, 2 * u)

        val grid = GridLayout(activity).apply { columnCount = 4 }
        for (look in looks) {
            val f = frames[0]                       // sentado y mirando
            val sheet = look.sheet(assets, theme, "day", frames)
            val small = Bitmap.createBitmap(sheet, f[0], f[1], f[2], f[3])
            val face = BitmapDrawable(activity.resources, Bitmap.createScaledBitmap(small, f[2] * scale, f[3] * scale, false))
            val label = look.name.ifBlank { activity.getString(R.string.my_cat) }
            grid.addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(2 * scale, 3 * u, 2 * scale, 3 * u)
                if (look.same(now)) background = framed(style.panel2)
                contentDescription = label
                addView(ImageView(activity).apply { setImageDrawable(face) })
                addView(TextView(activity).apply {
                    text = label
                    typeface = style.term
                    paint.isAntiAlias = false
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, style.termSize)
                    setTextColor(style.ink)
                    maxLines = 1
                    maxWidth = f[2] * scale
                    gravity = Gravity.CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                setOnClickListener {
                    CatLook.choose(activity, look)
                    dialog.dismiss()
                }
            })
        }

        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = framed(style.panel)
            setPadding(6 * u, 6 * u, 6 * u, 6 * u)
            addView(grid)
        }
        fun button(text: Int, action: () -> Unit) = box.addView(
            pixelButton(activity, style, text) { dialog.dismiss(); action() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 5 * u },
        )
        button(R.string.import_cat, import)
        button(R.string.design_cat, web)
        dialog.setContentView(ScrollView(activity).apply { addView(box) })
        dialog.show()
    }

    private fun CatLook.same(o: CatLook) = json == o.json

    private fun framed(fill: Int) = LayerDrawable(arrayOf(ColorDrawable(style.accent), InsetDrawable(ColorDrawable(fill), style.u)))
}
