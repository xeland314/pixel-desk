package com.xeland314.pixeldesk

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.Toast
import android.window.OnBackInvokedDispatcher

/** La pantalla de inicio. */
class LauncherActivity : Activity(), HomeView.Actions, DrawerView.Actions, FolderView.Actions {
    private val prefs by lazy { getSharedPreferences("home", MODE_PRIVATE) }
    private lateinit var style: Style
    private lateinit var home: HomeView
    private lateinit var drawer: DrawerView
    private lateinit var folder: FolderView
    private lateinit var apps: Apps
    private val music by lazy { Music.get(this) }
    private val player by lazy { Player(applicationContext) }
    private var resumed = false
    private var slots: Slots? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        style = Style(this)
        home = HomeView(this, style, this)
        drawer = DrawerView(this, style, this)
        folder = FolderView(this, style, this)
        val root = FrameLayout(this)
        root.addView(home)
        root.addView(folder)
        root.addView(drawer)
        home.setOnLongClickListener {
            pickWallpaper()
            true
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            applyInsets(insets)
            insets
        }
        setContentView(root)
        // Con los tres botones, Android pondría una franja clara detrás de ellos.
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 30) @Suppress("DEPRECATION") window.setDecorFitsSystemWindows(false)
        else @Suppress("DEPRECATION") {
            root.systemUiVisibility = root.systemUiVisibility or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }
        apps = Apps.get(this)
        apps.listener = ::refresh
        PixelDeskWallpaper.onActive = ::showObjects
        refresh()
        apps.reload()
    }

    override fun onDestroy() {
        // Al recrearse, la actividad nueva ya puso el suyo.
        if (apps.listener == ::refresh) apps.listener = null
        if (PixelDeskWallpaper.onActive == ::showObjects) PixelDeskWallpaper.onActive = null
        player.cancel()
        super.onDestroy()
    }

    /** El botón de inicio, estando ya en el inicio. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        folder.close()
        closeDrawer()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        showObjects()
    }

    /** Los objetos solo responden si lo que hay detrás es la habitación. */
    private fun showObjects() {
        home.setObjects(if (PixelDeskWallpaper.active) Scene.objects(assets, if (resources.getBoolean(R.bool.light)) "light" else "dark", style.layout) else emptyMap())
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    private fun back() = if (folder.isOpen) folder.close() else closeDrawer()

    override fun onStop() {
        super.onStop()
        folder.close(animate = false)
        closeDrawer(animate = false)
    }

    // Donde rige el gesto predictivo llega por el callback de onCreate; aquí, en el resto.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Android antiguo")
    override fun onBackPressed() = back()      // y del inicio no se sale

    private fun applyInsets(insets: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            home.setBars(b.left, b.top, b.right, b.bottom)
            drawer.setBars(b.left, b.top, b.right, maxOf(b.bottom, ime.bottom))
            folder.setBars(b.top, maxOf(b.bottom, ime.bottom))
        } else @Suppress("DEPRECATION") {
            home.setBars(insets.stableInsetLeft, insets.stableInsetTop, insets.stableInsetRight, insets.stableInsetBottom)
            drawer.setBars(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            folder.setBars(insets.systemWindowInsetTop, insets.systemWindowInsetBottom)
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
        folder.at?.let { at ->
            val f = slots[at] as? Folder
            if (f == null) folder.close(animate = false) else folder.show(f.keys.mapNotNull(byKey::get))
        }
    }

    /** La primera vez, el dock lleva teléfono, mensajes, navegador y cámara. */
    private fun firstDock(slots: Slots) {
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            WEB,
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        )
        var x = 0
        for (i in intents) {
            val pkg = packageManager.resolveActivity(i, 0)?.activityInfo?.packageName ?: continue
            val app = apps.list.firstOrNull { !it.work && it.component.packageName == pkg } ?: continue
            slots.drop(One(app.key), Spot(true, x++, 0))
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
        hideHome(true)
    }

    override fun closeDrawer() = closeDrawer(animate = true)

    private fun closeDrawer(animate: Boolean) {
        drawer.close(animate)
        hideHome(false)
    }

    override fun drawerCovers(covers: Boolean) { PixelDeskWallpaper.covered = covers }

    override fun drop(drag: Drag, to: Spot, merge: Boolean) {
        val slots = slots ?: return
        if (!slots.drop(drag.item, to, drag.from, drag.inside, merge)) Toast.makeText(this, R.string.full, Toast.LENGTH_SHORT).show()
        save()
        refresh()
    }

    override fun remove(drag: Drag) {
        val from = drag.from ?: return
        if (drag.inside && drag.item is One) slots?.take(from, drag.item.key) else slots?.remove(from)
        save()
        refresh()
    }

    // ── Carpetas ──
    override fun openFolder(at: Spot) {
        val f = slots?.get(at) as? Folder ?: return
        val byKey = apps.list.associateBy { it.key }
        folder.open(at, f.name, f.keys.mapNotNull(byKey::get))
        hideHome(true)
    }

    override fun folderClosed(at: Spot, name: String) {
        hideHome(false)
        val f = slots?.get(at) as? Folder ?: return
        if (f.name == name.trim()) return
        slots?.rename(at, name)
        save()
        refresh()
    }

    /** Con algo encima, ni el foco ni el lector de pantalla entran en el inicio. */
    private fun hideHome(hide: Boolean) {
        home.importantForAccessibility = if (hide) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        home.descendantFocusability = if (hide) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_BEFORE_DESCENDANTS
    }

    // ── Objetos de la escena ──
    override fun touch(id: String) {
        when (id) {
            "cat" -> openDrawer()
            "deck" -> playOrPause()
            "page" -> openCalendar()
            "crt" -> openSearch()
            "window" -> openAny(default(WEB), main(Intent.CATEGORY_APP_BROWSER))
            "shelf" -> openAny(default(Intent(Intent.ACTION_MAIN).addCategory(CATEGORY_APP_FILES)), Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"))
            "drawers" -> openAny(main(Intent.CATEGORY_APP_EMAIL))
        }
    }

    override fun hold(id: String) = if (id == "deck") nextOrOpen() else pickWallpaper()

    /**
     * Pausa lo que suene, sea de la app que sea. En silencio, sigue con x314 music;
     * sin ella, con la última que sonó.
     */
    private fun playOrPause() {
        if (music.playing) return music.pause()
        if (packageManager.getLaunchIntentForPackage(Player.PACKAGE) != null) return player.resume { if (resumed) openMusic() }
        music.play()
        home.postDelayed({ if (resumed && !music.playing) openMusic() }, 1500)
    }

    private fun nextOrOpen() = if (music.playing) music.next() else openMusic()

    private fun openMusic() = openAny(packageManager.getLaunchIntentForPackage(Player.PACKAGE), main(Intent.CATEGORY_APP_MUSIC))

    private fun openCalendar() {
        // Se pregunta una vez; con un no, el calendario solo da la fecha.
        if (!Agenda.get(this).allowed && !prefs.getBoolean(ASKED, false)) {
            prefs.edit().putBoolean(ASKED, true).apply()
            requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 1)
            return
        }
        val now = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(System.currentTimeMillis().toString()).build()
        openAny(Intent(Intent.ACTION_VIEW, now), main(Intent.CATEGORY_APP_CALENDAR))
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        Agenda.get(this).refresh(force = true)
    }

    /**
     * La app que atiende [intent], abierta como desde su icono. Por categoría, el
     * navegador se haría elegir cada vez y Files de Google no aparecería.
     */
    private fun default(intent: Intent) = packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName?.let(packageManager::getLaunchIntentForPackage)

    /** El buscador de Google; sin él, el que haya. */
    private fun openSearch() = openAny(
        Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH).setPackage(GOOGLE),
        Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH),
        Intent(Intent.ACTION_WEB_SEARCH),
    )

    private fun pickWallpaper() = startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), null))

    private fun main(category: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category)

    /** Abre el primero que alguna app atienda. */
    private fun openAny(vararg intents: Intent?) {
        for (i in intents.filterNotNull()) {
            try {
                return startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                continue
            }
        }
        Toast.makeText(this, R.string.nothing_to_open, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val KEY = "slots"
        val WEB = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
        const val GOOGLE = "com.google.android.googlequicksearchbox"
        const val ASKED = "asked_calendar"
        const val CATEGORY_APP_FILES = "android.intent.category.APP_FILES"      // Intent.* desde Android 10
    }
}
