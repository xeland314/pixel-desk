package com.xeland314.pixeldesk

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject

/**
 * Compone la habitación a baja resolución a partir de los sprites horneados
 * (assets/<tema>/<luz>). Lo quieto se guarda en [still] y solo se rehace al
 * cambiar la luz, la hora o el tamaño; en cada paso se copia y se pone el gato.
 */
class Scene(private val assets: AssetManager, private val theme: String, val layout: Layout) {
    private class Sprites(val room: Bitmap, val wall: Bitmap, val desk: Bitmap, val cat: Bitmap)

    private val spec = JSONObject(assets.open("$theme/scene.json").use { it.readBytes().decodeToString() })
    private val frames = spec.getJSONArray("frames").let { a -> Array(a.length()) { a.getJSONArray(it).ints() } }
    val anim: Map<String, IntArray> = spec.getJSONObject("anim").let { o -> o.keys().asSequence().associateWith { o.getJSONArray(it).ints() } }
    private val pixels = Pixels(spec.getJSONObject("colors").let { o -> o.keys().asSequence().associateWith { Color.parseColor(o.getString(it)) } })
    private val zs = spec.getJSONArray("z").let { a -> List(a.length()) { a.getJSONObject(it).point() } }

    private val still = Bitmap.createBitmap(layout.w, layout.h, Bitmap.Config.ARGB_8888)
    private val stillCanvas = Canvas(still)
    /** Cuadro terminado, en píxeles de escena. */
    val frame: Bitmap = Bitmap.createBitmap(layout.w, layout.h, Bitmap.Config.ARGB_8888)
    private val frameCanvas = Canvas(frame)

    private val loaded = HashMap<String, Sprites>(2)
    private var light: Light? = null
    private var hour = -1
    private val paint = Paint()
    private val src = Rect()
    private val dst = Rect()

    /** Ajusta la luz y el cielo; devuelve true si hubo que rehacer lo quieto. */
    fun setTime(hour: Int, minute: Int): Boolean {
        val next = Light.at(hour + minute / 60f)
        if (next == light && hour == this.hour) return false
        light = next
        this.hour = hour
        loaded.keys.retainAll(setOf(next.from, next.to))
        eachLight { s -> drawRoom(s) }
        // El cielo va detrás del sprite de la pared, que tiene ahí un hueco.
        spec.getJSONObject("sky").point().let { (x, y) ->
            stillCanvas.at(layout.x + x, layout.y + y + layout.wallShift) { pixels.sky(it, hour) }
        }
        eachLight { s -> place(stillCanvas, s.wall, "wall", layout.wallShift) }
        return true
    }

    /** Dibuja un paso completo en [frame]. */
    fun draw(cat: Cat, hour: Int, minute: Int, cursor: Boolean) {
        frameCanvas.drawBitmap(still, 0f, 0f, null)
        spec.getJSONObject("crt").point().let { (x, y) ->
            frameCanvas.at(layout.x + x, layout.y + y) { pixels.crt(it, hour, minute, cursor) }
        }
        eachLight { s -> place(frameCanvas, s.desk, "desk", 0) }
        val (ax, ay, w, h, x) = frames[cat.frame]
        val y = frames[cat.frame][5]
        src.set(ax, ay, ax + w, ay + h)
        dst.set(0, 0, w, h)
        dst.offset(layout.x + x, layout.y + y)
        eachLight { s -> frameCanvas.drawBitmap(s.cat, src, dst, paint) }
        if (cat.z >= 0) zs.forEachIndexed { i, (zx, zy) ->
            val t = (cat.z + i * 12) % 24
            pixels.z(frameCanvas, layout.x + zx + (t shr 3), layout.y + zy - (t shr 1))
        }
    }

    /** Lo quieto, para que el sistema saque de ahí los colores del tema. */
    fun backdrop(): Bitmap = still

    /** Ejecuta [block] con la luz de partida y, encima, la de llegada a medias. */
    private inline fun eachLight(block: (Sprites) -> Unit) {
        val l = light ?: return
        paint.alpha = 255
        block(sprites(l.from))
        if (l.mix > 0) {
            paint.alpha = 255 * l.mix / 8
            block(sprites(l.to))
            paint.alpha = 255
        }
    }

    private fun drawRoom(s: Sprites) {
        // Columna de 8 px que se repite, en fase con el centro de la mesa.
        val y = layout.y + spec.getJSONObject("room").getInt("y")
        var x = layout.x % 8 - 8
        while (x < layout.w) {
            stillCanvas.drawBitmap(s.room, x.toFloat(), y.toFloat(), paint)
            x += 8
        }
        // Pantallas más altas que el sprite: se repite la rejilla hacia arriba.
        var top = y
        while (top > 0) {
            top -= 8
            src.set(0, 0, 8, 8)
            x = layout.x % 8 - 8
            while (x < layout.w) {
                dst.set(x, top, x + 8, top + 8)
                stillCanvas.drawBitmap(s.room, src, dst, paint)
                x += 8
            }
        }
    }

    private fun place(c: Canvas, b: Bitmap, name: String, dy: Int) {
        val (x, y) = spec.getJSONObject(name).point()
        c.drawBitmap(b, (layout.x + x).toFloat(), (layout.y + y + dy).toFloat(), paint)
    }

    private fun sprites(light: String) = loaded.getOrPut(light) {
        fun load(name: String) = assets.open("$theme/$light/$name.png").use { BitmapFactory.decodeStream(it) }!!
        Sprites(load("room"), load("wall"), load("desk"), load("cat"))
    }

    private inline fun Canvas.at(x: Int, y: Int, block: (Canvas) -> Unit) {
        save()
        translate(x.toFloat(), y.toFloat())
        block(this)
        restore()
    }

    private fun JSONArray.ints() = IntArray(length()) { getInt(it) }
    private fun JSONObject.point() = getInt("x") to getInt("y")
}
