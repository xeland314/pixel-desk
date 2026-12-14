package com.xeland314.pixeldesk

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.Toast
import android.window.OnBackInvokedDispatcher

/** La pantalla de inicio. */
class LauncherActivity : Activity(), HomeView.Actions, DrawerView.Actions {
    private val prefs by lazy { getSharedPreferences("home", MODE_PRIVATE) }
    private lateinit var style: Style
    private lateinit var home: HomeView
    private lateinit var drawer: DrawerView
    private lateinit var apps: Apps
    private var slots: Slots? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        style = Style(this)
        home = HomeView(this, style, this)
        drawer = DrawerView(this, style, this)
        val root = FrameLayout(this)
        root.addView(home)
        root.addView(drawer)
        home.setOnLongClickListener {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), null))
            true
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            applyInsets(insets)
            insets
        }
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 30) @Suppress("DEPRECATION") window.setDecorFitsSystemWindows(false)
        else @Suppress("DEPRECATION") {
            root.systemUiVisibility = root.systemUiVisibility or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { closeDrawer() }
        }
        apps = Apps.get(this)
        apps.listener = ::refresh
        refresh()
        apps.reload()
    }

    override fun onDestroy() {
        // Al recrearse, la actividad nueva ya puso el suyo.
        if (apps.listener == ::refresh) apps.listener = null
        super.onDestroy()
    }

    /** El botón de inicio, estando ya en el inicio. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeDrawer()
    }

    override fun onStop() {
        super.onStop()
        closeDrawer(animate = false)
    }

    // Donde rige el gesto predictivo llega por el callback de onCreate; aquí, en el resto.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Android antiguo")
    override fun onBackPressed() = closeDrawer()      // y del inicio no se sale

    private fun applyInsets(insets: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            home.setBars(b.left, b.top, b.right, b.bottom)
            drawer.setBars(b.left, b.top, b.right, maxOf(b.bottom, ime.bottom))
        } else @Suppress("DEPRECATION") {
            home.setBars(insets.stableInsetLeft, insets.stableInsetTop, insets.stableInsetRight, insets.stableInsetBottom)
            drawer.setBars(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
        }
    }

    // ── Contenido ──
    override fun onRows(rows: Int) {
        slots = Slots.load(prefs.getString(KEY, "")!!, style.cols, rows)
        refresh()
    }

    private fun refresh() {
        drawer.setApps(apps.list)
        val slots = slots ?: return
        if (apps.list.isEmpty()) return            // aún cargando
        if (!prefs.contains(KEY)) {
            firstDock(slots)
            save()
        }
        val byKey = apps.list.associateBy { it.key }
        slots.retain { it in byKey }               // desinstaladas
        home.show(slots, byKey)
    }

    /** La primera vez, el dock lleva teléfono, mensajes, navegador y cámara. */
    private fun firstDock(slots: Slots) {
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        )
        var x = 0
        for (i in intents) {
            val pkg = packageManager.resolveActivity(i, 0)?.activityInfo?.packageName ?: continue
            val app = apps.list.firstOrNull { !it.work && it.component.packageName == pkg } ?: continue
            slots.put(app.key, Spot(true, x++, 0))
        }
    }

    private fun save() = prefs.edit().putString(KEY, slots?.save()).apply()

    // ── Acciones ──
    override fun launch(app: App, from: View) {
        val opts = ActivityOptions.makeClipRevealAnimation(from, 0, 0, from.width, from.height).toBundle()
        open(app) { it.startMainActivity(app.component, app.user, from.bounds(), opts) }
    }

    override fun info(app: App) = open(app) { it.startAppDetailsActivity(app.component, app.user, null, null) }

    private inline fun open(app: App, block: (LauncherApps) -> Unit) {
        try {
            block(getSystemService(LauncherApps::class.java))
        } catch (_: ActivityNotFoundException) {
            fail(app)
        } catch (_: SecurityException) {           // perfil de trabajo en pausa o app retirada
            fail(app)
        }
    }

    private fun fail(app: App) = Toast.makeText(this, getString(R.string.cannot_open, app.label), Toast.LENGTH_SHORT).show()

    private fun View.bounds() = Rect().also { getGlobalVisibleRect(it) }

    override fun openDrawer() {
        drawer.open()
        // Tapado: que ni el foco ni el lector de pantalla entren ahí.
        home.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        home.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    override fun closeDrawer() = closeDrawer(animate = true)

    private fun closeDrawer(animate: Boolean) {
        drawer.close(animate)
        home.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        home.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
    }

    override fun drop(drag: Drag, to: Spot) {
        val slots = slots ?: return
        if (!slots.put(drag.app.key, to, drag.from)) Toast.makeText(this, R.string.full, Toast.LENGTH_SHORT).show()
        save()
        refresh()
    }

    override fun remove(drag: Drag) {
        drag.from?.let { slots?.remove(it) }
        save()
        refresh()
    }

    private companion object {
        const val KEY = "slots"
    }
}
