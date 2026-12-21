package com.xeland314.pixeldesk

import android.annotation.SuppressLint
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.text.TextUtils
import android.util.Log
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.text.Collator
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.min

/** El cajón de widgets: los de cada app, con su vista previa. */
@SuppressLint("ViewConstructor")
class PickerView(
    context: Context, private val style: Style, private val widgets: Widgets, actions: Actions, private val pick: (AppWidgetProviderInfo) -> Unit,
) : SheetView(context, style, R.string.search_widget, actions) {
    /** Una línea: el nombre de la app ([info] es null) o uno de sus widgets. */
    private class Row(val app: String, val label: String, val info: AppWidgetProviderInfo?, val size: String)

    private val main = Handler(Looper.getMainLooper())
    private var worker: ExecutorService? = null
    private val previews = LruCache<String, Bitmap>(24)
    private var all: List<Row> = emptyList()
    private var rows: List<Row> = emptyList()
    private val boxW = style.snap(style.cellW * 3 / 2)
    private val boxH = style.snap(style.cellH)

    private val cells = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (rows[i].info == null) 0 else 1
        override fun isEnabled(i: Int) = rows[i].info != null
        override fun areAllItemsEnabled() = false
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val row = rows[i]
            if (row.info == null) return (old as? TextView ?: header()).apply { text = row.app }
            return (old ?: entry()).apply { bind(this, row, row.info) }
        }
    }

    init {
        fill(ListView(context).apply {
            adapter = cells
            divider = null
            selector = ColorDrawable(0)
            setOnItemClickListener { _, _, i, _ -> rows[i].info?.let(pick) }
        })
    }

    override fun open(animate: Boolean) {
        super.open(animate)
        load()
    }

    /** Lo que guarda solo hace falta mientras está abierto. */
    override fun onVisibilityChanged(changed: View, visibility: Int) {
        super.onVisibilityChanged(changed, visibility)
        if (changed !== this || visibility == VISIBLE) return
        worker?.shutdownNow()
        worker = null
        previews.evictAll()
        all = emptyList()
        filter()
    }

    /** Nombres y medidas se leen de los recursos de cada app: fuera del hilo principal. */
    private fun load() {
        worker?.shutdownNow()
        val worker = Executors.newSingleThreadExecutor().also { worker = it }
        worker.execute {
            val pm = context.packageManager
            val order = Collator.getInstance()
            val found = widgets.available().groupBy { it.provider.packageName to it.profile }.map { (who, infos) ->
                val app = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(who.first, 0)).toString()
                } catch (_: PackageManager.NameNotFoundException) {     // solo está en el perfil de trabajo
                    infos[0].loadLabel(pm)
                } + if (who.second == Process.myUserHandle()) "" else " · ${context.getString(R.string.work)}"
                app to infos.map { info ->
                    val span = widgets.span(info, Int.MAX_VALUE)
                    Row(app, info.loadLabel(pm), info, "${span.w}×${span.h}")
                }
            }.sortedWith { a, b -> order.compare(a.first, b.first) }
            main.post {
                if (this.worker !== worker) return@post
                all = found.flatMap { (app, entries) -> listOf(Row(app, "", null, "")) + entries }
                filter()
            }
        }
    }

    override fun onSearch(query: String) {
        rows = if (query.isEmpty()) all else {
            val hits = all.filter { it.info != null && (query in plain(it.app) || query in plain(it.label)) }.toSet()
            val apps = hits.mapTo(HashSet()) { it.app }
            all.filter { it in hits || (it.info == null && it.app in apps) }
        }
        cells.notifyDataSetChanged()
    }

    // ── Vistas ──
    private fun label(color: Int) = TextView(context).apply {
        typeface = style.term
        paint.isAntiAlias = false
        setTextSize(TypedValue.COMPLEX_UNIT_PX, style.termSize)
        setTextColor(color)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun header() = label(style.accent).apply {
        setPadding(6 * style.u, 6 * style.u, 6 * style.u, 2 * style.u)
        layoutParams = AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    }

    private fun entry() = LinearLayout(context).apply {
        val u = style.u
        gravity = Gravity.CENTER_VERTICAL
        setPadding(6 * u, 2 * u, 6 * u, 2 * u)
        background = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(style.panel2)) }
        layoutParams = AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setBackgroundColor(style.panel2)
        }, LayoutParams(boxW, boxH))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(label(style.ink))
            addView(label(style.muted))
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 6 * u })
    }

    private fun bind(v: View, row: Row, info: AppWidgetProviderInfo) {
        val image = (v as ViewGroup).getChildAt(0) as ImageView
        val texts = v.getChildAt(1) as ViewGroup
        (texts.getChildAt(0) as TextView).text = row.label
        (texts.getChildAt(1) as TextView).text = row.size
        val key = "${info.profile}/${info.provider.flattenToString()}"
        image.tag = key
        val ready = previews[key]
        image.setImageBitmap(ready)
        if (ready != null) return
        worker?.execute {
            if (image.tag != key) return@execute         // ya se ha desplazado
            val bmp = preview(info) ?: return@execute
            main.post {
                previews.put(key, bmp)
                if (image.tag == key) image.setImageBitmap(bmp)
            }
        }
    }

    /** La vista previa de la app o, si no tiene, su icono; reducida al tamaño de la línea. */
    private fun preview(info: AppWidgetProviderInfo): Bitmap? = try {
        (info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0))?.let { d ->
            val w = d.intrinsicWidth.coerceAtLeast(1)
            val h = d.intrinsicHeight.coerceAtLeast(1)
            val k = min(1f, min((boxW - 4f * style.u) / w, (boxH - 4f * style.u) / h))
            val bw = (w * k).toInt().coerceAtLeast(1)
            val bh = (h * k).toInt().coerceAtLeast(1)
            Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888).also {
                d.setBounds(0, 0, bw, bh)
                d.draw(Canvas(it))
            }
        }
    } catch (e: RuntimeException) {      // recursos ajenos: un dibujo roto no debe cerrar el inicio
        Log.w("PixelDesk", "sin vista previa de ${info.provider}", e)
        null
    }
}
