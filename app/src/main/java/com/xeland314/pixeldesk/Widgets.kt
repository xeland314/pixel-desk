package com.xeland314.pixeldesk

import android.app.Activity
import android.app.ActivityOptions
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.util.SizeF
import kotlin.math.ceil

/** Trata con Android en nombre de los widgets: pedirlos, medirlos y atenderlos. */
class Widgets(private val context: Context, private val style: Style, private val onChange: () -> Unit = {}) {
    /** Medidas en huecos de la cuadrícula. */
    data class Span(val w: Int, val h: Int)

    val manager: AppWidgetManager = AppWidgetManager.getInstance(context)
    private val host = object : AppWidgetHost(context.applicationContext, HOST) {
        override fun onProvidersChanged() = onChange()
    }

    /** Las actualizaciones solo llegan entre [start] y [stop]. */
    fun start() = try {
        host.startListening()
    } catch (e: RuntimeException) {
        // Si el lote inicial no cabe en una transacción, Android lanza esto; llegarán sueltas.
        Log.w(TAG, "los widgets no se actualizaron al volver", e)
    }

    fun stop() = host.stopListening()

    fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)
    fun newId() = host.allocateAppWidgetId()
    fun delete(id: Int) = host.deleteAppWidgetId(id)
    /** Los que Android nos tiene apuntados; al desinstalar una app, sus widgets desaparecen de aquí. */
    val ids: Set<Int> get() = host.appWidgetIds.toSet()

    fun frame(id: Int): WidgetFrame {
        val info = info(id)
        val view = info?.let { host.createView(context, id, it).apply { setPadding(0, 0, 0, 0) } }
        return WidgetFrame(context, style, view) { w, h -> manager.updateAppWidgetOptions(id, options(w, h)) }.apply {
            contentDescription = info?.loadLabel(context.packageManager) ?: context.getString(R.string.widget_gone)
        }
    }

    // ── Medidas ──
    private fun cells(px: Int, cell: Int, max: Int) = ceil((px + 2f * WidgetFrame.inset(style)) / cell).toInt().coerceIn(1, max)

    /** Lo que ocupa al colgarlo. */
    fun span(info: AppWidgetProviderInfo, rows: Int): Span {
        val min = Span(cells(info.minWidth, style.cellW, style.cols), cells(info.minHeight, style.cellH, rows))
        if (Build.VERSION.SDK_INT < 31 || info.targetCellWidth <= 0 || info.targetCellHeight <= 0) return min
        val least = smallest(info, rows)
        return Span(info.targetCellWidth.coerceIn(least.w, style.cols), info.targetCellHeight.coerceIn(least.h, rows))
    }

    /** Lo mínimo a lo que se deja encoger. */
    fun smallest(info: AppWidgetProviderInfo, rows: Int): Span {
        fun least(min: Int, resize: Int, axis: Int) = if (info.resizeMode and axis != 0 && resize in 1 until min) resize else min
        return Span(
            cells(least(info.minWidth, info.minResizeWidth, AppWidgetProviderInfo.RESIZE_HORIZONTAL), style.cellW, style.cols),
            cells(least(info.minHeight, info.minResizeHeight, AppWidgetProviderInfo.RESIZE_VERTICAL), style.cellH, rows),
        )
    }

    /** Su tamaño en dp, que es como lo entienden las apps. */
    private fun options(w: Int, h: Int) = Bundle().apply {
        val d = context.resources.displayMetrics.density
        val wd = w / d
        val hd = h / d
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wd.toInt())
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wd.toInt())
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hd.toInt())
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hd.toInt())
        putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
        if (Build.VERSION.SDK_INT >= 31) putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(wd, hd)))
    }

    private fun options(info: AppWidgetProviderInfo): Bundle {
        val s = span(info, Int.MAX_VALUE)
        val inset = 2 * WidgetFrame.inset(style)
        return options(s.w * style.cellW - inset, s.h * style.cellH - inset)
    }

    // ── Alta ──
    /** Une [id] con su app; false si antes hay que pedir permiso con [askBind]. */
    fun bind(id: Int, info: AppWidgetProviderInfo) = manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, options(info))

    @Suppress("DEPRECATION")             // sin AndroidX no hay otra forma de esperar el resultado
    fun askBind(activity: Activity, id: Int, info: AppWidgetProviderInfo, request: Int) = activity.startActivityForResult(
        Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, options(info)),
        request,
    )

    /** Si la app quiere preguntar algo antes de mostrarlo. */
    fun mustConfigure(info: AppWidgetProviderInfo) = info.configure != null &&
        !(Build.VERSION.SDK_INT >= 28 && info.widgetFeatures and OPTIONAL == OPTIONAL)

    /** Si se puede volver a configurar una vez puesto. */
    fun canConfigure(info: AppWidgetProviderInfo) = Build.VERSION.SDK_INT >= 28 && info.configure != null &&
        info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0

    /** Abre la configuración de la app; false si no se pudo. */
    fun configure(activity: Activity, id: Int, request: Int): Boolean {
        val options = if (Build.VERSION.SDK_INT >= 34) {
            @Suppress("DEPRECATION")     // la constante que la sustituye es de Android 16
            ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
        } else null
        return try {
            host.startAppWidgetConfigureActivityForResult(activity, id, 0, request, options)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "el widget $id no se pudo configurar", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "el widget $id no se pudo configurar", e)
            false
        }
    }

    /** Todos los que se pueden colgar, también los del perfil de trabajo. */
    fun available(): List<AppWidgetProviderInfo> = context.getSystemService(android.os.UserManager::class.java).userProfiles
        .sortedBy { it != Process.myUserHandle() }
        .flatMap { manager.getInstalledProvidersForProfile(it) }
        .filter {
            it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 &&
                (Build.VERSION.SDK_INT < 28 || it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0)
        }

    private companion object {
        const val TAG = "PixelDesk"
        const val HOST = 1
        const val OPTIONAL = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL or AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
    }
}
