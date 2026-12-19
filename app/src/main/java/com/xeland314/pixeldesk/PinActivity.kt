package com.xeland314.pixeldesk

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * El «añadir widget» de las propias apps: pregunta y, si se acepta, lo deja en
 * la bandeja para que el inicio lo cuelgue.
 */
class PinActivity : Activity() {
    private lateinit var widgets: Widgets
    private var request: LauncherApps.PinItemRequest? = null
    private var widget = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val r = getSystemService(LauncherApps::class.java).getPinItemRequest(intent)
        val info = r?.takeIf { it.isValid && it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET }?.getAppWidgetProviderInfo(this)
        if (info == null) return finish()
        if (!Widgets.enabled(this)) {
            Toast.makeText(this, R.string.widgets_are_off, Toast.LENGTH_LONG).show()
            return finish()
        }
        request = r
        val style = Style(this)
        widgets = Widgets(this, style)
        widget = savedInstanceState?.getInt(ID) ?: widget
        val u = style.u
        fun fill() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(2 * u, 0, 2 * u, 0) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = ColorDrawable(style.panel)
            setPadding(8 * u, 10 * u, 8 * u, 8 * u)
            addView(ImageView(context).apply {
                setImageDrawable(info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0))
                adjustViewBounds = true
                maxHeight = 3 * style.cellH
            })
            addView(TextView(context).apply {
                text = getString(R.string.pin_widget, info.loadLabel(packageManager))
                typeface = style.term
                paint.isAntiAlias = false
                setTextSize(TypedValue.COMPLEX_UNIT_PX, style.termSize)
                setTextColor(style.ink)
                gravity = Gravity.CENTER
                setPadding(0, 6 * u, 0, 8 * u)
            })
            addView(LinearLayout(context).apply {
                addView(pixelButton(context, style, R.string.cancel, ::finish), fill())
                addView(pixelButton(context, style, R.string.hang) {
                    if (widget != AppWidgetManager.INVALID_APPWIDGET_ID) return@pixelButton        // ya se está preguntando
                    widget = widgets.newId()
                    if (widgets.bind(widget, info)) accept() else widgets.askBind(this@PinActivity, widget, info, BIND)
                }, fill())
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        })
        window.setLayout(style.snap(style.cellW * 7 / 2), LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt(ID, widget)
    }

    @Deprecated("Sin AndroidX no hay otra forma")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        if (code != BIND) return
        if (result == RESULT_OK) return accept()
        widgets.delete(widget)
        widget = AppWidgetManager.INVALID_APPWIDGET_ID
    }

    private fun accept() {
        val ok = request?.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, widget) }) ?: false
        if (ok) {
            Inbox.add(this, widget)
            Toast.makeText(this, R.string.pinned, Toast.LENGTH_SHORT).show()
        } else {
            widgets.delete(widget)
        }
        finish()
    }

    private companion object {
        const val BIND = 1
        const val ID = "widget"
    }
}

/** Widgets aceptados que aún no tienen sitio. */
object Inbox {
    private const val KEY = "inbox"
    private fun prefs(c: Context) = c.getSharedPreferences("home", Context.MODE_PRIVATE)
    fun ids(c: Context) = prefs(c).getStringSet(KEY, emptySet())!!.mapNotNull { it.toIntOrNull() }
    fun add(c: Context, id: Int) = prefs(c).edit().putStringSet(KEY, (ids(c) + id).map { "$it" }.toSet()).apply()
    fun clear(c: Context) = prefs(c).edit().remove(KEY).apply()
}
