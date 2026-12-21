package com.xeland314.pixeldesk

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale

/**
 * La habitación dibujada dentro del inicio, detrás de los iconos. Es para cuando
 * no está de fondo animado: hay móviles que no dejan elegirlo, como muchos
 * Android Go, y otros que lo quitan al cerrar la app para liberar memoria. Hace
 * lo mismo que [PixelDeskWallpaper], pero en la ventana del inicio, y se para en
 * cuanto se abre otra app.
 */
@SuppressLint("ViewConstructor")
class RoomView(context: Context, private val style: Style) : View(context) {
    private val step = Runnable { onStep() }
    private val power = context.getSystemService(PowerManager::class.java)
    private val music = Music.get(context)
    private val agenda = Agenda.get(context)
    private val matrix = Matrix()
    private val paint = Paint().apply { isFilterBitmap = false }       // píxeles duros

    private var scene: Scene? = null
    private var cat: Cat? = null
    private var deck: Deck? = null
    private var hiddenAt = PixelDeskWallpaper.NEVER
    private var drawn: Shown? = null      // lo que hay en pantalla
    private var composed: Shown? = null   // lo que hay en el cuadro de la escena
    private var running = false
    private var page: Page? = null
    private var pageOf: List<Any>? = null

    /** Píxeles de escena que el inicio ha apartado la vista hacia los otros cuartos. */
    var pan = 0
        set(value) {
            if (field == value) return
            val wasAway = away
            field = value
            tick(animate = false)
            if (running && wasAway != away) {
                removeCallbacks(step)
                postDelayed(step, PixelDeskWallpaper.STEP_MS)
            }
        }

    /** Un cajón la tapa entera: no hace falta moverse. */
    var covered = false
        set(value) {
            field = value
            update()
        }

