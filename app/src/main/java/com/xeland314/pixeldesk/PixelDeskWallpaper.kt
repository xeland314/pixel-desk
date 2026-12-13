package com.xeland314.pixeldesk

import android.app.WallpaperColors
import android.content.res.Configuration
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.util.Calendar

/** El fondo animado: 8 pasos por segundo, y solo mientras se ve. */
class PixelDeskWallpaper : WallpaperService() {
    private val engines = mutableSetOf<RoomEngine>()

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

        private var width = 0
        private var height = 0
        private var sceneTheme = ""
        private var scene: Scene? = null
        private var cat: Cat? = null
        private var hiddenAt = NEVER
        private var drawn = 0L             // resumen de lo que hay en pantalla

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            engines += this
        }

        override fun onDestroy() {
            engines -= this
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

        override fun onVisibilityChanged(visible: Boolean) {
            handler.removeCallbacks(step)
            if (visible) {
                resumeCat()
                onStep()
            } else {
                hiddenAt = SystemClock.elapsedRealtime()
            }
        }

        override fun onComputeColors(): WallpaperColors? = scene?.let { WallpaperColors.fromBitmap(it.backdrop()) }

        /** Rehace la escena si cambió el tema o el tamaño. */
        fun rebuild() {
            if (width <= 0 || height <= 0) return
            val layout = Layout.fit(width, height)
            if (scene?.layout == layout && sceneTheme == theme()) return
            sceneTheme = theme()
            scene = Scene(assets, sceneTheme, layout).also {
                if (cat == null) {
                    cat = Cat(it.anim)
                    resumeCat()
                }
            }
            matrix.setScale(layout.scale.toFloat(), layout.scale.toFloat())
            render(force = true)
        }

        private fun resumeCat() {
            val now = SystemClock.elapsedRealtime()
            val hidden = if (hiddenAt == NEVER) Long.MAX_VALUE else now - hiddenAt
            val c = cat ?: return
            c.resume(now, Cat.isNight(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)), hidden)
            hiddenAt = now
        }

        private fun onStep() {
            if (!isVisible) return
            // En ahorro de energía el gato se queda quieto y solo avanza el reloj.
            val saving = power.isPowerSaveMode
            render(force = false, animate = !saving)
            handler.postDelayed(step, if (saving) SAVING_MS else STEP_MS - SystemClock.uptimeMillis() % STEP_MS)
        }

        private fun render(force: Boolean, animate: Boolean = false) {
            val scene = scene ?: return
            val cat = cat ?: return
            val time = Calendar.getInstance()
            val hour = time.get(Calendar.HOUR_OF_DAY)
            val minute = time.get(Calendar.MINUTE)
            if (animate) cat.tick(SystemClock.elapsedRealtime(), Cat.isNight(hour))
            val relit = scene.setTime(hour, minute)
            if (relit) notifyColorsChanged()

            // Si el paso se vería igual que el anterior, no se toca la pantalla.
            val cursor = !animate || time.get(Calendar.SECOND) % 2 == 0
            var key = (hour * 60 + minute).toLong()
            key = key * 2 + (if (cursor) 1 else 0)
            key = key * 32 + (if (cat.z < 0) 0 else cat.z / 2 + 1)   // las «Z» suben cada 2 pasos
            key = key * 4096 + cat.frame
            if (!force && !relit && key == drawn) return

            scene.draw(cat, hour, minute, cursor)
            val holder = surfaceHolder
            if (!holder.surface.isValid) return
            val canvas = holder.lockHardwareCanvas() ?: return
            try {
                canvas.drawBitmap(scene.frame, matrix, null)   // sin filtro: píxeles duros
                drawn = key
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }
    }

    private companion object {
        const val STEP_MS = 125L
        const val SAVING_MS = 5_000L
        const val NEVER = -1L
    }
}
