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
class Scene(private val assets: AssetManager, private val theme: String, val layout: Layout, look: CatLook) {
    private class Sprites(val room: Bitmap, val wall: Bitmap, val desk: Bitmap, val deck: Bitmap, val cat: Bitmap)

    private val spec = JSONObject(assets.open("$theme/scene.json").use { it.readBytes().decodeToString() })
    private val catFrames = frames("frames")
    private val deckFrames = frames("deckFrames")
    val anim: Map<String, IntArray> = spec.getJSONObject("anim").let { o -> o.keys().asSequence().associateWith { o.getJSONArray(it).ints() } }
    private val pixels = Pixels(spec.getJSONObject("colors").let { o -> o.keys().asSequence().associateWith { Color.parseColor(o.getString(it)) } })
    private val zs = spec.getJSONArray("z").let { a -> List(a.length()) { a.getJSONObject(it).point() } }

    private val still = Bitmap.createBitmap(layout.w, layout.h, Bitmap.Config.ARGB_8888)
    private val stillCanvas = Canvas(still)
    /** Pared y suelo sin nada: los demás cuartos. Le sobra un periodo de la rejilla. */
    val bare: Bitmap = Bitmap.createBitmap(layout.w + TILE, layout.h, Bitmap.Config.ARGB_8888)
    private val bareCanvas = Canvas(bare)
    /** Cuadro terminado, en píxeles de escena. */
    val frame: Bitmap = Bitmap.createBitmap(layout.w, layout.h, Bitmap.Config.ARGB_8888)
    private val frameCanvas = Canvas(frame)

    private val loaded = HashMap<String, Sprites>(2)

    /** El gato que vive aquí. */
    var look = look
        set(value) {
            field = value
            loaded.clear()
        }
    private var light: Light? = null
    private var hour = -1
    private var page: Page? = null
    private val paint = Paint()
    private val src = Rect()
    private val dst = Rect()

    /** Ajusta la luz, el cielo y el calendario; devuelve true si hubo que rehacer lo quieto. */
    fun setTime(hour: Int, minute: Int, page: Page): Boolean {
        val next = Light.at(hour + minute / 60f)
        if (next == light && hour == this.hour && page == this.page) return false
        this.page = page
        light = next
        this.hour = hour
        loaded.keys.retainAll(setOf(next.from, next.to))
        eachLight { s -> drawRoom(bareCanvas, s) }
        stillCanvas.drawBitmap(bare, 0f, 0f, null)
        // El cielo y la hoja van detrás del sprite de la pared, que tiene ahí huecos.
        spec.getJSONObject("sky").point().let { (x, y) ->
            stillCanvas.at(layout.x + x, layout.y + y + layout.wallShift) { pixels.sky(it, hour) }
        }
        spec.getJSONObject("page").point().let { (x, y) ->
            stillCanvas.at(layout.x + x, layout.y + y + layout.wallShift) { pixels.page(it, page) }
        }
        eachLight { s -> place(stillCanvas, s.wall, "wall", layout.wallShift) }
        return true
    }

    /** Dibuja un paso completo en [frame]. */
    fun draw(cat: Cat, deck: Deck, hour: Int, minute: Int, cursor: Boolean) {
        frameCanvas.drawBitmap(still, 0f, 0f, null)
        spec.getJSONObject("crt").point().let { (x, y) ->
            frameCanvas.at(layout.x + x, layout.y + y) { pixels.crt(it, hour, minute, cursor) }
        }
        eachLight { s -> place(frameCanvas, s.desk, "desk", 0) }
        sprite(deckFrames[deck.frame]) { it.deck }
        sprite(catFrames[cat.frame]) { it.cat }
        for (n in deck.notes) pixels.note(frameCanvas, n, layout.x + n.x, layout.y + n.y)
        if (cat.z >= 0) zs.forEachIndexed { i, (zx, zy) ->
            val t = (cat.z + i * 12) % 24
            pixels.z(frameCanvas, layout.x + zx + (t shr 3), layout.y + zy - (t shr 1))
        }
    }

    /** Pinta un cuadro de un atlas; [f] es x, y, ancho, alto y posición en la escena. */
    private inline fun sprite(f: IntArray, atlas: (Sprites) -> Bitmap) {
        src.set(f[0], f[1], f[0] + f[2], f[1] + f[3])
        dst.set(0, 0, f[2], f[3])
        dst.offset(layout.x + f[4], layout.y + f[5])
        eachLight { s -> frameCanvas.drawBitmap(atlas(s), src, dst, paint) }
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

    private fun drawRoom(c: Canvas, s: Sprites) {
        // Columna de 8 px que se repite, en fase con el centro de la mesa.
        val y = layout.y + spec.getJSONObject("room").getInt("y")
        var x = layout.x % TILE - TILE
        while (x < bare.width) {
            c.drawBitmap(s.room, x.toFloat(), y.toFloat(), paint)
            x += TILE
        }
        // Pantallas más altas que el sprite: se repite la rejilla hacia arriba.
        var top = y
        while (top > 0) {
            top -= TILE
            src.set(0, 0, TILE, TILE)
            x = layout.x % TILE - TILE
            while (x < bare.width) {
                dst.set(x, top, x + TILE, top + TILE)
                c.drawBitmap(s.room, src, dst, paint)
                x += TILE
            }
        }
    }

    private fun place(c: Canvas, b: Bitmap, name: String, dy: Int) {
        val (x, y) = spec.getJSONObject(name).point()
        c.drawBitmap(b, (layout.x + x).toFloat(), (layout.y + y + dy).toFloat(), paint)
    }

    private fun sprites(light: String) = loaded.getOrPut(light) {
        fun load(name: String) = assets.open("$theme/$light/$name.png").use { BitmapFactory.decodeStream(it) }!!
        Sprites(load("room"), load("wall"), load("desk"), load("deck"), look.sheet(assets, theme, light, catFrames))
    }

    private inline fun Canvas.at(x: Int, y: Int, block: (Canvas) -> Unit) {
        save()
        translate(x.toFloat(), y.toFloat())
        block(this)
        restore()
    }

    private fun frames(name: String) = spec.getJSONArray(name).let { a -> Array(a.length()) { a.getJSONArray(it).ints() } }
    private fun JSONArray.ints() = IntArray(length()) { getInt(it) }
    private fun JSONObject.point() = getInt("x") to getInt("y")

    companion object {
        /** Periodo de la rejilla de la pared y el suelo. */
        const val TILE = 8

        /** Los objetos que se pueden tocar, en píxeles de escena sobre la pantalla. */
        fun objects(assets: AssetManager, theme: String, layout: Layout): Map<String, Rect> {
            val o = JSONObject(assets.open("$theme/scene.json").use { it.readBytes().decodeToString() }).getJSONObject("objects")
            return o.keys().asSequence().associateWith { id ->
                val r = o.getJSONObject(id)
                val x = layout.x + r.getInt("x")
                val y = layout.y + r.getInt("y") + if (r.getBoolean("wall")) layout.wallShift else 0
                Rect(x, y, x + r.getInt("w"), y + r.getInt("h"))
            }
        }
    }
}
