package com.xeland314.pixeldesk

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/**
 * El aspecto del gato: de serie (assets/cats.json) o hecho en el creador.
 * [colors] son cuerpo, rayas, pecho, orejas, ojos y nariz, y los extra; [dots],
 * los píxeles retocados: cuadro, x, y, e índice de color + 1 (0 borra). Hace las
 * mismas cuentas que cat.go y mini/look.c.
 */
class CatLook private constructor(val name: String, val colors: IntArray, private val dots: List<IntArray>, val json: String) {

    /** Pinta el atlas [px] de una luz; [day] es el de día, [roles] el de zonas y [frames] dónde está cada cuadro. */
    fun paint(px: IntArray, day: IntArray, roles: IntArray, width: Int, frames: Array<IntArray>) {
        val lit = LongArray(3)
        val ref = LongArray(3)
        for (i in px.indices) {
            val role = if (roles[i] ushr 24 == 0) 0 else roles[i] and 255
            if (role !in 1..ROLES || px[i] ushr 24 == 0) continue
            var out = OPAQUE
            for (k in 0..2) {
                val s = 8 * k
                val v = px[i] shr s and 255
                if (role == 1) {
                    lit[k] += v.toLong()
                    ref[k] += (day[i] shr s and 255).toLong()
                }
                out = out or (tint(v, colors[role - 1] shr s and 255, BASE[role - 1] shr s and 255) shl s)
            }
            px[i] = out
        }
        // Lo pintado a mano no tiene sombra propia: recibe la luz media.
        for ((n, x, y, v) in dots) {
            val f = frames.getOrNull(n) ?: continue
            if (x !in 0 until f[2] || y !in 0 until f[3] || v !in 0..colors.size) continue
            var out = 0
            if (v > 0) {
                out = OPAQUE
                for (k in 0..2) {
                    val c = (colors[v - 1] shr 8 * k and 255).toDouble()
                    val light = if (ref[k] > 0) c * lit[k] / ref[k] else c
                    out = out or ((light + 0.5).toInt().coerceAtMost(255) shl 8 * k)
                }
            }
            px[(f[1] + y) * width + f[0] + x] = out
        }
    }

    /** El atlas del gato con sus colores. */
    fun sheet(assets: AssetManager, theme: String, light: String, frames: Array<IntArray>): Bitmap {
        val atlas = load(assets, "$theme/$light/cat.png")
        val cat = atlas.pixels()
        val day = if (light == "day") cat.copyOf() else load(assets, "$theme/day/cat.png").pixels()
        paint(cat, day, load(assets, "cat-roles.png").pixels(), atlas.width, frames)
        return Bitmap.createBitmap(cat, atlas.width, atlas.height, Bitmap.Config.ARGB_8888)
    }

    companion object {
        private const val ROLES = 6
        private const val EXTRAS = 16
        private const val OPAQUE = 0xff shl 24
        private const val KEY = "cat"
        private const val WEB = "PixelDeskDesigns = ["
        const val MAX_FILE = 4 shl 20
        private val HEX = Regex("#[0-9a-fA-F]{6}")
        /** Los colores con que está horneado: los de Michi. */
        private val BASE = intArrayOf(0xf1a449, 0xc66624, 0xf9e6c6, 0xedc699, 0x483025, 0xc66624)

        private fun tint(v: Int, to: Int, from: Int) = (v * to.toDouble() / from + 0.5).toInt().coerceAtMost(255)

        /** Lee un gato suelto, el primero de una lista o el de una página .html del creador; null si no hay ninguno. */
        fun parse(text: String): CatLook? = try {
            val at = text.indexOf(WEB)
            val value = JSONTokener(if (at < 0) text else text.substring(at + WEB.length - 1)).nextValue()
            when (value) {
                is JSONArray -> value.optJSONObject(0)
                is JSONObject -> value
                else -> null
            }?.let { of(it) }
        } catch (_: JSONException) {
            null
        }

        private fun of(o: JSONObject): CatLook? {
            val palette = colors(o.optJSONArray("palette")) ?: return null
            val extra = if (o.isNull("extra")) emptyList() else colors(o.optJSONArray("extra")) ?: return null
            if (palette.size != ROLES || extra.size > EXTRAS) return null
            val all = (palette + extra).toIntArray()
            if (o.optInt("v") < 2) {                    // antes, el sexto color no era la nariz
                all[5] = all[1]
                o.put("v", 2)
                o.getJSONArray("palette").put(5, o.getJSONArray("palette").getString(1))
            }
            val dots = ArrayList<IntArray>()
            o.optJSONObject("ov")?.let { ov ->
                for (key in ov.keys()) {
                    val n = key.toIntOrNull() ?: continue
                    val list = ov.optJSONArray(key) ?: continue
                    for (i in 0 until list.length()) list.optJSONArray(i)?.let { p ->
                        dots += intArrayOf(n, p.optInt(0, -1), p.optInt(1, -1), p.optInt(2, -1))
                    }
                }
            }
            return CatLook(o.optString("name").take(40), all, dots, o.toString())
        }

        private fun colors(a: JSONArray?): List<Int>? {
            val list = List((a ?: return null).length()) { a.optString(it) }
            return if (list.all(HEX::matches)) list.map { it.substring(1).toInt(16) } else null
        }

        /** Cada gato en su primer cuadro [f], de día. Lee el atlas una sola vez. */
        fun faces(assets: AssetManager, theme: String, f: IntArray, looks: List<CatLook>): List<Bitmap> {
            val day = load(assets, "$theme/day/cat.png").pixels(f[0], f[1], f[2], f[3])
            val roles = load(assets, "cat-roles.png").pixels(f[0], f[1], f[2], f[3])
            val only = arrayOf(intArrayOf(0, 0, f[2], f[3]))
            return looks.map { look ->
                val px = day.copyOf()
                look.paint(px, day, roles, f[2], only)
                Bitmap.createBitmap(px, f[2], f[3], Bitmap.Config.ARGB_8888)
            }
        }

        private fun load(assets: AssetManager, name: String) = assets.open(name).use { BitmapFactory.decodeStream(it) }!!

        private fun Bitmap.pixels(x: Int = 0, y: Int = 0, w: Int = width, h: Int = height) =
            IntArray(w * h).also { getPixels(it, 0, w, x, y, w, h) }

        fun presets(assets: AssetManager): List<CatLook> {
            val all = JSONArray(assets.open("cats.json").use { it.readBytes().decodeToString() })
            return List(all.length()) { of(all.getJSONObject(it).put("v", 2))!! }
        }

        fun current(context: Context): CatLook =
            prefs(context).getString(KEY, null)?.let { parse(it) } ?: presets(context.assets).first()

        /** Lo guarda y cambia el gato que se está viendo de fondo. */
        fun choose(context: Context, look: CatLook) {
            prefs(context).edit().putString(KEY, look.json).apply()
            PixelDeskWallpaper.recat()
        }

        private fun prefs(context: Context) = context.getSharedPreferences("home", Context.MODE_PRIVATE)
    }
}
