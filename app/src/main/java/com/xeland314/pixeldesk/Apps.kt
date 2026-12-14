package com.xeland314.pixeldesk

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.text.Collator
import java.util.concurrent.Executors

/** Icono ya pixelado: el dibujo y su contorno, en celdas. */
class Icon(val cells: IntArray) {
    val art: Bitmap = Bitmap.createBitmap(cells, PixelArt.GRID, PixelArt.GRID, Bitmap.Config.ARGB_8888)
    /** Contorno en blanco: se tiñe al dibujar. */
    val edge: Bitmap = PixelArt.outline(cells).let { e ->
        Bitmap.createBitmap(IntArray(e.size) { if (e[it]) Color.WHITE else 0 }, PixelArt.GRID, PixelArt.GRID, Bitmap.Config.ARGB_8888)
    }
}

class App(val component: ComponentName, val user: UserHandle, val key: String, val label: String, val work: Boolean, val icon: Icon?)

/**
 * Las apps instaladas, con sus iconos pixelados. Vive lo que el proceso; los
 * iconos se guardan en disco para que el inicio salga de inmediato.
 */
class Apps private constructor(private val context: Context) {
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val file = File(context.cacheDir, "icons-v$FORMAT.bin")
    private val arts = HashMap<String, IntArray>()       // solo en el hilo de trabajo
    private val icons = HashMap<String, Icon>()          // ídem
    private var loaded = false                           // ídem

    /** Por orden alfabético. Vacía hasta la primera carga. */
    var list: List<App> = emptyList()
        private set
    var listener: (() -> Unit)? = null

    init {
        launcher.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(name: String, user: UserHandle) = reload()
            override fun onPackageAdded(name: String, user: UserHandle) = reload()
            override fun onPackageChanged(name: String, user: UserHandle) = reload()
            override fun onPackagesAvailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
            override fun onPackagesUnavailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        }, main)
    }

    fun reload() = worker.execute {
        if (!loaded) { loaded = true; read() }
        val mine = Process.myUserHandle()
        val found = launcher.profiles.flatMap { user ->
            launcher.getActivityList(null, user).filter { it.componentName.packageName != context.packageName || user != mine }
        }
        // La ruta del APK cambia con cada actualización: sirve de versión.
        val ids = found.associateWith { "${it.componentName.flattenToString()}@${it.applicationInfo.sourceDir}" }
        fun publish() {
            val order = Collator.getInstance()
            val apps = found.map { info ->
                val serial = users.getSerialNumberForUser(info.user)
                val id = ids.getValue(info)
                val icon = icons[id] ?: arts[id]?.let { art -> Icon(art).also { icons[id] = it } }
                App(info.componentName, info.user, "$serial/${info.componentName.flattenToString()}", info.label.toString().trim(), info.user != mine, icon)
            }.sortedWith { a, b -> order.compare(a.label, b.label) }
            main.post { list = apps; listener?.invoke() }
        }
        val missing = found.filter { ids.getValue(it) !in arts }
        if (missing.size < found.size || found.isEmpty()) publish()      // lo que ya se sabe, cuanto antes
        for (info in missing) arts[ids.getValue(info)] = draw(info)
        if (missing.isNotEmpty()) publish()
        val stale = arts.keys.retainAll(ids.values.toSet())
        icons.keys.retainAll(arts.keys)
        if (stale || missing.isNotEmpty()) write()
    }

    private fun draw(info: LauncherActivityInfo): IntArray {
        val size = PixelArt.GRID * PixelArt.CELL
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val lo = PixelArt.CELL
        val hi = size - PixelArt.CELL
        val d = info.getIcon(0) ?: context.packageManager.defaultActivityIcon
        if (d is AdaptiveIconDrawable) {
            // Las capas miden 108 dp y solo se ven los 72 centrales.
            val extra = (hi - lo) / 4
            for (layer in listOf(d.background, d.foreground)) {
                layer?.setBounds(lo - extra, lo - extra, hi + extra, hi + extra)
                layer?.draw(c)
            }
        } else {
            d.setBounds(lo, lo, hi, hi)
            d.draw(c)
        }
        val px = IntArray(size * size)
        bmp.getPixels(px, 0, size, 0, 0, size, size)
        bmp.recycle()
        return PixelArt.pixelate(px, tile = d is AdaptiveIconDrawable)
    }

    private fun read() {
        if (!file.exists()) return
        try {
            DataInputStream(file.inputStream().buffered()).use { s ->
                repeat(s.readInt()) { arts[s.readUTF()] = IntArray(PixelArt.GRID * PixelArt.GRID) { s.readInt() } }
            }
        } catch (e: IOException) {
            Log.w(TAG, "caché de iconos ilegible, se rehace", e)
            arts.clear()
        }
    }

    private fun write() {
        val tmp = File(file.path + ".tmp")
        try {
            DataOutputStream(tmp.outputStream().buffered()).use { s ->
                s.writeInt(arts.size)
                for ((id, art) in arts) { s.writeUTF(id); for (p in art) s.writeInt(p) }
            }
            if (!tmp.renameTo(file)) throw IOException("no se pudo renombrar")
        } catch (e: IOException) {
            Log.w(TAG, "no se guardó la caché de iconos", e)
        }
    }

    companion object {
        private const val TAG = "PixelDesk"
        private const val FORMAT = 1          // subir al cambiar PixelArt
        private var instance: Apps? = null

        /** Solo desde el hilo principal. */
        fun get(context: Context) = instance ?: Apps(context.applicationContext).also { instance = it }
    }
}
