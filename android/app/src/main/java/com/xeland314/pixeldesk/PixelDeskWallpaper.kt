package com.xeland314.pixeldesk

import android.app.KeyguardManager
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.res.Configuration
import android.graphics.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale

/** El fondo animado: 8 pasos por segundo, y solo mientras se ve. */
class PixelDeskWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = RoomEngine()

    /** El modo claro u oscuro del sistema elige la variante de la escena. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        for (e in engines) e.rebuild()
    }

    private fun theme(): String {
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return if (night == Configuration.UI_MODE_NIGHT_NO) "light" else "dark"
    }

    private inner class RoomEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val step = Runnable { onStep() }
        private val power = getSystemService(PowerManager::class.java)
        private val matrix = Matrix()
        /** Píxeles de escena que se ha apartado la vista; en el bloqueo y la vista previa, ninguno. */
        private val shift get() = if (locked || isPreview) 0 else pan
        private val away get() = scene?.let { shift >= it.layout.w } ?: false

        private var width = 0
        private var height = 0
        private var sceneTheme = ""
        private var scene: Scene? = null
        private var cat: Cat? = null
        private var hiddenAt = NEVER
        private var deck: Deck? = null
        private var drawn: Shown? = null   // lo que hay en pantalla
        private var composed: Shown? = null   // lo que hay en el cuadro de la escena
        private var running = false
        private var steps = 0
        private var locked = true          // bloqueado: los eventos no se enseñan
        private val keyguard = getSystemService(KeyguardManager::class.java)
        private val music = Music.get(this@PixelDeskWallpaper)
        private val agenda = Agenda.get(this@PixelDeskWallpaper)
        private var page: Page? = null
        private var pageOf: List<Any>? = null

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            engines += this
            // Desde ahora, si el sistema quita el fondo, el inicio la dibuja por su cuenta.
            if (isHome) RoomView.wasWallpaper(this@PixelDeskWallpaper)
            onActive?.invoke()
        }

        override fun onDestroy() {
            engines -= this
            onActive?.invoke()
            handler.removeCallbacks(step)
            super.onDestroy()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
            super.onSurfaceChanged(holder, format, w, h)
            width = w
            height = h
            rebuild()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            render(force = true)
        }

        /** Si es el fondo del inicio, y no una vista previa ni solo el del bloqueo. */
        val isHome get() = !isPreview && (Build.VERSION.SDK_INT < 34 || wallpaperFlags and WallpaperManager.FLAG_SYSTEM != 0)

        override fun onVisibilityChanged(visible: Boolean) = update()

        /** Arranca o para según se vea o no. */
        fun update() {
            val run = isVisible && (!covered || isPreview)
            if (run == running) return
            running = run
            handler.removeCallbacks(step)
            if (run) {
                agenda.refresh()
                steps = 0
                onStep()
            } else {
                if (hiddenAt == SEEN) hiddenAt = SystemClock.elapsedRealtime()
                // Que al encender bloqueado no asome el último cuadro con el evento.
                if (!isVisible) {
                    locked = true
                    render(force = false)
                }
            }
        }

        /** El inicio ha movido la vista. */
        fun look() {
            if (!running) return
            locked = keyguard.isKeyguardLocked
            val wasAway = drawn?.let { d -> scene?.let { d.shift >= it.layout.w } } ?: false
            render(force = false)
            if (wasAway != away) {
                handler.removeCallbacks(step)
                handler.postDelayed(step, STEP_MS)
            }
        }

        override fun onComputeColors(): WallpaperColors? = scene?.let { WallpaperColors.fromBitmap(it.backdrop()) }

        /** Rehace la escena si cambió el tema o el tamaño. */
        fun rebuild() {
            if (width <= 0 || height <= 0) return
            val layout = Layout.fit(width, height)
            if (scene?.layout == layout && sceneTheme == theme()) return
            sceneTheme = theme()
            composed = null
            scene = Scene(assets, sceneTheme, layout, CatLook.current(this@PixelDeskWallpaper)).also {
                if (cat == null) {
                    cat = Cat(it.anim)
                    deck = Deck(it.anim.getValue("arm"), it.anim.getValue("spin"))
                    resumeCat()
                }
            }
            render(force = true)
        }

        fun recat() {
            scene?.look = CatLook.current(this@PixelDeskWallpaper)
            render(force = true)
        }

        private fun resumeCat() {
            val now = SystemClock.elapsedRealtime()
            val hidden = if (hiddenAt == NEVER) Long.MAX_VALUE else now - hiddenAt
            val c = cat ?: return
            c.resume(now, Cat.isNight(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)), hidden)
            hiddenAt = SEEN
        }

        private fun onStep() {
            if (!running) return
            if (steps++ % 8 == 0) locked = keyguard.isKeyguardLocked
            if (away) {
                // Desde otro cuarto no se ve nada que se mueva: basta con seguir la luz.
                if (hiddenAt == SEEN) hiddenAt = SystemClock.elapsedRealtime()
                render(force = false)
                steps = 0
                handler.postDelayed(step, AWAY_MS)
                return
            }
            if (hiddenAt != SEEN) resumeCat()
            // En ahorro de energía el gato se queda quieto y solo avanza el reloj.
            val saving = power.isPowerSaveMode
            render(force = false, animate = !saving)
            handler.postDelayed(step, if (saving) SAVING_MS else STEP_MS - SystemClock.uptimeMillis() % STEP_MS)
        }

        /** La hoja del calendario; se recalcula cada minuto o si cambia algo. */
        private fun page(hour: Int, minute: Int): Page {
            val shown = if (locked) emptyList() else agenda.events
            val zone = ZoneId.systemDefault()
            val from = listOf(hour, minute, shown, zone)
            page?.let { if (pageOf == from) return it }
            pageOf = from
            return Page.of(shown, System.currentTimeMillis(), zone, Locale.getDefault()).also { page = it }
        }

        private fun render(force: Boolean, animate: Boolean = false) {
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
            if (relit) {
                composed = null
                notifyColorsChanged()
            }

            // Si el paso se vería igual que el anterior, no se toca la pantalla.
            val cursor = !animate || time.get(Calendar.SECOND) % 2 == 0
            val z = if (cat.z < 0) -1 else cat.z / 2          // las «Z» suben cada 2 pasos
            val shift = shift
            val near = shift < scene.layout.w
            val now = if (near) Shown(shift, minute, cursor, cat.frame, z, deck.frame, deck.notes) else Shown(shift)
            if (!force && !relit && now == drawn) return

            // Al deslizar entre cuartos se repite el mismo cuadro en otro sitio.
            if (near && (force || now.copy(shift = composed?.shift ?: -1) != composed)) {
                scene.draw(cat, deck, hour, minute, cursor)
                composed = now
            }
            val holder = surfaceHolder
            if (!holder.surface.isValid) return
            val canvas = holder.lockHardwareCanvas() ?: return
            try {
                // Sin filtro: píxeles duros. La pared vacía sigue la rejilla de la habitación.
                if (shift > 0) canvas.drawBitmap(scene.bare, at(-(shift % Scene.TILE)), null)
                if (near) canvas.drawBitmap(scene.frame, at(-shift), null)
                drawn = now
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }

        private fun at(x: Int) = matrix.apply {
            val s = scene!!.layout.scale.toFloat()
            setTranslate(x.toFloat(), 0f)
            postScale(s, s)
        }
    }

    private data class Shown(
        val shift: Int, val minute: Int = 0, val cursor: Boolean = false, val cat: Int = 0, val z: Int = 0,
        val deck: Int = 0, val notes: List<Deck.Note> = emptyList(),
    )

    companion object {
        private val engines = mutableSetOf<RoomEngine>()

        /**
         * Si el fondo puesto es este. WallpaperManager.wallpaperInfo no sirve: en
         * algunos Android 13 da null aunque lo sea.
         */
        val active get() = engines.any { it.isHome }

        /** Avisa de que [active] puede haber cambiado. */
        var onActive: (() -> Unit)? = null

        /** El inicio avisa de que su cajón tapa el fondo: no hace falta moverse. */
        var covered = false
            set(value) {
                field = value
                for (e in engines) e.update()
            }

        /** Píxeles de escena que el inicio ha apartado la vista hacia los otros cuartos. */
        var pan = 0
            set(value) {
                field = value
                for (e in engines) e.look()
            }

        /** Se ha elegido otro gato. */
        fun recat() {
            for (e in engines) e.recat()
        }

        internal const val STEP_MS = 125L
        internal const val AWAY_MS = 1_000L
        internal const val SAVING_MS = 5_000L
        internal const val NEVER = -1L
        /** El gato está a la vista. */
        internal const val SEEN = -2L
    }
}
