package com.xeland314.pixeldesk

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.SearchManager
import android.app.WallpaperManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.Toast
import android.window.OnBackInvokedDispatcher

/** La pantalla de inicio. */
class LauncherActivity : Activity(), HomeView.Actions, SheetView.Actions, FolderView.Actions, AdjustView.Actions {
    private val prefs by lazy { getSharedPreferences("home", MODE_PRIVATE) }
    private lateinit var style: Style
    private lateinit var home: HomeView
    private lateinit var drawer: DrawerView
    private lateinit var folder: FolderView
    private lateinit var picker: PickerView
    private lateinit var adjuster: AdjustView
    private lateinit var widgets: Widgets
    private lateinit var room: RoomView
    private val desk by lazy { DeskMode(this) }
    private var near = Spot(false, 0, 0)         // dónde colgar el widget que se elija
    private lateinit var apps: Apps
    private val music by lazy { Music.get(this) }
    private val player by lazy { Player(applicationContext) }
    private var resumed = false
    private var slots: Slots? = null
    /** Si en la última vuelta se colgaron los widgets o se dejaron fuera. */
    private var widgetsShown = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        style = Style(this)
        widgets = Widgets(this, style) {
            home.dropFrames()
            refresh()
        }
        home = HomeView(this, style, this)
        drawer = DrawerView(this, style, this, ::launch)
        picker = PickerView(this, style, widgets, this, ::addWidget)
        adjuster = AdjustView(this, style, this)
        folder = FolderView(this, style, this)
        room = RoomView(this, style)
        val root = FrameLayout(this)
        root.addView(room)                 // debajo de todo, en lugar del fondo
        root.addView(home)
        root.addView(adjuster)
        root.addView(folder)
        root.addView(drawer)
        root.addView(picker)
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
        PixelDeskWallpaper.onActive = ::showRoom
        refresh()
        apps.reload()
    }

    override fun onDestroy() {
        // Al recrearse, la actividad nueva ya puso el suyo.
        if (apps.listener == ::refresh) apps.listener = null
        if (PixelDeskWallpaper.onActive == ::showRoom) PixelDeskWallpaper.onActive = null
        player.cancel()
        super.onDestroy()
    }

    /** El botón de inicio, estando ya en el inicio. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!back()) home.goTo(0)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        room.recat()
        showObjects()
        panned(home.room * style.layout.w * style.u)
        hangInbox()
    }

    override fun onStart() {
        super.onStart()
        // Se pudo encender o apagar en los ajustes.
        showRoom()
        desk.start()
        widgets.start()
        // Se pudieron encender o apagar en los ajustes.
        if (widgets.on != widgetsShown) return refresh()
        if (!widgets.on) return
        // Mientras no miraba se pudo desinstalar la app de alguno.
        val ids = widgets.ids
        if (slots?.items?.values?.any { it is Widget && it.id !in ids } == true) refresh()
    }

    /** La habitación va dentro del inicio mientras no esté de fondo; el sistema puede ponerlo o quitarlo en cualquier momento. */
    private fun showRoom() {
        room.visibility = if (RoomView.needed(this)) View.VISIBLE else View.GONE
        showObjects()
    }

    /** Los objetos solo responden si lo que hay detrás es la habitación, de fondo o dentro del inicio. */
    private fun showObjects() {
        val behind = PixelDeskWallpaper.active || room.visibility == View.VISIBLE
        home.setObjects(if (behind) Scene.objects(assets, if (resources.getBoolean(R.bool.light)) "light" else "dark", style.layout) else emptyMap())
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    /** Cierra lo que haya encima, y si no hay nada vuelve al primer cuarto. */
    private fun back(): Boolean {
        when {
            folder.isOpen -> folder.close()
            picker.isOpen -> closeSheet(picker)
            drawer.isOpen -> closeSheet(drawer)
            adjuster.isOpen -> adjuster.close()
            home.room != 0 -> home.goTo(0)
            else -> return false
        }
        return true
    }

    override fun onStop() {
        super.onStop()
        desk.stop()
        widgets.stop()
        folder.close(animate = false)
        adjuster.close()
        for (s in listOf(drawer, picker)) s.close(animate = false)
        hideHome(false)
    }

    // Donde rige el gesto predictivo llega por el callback de onCreate; aquí, en el resto.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Android antiguo")
    override fun onBackPressed() { back() }      // y del inicio no se sale

    private fun applyInsets(insets: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            home.setBars(b.left, b.top, b.right, b.bottom)
            for (s in listOf(drawer, picker)) s.setBars(b.left, b.top, b.right, maxOf(b.bottom, ime.bottom))
            adjuster.setBars(b.top)
            folder.setBars(b.top, maxOf(b.bottom, ime.bottom))
        } else @Suppress("DEPRECATION") {
            // Con barra de navegación ocultable (ZTE, Android 9) las estables dan 0 abajo y el dock queda debajo de los botones.
            val bottom = if (insets.stableInsetBottom > 0) insets.stableInsetBottom else insets.systemWindowInsetBottom
            home.setBars(insets.stableInsetLeft, insets.stableInsetTop, insets.stableInsetRight, bottom)
            for (s in listOf(drawer, picker)) s.setBars(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            adjuster.setBars(insets.systemWindowInsetTop)
            folder.setBars(insets.systemWindowInsetTop, insets.systemWindowInsetBottom)
        }
    }

    // ── Contenido ──
    override fun onRows(rows: Int) {
        slots = Slots.load(prefs.getString(KEY, "")!!, style.cols, rows).also { s ->
            if (!widgets.on) return@also
            // Los que se quedaron a medias, por ejemplo si se cerró el proceso al configurarlos.
            val used = s.items.values.mapNotNull { (it as? Widget)?.id } + Inbox.ids(this) + prefs.getInt(PENDING, 0)
            for (id in widgets.ids - used.toSet()) widgets.delete(id)
        }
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
        // Apagados, se dejan en su sitio tal cual: al encenderlos vuelven donde estaban.
        val on = widgets.on
        widgetsShown = on
        val ids = if (on) widgets.ids else null
        slots.retain({ ids == null || it in ids }) { it in byKey }               // desinstaladas
        home.show(slots, byKey, widgets = on)
        folder.at?.let { at ->
            val f = slots[at] as? Folder
            if (f == null) folder.close(animate = false) else folder.show(f.keys.mapNotNull(byKey::get))
        }
        hangInbox()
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

    override fun closeSheet(sheet: SheetView) {
        sheet.close()
        hideHome(false)
    }

    override fun sheetCovers(covers: Boolean) {
        PixelDeskWallpaper.covered = covers
        room.covered = covers
    }

    override fun drop(drag: Drag, to: Spot, merge: Boolean) {
        val slots = slots ?: return
        if (!slots.drop(drag.item, to, drag.from, drag.inside, merge)) Toast.makeText(this, R.string.full, Toast.LENGTH_SHORT).show()
        save()
        refresh()
    }

    override fun remove(drag: Drag) {
        val from = drag.from ?: return
        (drag.item as? Widget)?.let { widgets.delete(it.id) }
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

    override fun hold(id: String): Boolean {
        if (id != "deck") return false
        nextOrOpen()
        return true
    }

    // ── Cuartos y widgets ──
    override fun panned(px: Int) {
        PixelDeskWallpaper.pan = px / style.u
        room.pan = px / style.u
        // A otros fondos se les avisa por la vía normal.
        val token = home.windowToken ?: return
        if (!PixelDeskWallpaper.active && room.visibility != View.VISIBLE) WallpaperManager.getInstance(this).setWallpaperOffsets(token, px.toFloat() / ((Slots.ROOMS - 1) * home.width), 0.5f)
    }

    override fun menu(at: Spot, x: Int, y: Int) {
        val u = style.u
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val popup = PopupWindow(box, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        fun option(text: Int, action: () -> Unit) = box.addView(pixelButton(this, style, text) {
            popup.dismiss()
            action()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (widgets.on) option(R.string.hang_widget) {
            near = at
            picker.open()
            hideHome(true)
        }
        // Con la habitación dentro del inicio, el fondo del sistema queda tapado.
        if (room.visibility != View.VISIBLE) option(R.string.change_wallpaper, ::pickWallpaper)
        option(R.string.settings) { startActivity(Intent(this, MainActivity::class.java)) }
        box.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        popup.showAtLocation(home, Gravity.TOP or Gravity.START,
            style.snap(x - box.measuredWidth / 2).coerceIn(2 * u, maxOf(2 * u, home.width - box.measuredWidth - 2 * u)),
            style.snap(y - box.measuredHeight - 8 * u).coerceAtLeast(2 * u))
    }

    override fun frame(id: Int) = widgets.frame(id)

    /** Elegido en la lista: permiso, configuración de su app y, al final, a la pared. */
    private fun addWidget(info: AppWidgetProviderInfo) {
        closeSheet(picker)
        val id = widgets.newId()
        prefs.edit().putInt(PENDING, id).apply()
        if (widgets.bind(id, info)) bound(id) else widgets.askBind(this, id, info, BIND)
    }

    private fun bound(id: Int) {
        val info = widgets.info(id) ?: return settle(id, ok = false)
        if (!widgets.mustConfigure(info)) settle(id, ok = true)
        else if (!widgets.configure(this, id, CONFIGURE)) settle(id, ok = false)
    }

    /** Fin del alta: se cuelga o se devuelve. */
    private fun settle(id: Int, ok: Boolean) {
        prefs.edit().remove(PENDING).apply()
        if (!ok) return widgets.delete(id)
        if (slots == null || apps.list.isEmpty()) return Inbox.add(this, id)      // el proceso acaba de renacer
        hang(id, near)
        save()
        refresh()
    }

    private fun hang(id: Int, near: Spot) {
        val slots = slots
        val info = widgets.info(id)
        if (slots != null && info != null) for (s in listOf(widgets.span(info, slots.rows), widgets.smallest(info, slots.rows))) {
            val at = slots.findFree(s.w, s.h, near) ?: continue
            slots.drop(Widget(id, s.w, s.h), at)
            home.post { home.goTo(at.room) }
            return
        }
        widgets.delete(id)
        Toast.makeText(this, R.string.full, Toast.LENGTH_SHORT).show()
    }

    /** Los que se aceptaron desde otra app van a la pared vacía, no encima de la mesa. */
    private fun hangInbox() {
        val ids = Inbox.ids(this)
        if (ids.isEmpty() || slots == null || apps.list.isEmpty() || !widgets.on) return
        Inbox.clear(this)
        for (id in ids) hang(id, Spot(false, 0, 0, 1))
        save()
        refresh()
    }

    @Deprecated("Sin AndroidX no hay otra forma")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val id = prefs.getInt(PENDING, 0)
        if (id == 0) return
        when (code) {
            BIND -> if (result == RESULT_OK) bound(id) else settle(id, ok = false)
            CONFIGURE -> settle(id, ok = result == RESULT_OK)
        }
    }

    override fun adjust(at: Spot) {
        val w = slots?.get(at) as? Widget ?: return
        val info = widgets.info(w.id) ?: return
        adjuster.open(at, w, widgets.smallest(info, slots!!.rows),
            wide = info.resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0,
            tall = info.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0,
            configurable = widgets.canConfigure(info))
    }

    override fun resize(from: Spot, to: Spot, w: Int, h: Int): Boolean {
        if (slots?.resize(from, to, w, h) != true) return false
        save()
        refresh()
        return true
    }

    override fun pixelate(at: Spot, on: Boolean) {
        slots?.pixelate(at, on)
        save()
        refresh()
    }

    override fun configure(at: Spot) {
        val w = slots?.get(at) as? Widget ?: return
        adjuster.close()
        if (!widgets.configure(this, w.id, RECONFIGURE)) Toast.makeText(this, R.string.nothing_to_open, Toast.LENGTH_SHORT).show()
    }

    override fun cellsRect(at: Spot, w: Int, h: Int) = home.rect(at, w, h)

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
        const val PENDING = "pending_widget"
        const val BIND = 1
        const val CONFIGURE = 2
        const val RECONFIGURE = 3
        const val CATEGORY_APP_FILES = "android.intent.category.APP_FILES"      // Intent.* desde Android 10
    }
}
