package com.xeland314.pixeldesk

import android.graphics.Canvas
import android.graphics.Paint

/** Lo que se dibuja píxel a píxel en la app: el reloj, el cielo y las «Z». */
class Pixels(private val color: Map<String, Int>) {
    private val paint = Paint()

    private fun Canvas.px(name: String, x: Int, y: Int, w: Int, h: Int) {
        paint.color = color.getValue(name)
        drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), paint)
    }

    private fun Canvas.text(s: String, x0: Int, y: Int, name: String, scale: Int = 1) {
        var x = x0
        for (ch in s) {
            Text35.GLYPHS[ch]?.forEachIndexed { i, bit -> if (bit == '1') px(name, x + i % 3 * scale, y + i / 3 * scale, scale, scale) }
            x += 4 * scale
        }
    }

    /** Pantalla del CRT, 30×20, con la esquina en el origen del lienzo. */
    fun crt(c: Canvas, hour: Int, minute: Int, cursor: Boolean) {
        c.px("screen", 0, 0, 30, 20)
        c.text("$", 2, 2, "ok")
        c.px("sage", 7, 3, 12, 1)
        c.px("sage", 7, 5, 7, 1)
        c.text(two(hour) + ":" + two(minute), 6, 9, "ok")
        if (cursor) c.text("_", 25, 13, "orange")
        c.px("screen2", 0, 16, 30, 1)
        c.text(">", 2, 16, "alt")
    }

    /** Ventana de la pared, 52×36: el cielo sigue la hora. */
    fun sky(c: Canvas, hour: Int) {
        val night = hour < 6 || hour >= 19
        val dusk = hour == 6 || hour == 18
        val sky = if (night) "night" else if (dusk) "rust" else "alt"
        c.px(sky, 0, 0, 52, 36)
        if (night) {
            for ((x, y) in STARS) c.px("cream", x, y, 1, 1)
            c.px("cream", 36, 12, 6, 6)
            c.px("night", 39, 11, 5, 5)
        } else {
            c.px(if (dusk) "orange" else "num", 36, 12, 7, 7)
        }
        val cloud = if (night) "gray" else "cream"
        c.px(cloud, 6, 15, 12, 3)
        c.px(cloud, 9, 13, 6, 2)
        c.px("str", 0, 30, 52, 6)
        c.px("str", 4, 28, 16, 2)
        c.px("str", 30, 27, 18, 3)
        c.px("panel2", 0, 0, 52, 7)
        c.px("bad", 2, 2, 3, 3)
        c.px("num", 7, 2, 3, 3)
        c.px("ok", 12, 2, 3, 3)
        c.px("line", 18, 2, 30, 3)
    }

    /** Una «Z» de 5×5 centrada en x, y. */
    fun z(c: Canvas, x: Int, y: Int) {
        c.px("cream", x - 2, y - 2, 5, 1)
        for (i in 1..3) c.px("cream", x + 2 - i, y - 2 + i, 1, 1)
        c.px("cream", x - 2, y + 2, 5, 1)
    }

    private fun two(n: Int) = if (n < 10) "0$n" else "$n"

    /** Hoja del calendario de pared, 66×36: fecha y, si lo hay, el próximo evento. */
    fun page(c: Canvas, p: Page) {
        c.px("cream", 0, 0, 66, 36)
        c.px("rust", 0, 0, 66, 8)
        c.text(p.month, 3, 2, "cream")
        c.text(p.weekday, 64 - p.weekday.length * 4, 2, "cream")
        val day = p.day.toString()
        val w = day.length * 12 - 3
        c.text(day, if (p.time.isEmpty()) (66 - w) / 2 else 3 + (21 - w) / 2, 15, "charcoal", 3)
        if (p.time.isEmpty()) return
        c.text(p.time, 29, 11, "rust")
        Text35.wrap(p.title, 9, 3).forEachIndexed { i, line -> c.text(line, 29, 17 + i * 6, "charcoal") }
    }

    /** Una nota musical de 5×6 con la esquina en x, y. */
    fun note(c: Canvas, n: Deck.Note, x: Int, y: Int) {
        NOTES[n.kind].forEachIndexed { row, bits ->
            bits.forEachIndexed { col, bit -> if (bit == '1') c.px(if (n.kind == 0) "rust" else "orange", x + col, y + row, 1, 1) }
        }
    }

    private companion object {
        val STARS = listOf(6 to 12, 15 to 20, 24 to 10, 44 to 24, 31 to 26, 10 to 28, 47 to 12)
        val NOTES = listOf(
            listOf("00110", "00101", "00100", "00100", "11100", "11100"),
            listOf("01111", "01111", "01001", "01001", "11011", "11011"),
        )
    }
}