    private val away get() = scene?.let { pan >= it.layout.w } ?: false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuild()
        update()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        update()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        update()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        update()
    }

    /** Arranca o para según se vea o no. */
    private fun update() {
        val run = isAttachedToWindow && isShown && windowVisibility == VISIBLE && !covered && width > 0
        if (run == running) return
        running = run
        removeCallbacks(step)
        if (run) {
            agenda.refresh()
            onStep()
        } else if (hiddenAt == PixelDeskWallpaper.SEEN) {
            hiddenAt = SystemClock.elapsedRealtime()
        }
    }

    /** La escena se hace con el encaje del inicio, para que los objetos caigan donde se tocan. */
    private fun rebuild() {
        if (width <= 0 || height <= 0 || scene != null) return
        val look = CatLook.current(context)
        val theme = if (resources.getBoolean(R.bool.light)) "light" else "dark"
        composed = null
        scene = Scene(context.assets, theme, style.layout, look).also {
            cat = Cat(it.anim)
            deck = Deck(it.anim.getValue("arm"), it.anim.getValue("spin"))
            resumeCat()
        }
        tick(animate = false, force = true)
    }

    /** Por si se ha cambiado de gato en los ajustes. */
    fun recat() {
        val scene = scene ?: return
        val look = CatLook.current(context)
        if (look.json == scene.look.json) return
        scene.look = look
        tick(animate = false, force = true)
    }

    private fun resumeCat() {
        val now = SystemClock.elapsedRealtime()
        val hidden = if (hiddenAt == PixelDeskWallpaper.NEVER) Long.MAX_VALUE else now - hiddenAt
        cat?.resume(now, Cat.isNight(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)), hidden) ?: return
        hiddenAt = PixelDeskWallpaper.SEEN
    }

    private fun onStep() {
        if (!running) return
        if (away) {
            // Desde otro cuarto no se ve nada que se mueva: basta con seguir la luz.
            if (hiddenAt == PixelDeskWallpaper.SEEN) hiddenAt = SystemClock.elapsedRealtime()
            tick(animate = false)
            postDelayed(step, PixelDeskWallpaper.AWAY_MS)
            return
        }
        if (hiddenAt != PixelDeskWallpaper.SEEN) resumeCat()
        // En ahorro de energía el gato se queda quieto y solo avanza el reloj.
        val saving = power.isPowerSaveMode
        tick(animate = !saving)
        val step = PixelDeskWallpaper.STEP_MS
        postDelayed(this.step, if (saving) PixelDeskWallpaper.SAVING_MS else step - SystemClock.uptimeMillis() % step)
    }

    /** La hoja del calendario; se recalcula cada minuto o si cambia algo. Con el inicio a la vista, el móvil ya está desbloqueado. */
    private fun page(hour: Int, minute: Int): Page {
        val shown = agenda.events
        val zone = ZoneId.systemDefault()
        val from = listOf(hour, minute, shown, zone)
        page?.let { if (pageOf == from) return it }
        pageOf = from
        return Page.of(shown, System.currentTimeMillis(), zone, Locale.getDefault()).also { page = it }
    }

    /** Avanza un paso y, si cambió algo, compone el cuadro y pide redibujar. */
    private fun tick(animate: Boolean, force: Boolean = false) {
        val scene = scene ?: return
        val cat = cat ?: return
        val deck = deck ?: return
        val time = Calendar.getInstance()
        val hour = time.get(Calendar.HOUR_OF_DAY)
        val minute = time.get(Calendar.MINUTE)
        if (animate) {
            cat.tick(SystemClock.elapsedRealtime(), Cat.isNight(hour), music.playing)
            deck.tick(music.playing)
        }
        val relit = scene.setTime(hour, minute, page(hour, minute))
        if (relit) composed = null

        // Si el paso se vería igual que el anterior, no se toca la pantalla.
        val cursor = !animate || time.get(Calendar.SECOND) % 2 == 0
        val z = if (cat.z < 0) -1 else cat.z / 2          // las «Z» suben cada 2 pasos
        val near = pan < scene.layout.w
        val now = if (near) Shown(pan, minute, cursor, cat.frame, z, deck.frame, deck.notes) else Shown(pan)
        if (!force && !relit && now == drawn) return

        // Al deslizar entre cuartos se repite el mismo cuadro en otro sitio.
        if (near && (force || now.copy(shift = composed?.shift ?: -1) != composed)) {
            scene.draw(cat, deck, hour, minute, cursor)
            composed = now
        }
        drawn = now
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val scene = scene ?: return
        val shift = drawn?.shift ?: pan
        // La pared vacía sigue la rejilla de la habitación.
        if (shift > 0) canvas.drawBitmap(scene.bare, at(-(shift % Scene.TILE)), paint)
        if (shift < scene.layout.w) canvas.drawBitmap(scene.frame, at(-shift), paint)
    }

    private fun at(x: Int) = matrix.apply {
        val s = style.u.toFloat()
        setTranslate(x.toFloat(), 0f)
        postScale(s, s)
    }

    private data class Shown(
        val shift: Int, val minute: Int = 0, val cursor: Boolean = false, val cat: Int = 0, val z: Int = 0,
        val deck: Int = 0, val notes: List<Deck.Note> = emptyList(),
    )

    companion object {
        /** Si el móvil deja elegir un fondo animado. Android Go suele quitar el selector. */
        fun canPickLiveWallpaper(context: Context): Boolean {
            val pm = context.packageManager
            return listOf(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER, WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
                .any { pm.queryIntentActivities(Intent(it), 0).isNotEmpty() }
        }

        /** Si se quiere la habitación detrás del inicio. De serie, donde no se puede poner de fondo. */
        fun enabled(context: Context) = prefs(context).let { it.getBoolean(ON, !canPickLiveWallpaper(context)) }

        /** Hay que dibujarla dentro del inicio: se quiere y no está ya de fondo. */
        fun needed(context: Context) = enabled(context) && !PixelDeskWallpaper.active

        fun setEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean(ON, on).apply()

        /** Estuvo de fondo animado: se enciende, salvo que ya se eligiera otra cosa en los ajustes. */
        fun wasWallpaper(context: Context) {
            if (!prefs(context).contains(ON)) setEnabled(context, true)
        }

        private fun prefs(context: Context) = context.getSharedPreferences("home", Context.MODE_PRIVATE)

        private const val ON = "room_inside"
    }
}
