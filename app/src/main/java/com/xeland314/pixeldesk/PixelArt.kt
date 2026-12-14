package com.xeland314.pixeldesk

/**
 * Pasa un icono a pixel-art. Es el método de theme/icons.py en pixel-desk:
 * cada celda toma su color dominante (no el promedio, que enturbia los
 * bordes), es opaca si está cubierta al menos a la mitad, y la paleta del
 * icono se reduce por corte de mediana. El contorno va aparte, para poder
 * cambiarle el color al pulsar.
 */
object PixelArt {
    /** Celdas por lado, contando una de margen para el contorno. */
    const val GRID = 24
    /** Píxeles de muestra por lado de cada celda. */
    const val CELL = 8
    private const val COLORS = 10

    /**
     * [src] es ARGB de (GRID·CELL)² píxeles; devuelve GRID² colores, 0 = vacío.
     * Con [tile] se recortan las esquinas, para iconos que lo llenan todo.
     */
    fun pixelate(src: IntArray, tile: Boolean): IntArray {
        val out = IntArray(GRID * GRID)
        val count = HashMap<Int, Int>()
        for (gy in 1 until GRID - 1) for (gx in 1 until GRID - 1) {
            if (tile && corner(gx - 1, gy - 1)) continue
            count.clear()
            var alpha = 0
            for (y in gy * CELL until (gy + 1) * CELL) for (x in gx * CELL until (gx + 1) * CELL) {
                val p = src[y * GRID * CELL + x]
                val a = p ushr 24
                alpha += a
                if (a > 127) count.merge(p and 0xf8f8f8, 1, Int::plus)
            }
            if (alpha * 2 < CELL * CELL * 255) continue
            val top = count.maxByOrNull { it.value } ?: continue
            out[gy * GRID + gx] = OPAQUE or top.key or 0x040404
        }
        reduce(out)
        return out
    }

    /** Celdas vacías que tocan una llena: ahí va el contorno. */
    fun outline(art: IntArray) = BooleanArray(art.size) { i ->
        val x = i % GRID
        val y = i / GRID
        art[i] == 0 && ((x > 0 && art[i - 1] != 0) || (x < GRID - 1 && art[i + 1] != 0) ||
            (y > 0 && art[i - GRID] != 0) || (y < GRID - 1 && art[i + GRID] != 0))
    }

    private const val MINI = 6

    /** El icono reducido a 6×6, con el color dominante de cada trozo. */
    private fun mini(art: IntArray) = IntArray(MINI * MINI) { i ->
        val span = (GRID - 2).toFloat() / MINI
        val x0 = 1 + (i % MINI * span).toInt()
        val y0 = 1 + (i / MINI * span).toInt()
        val count = HashMap<Int, Int>()
        for (y in y0 until y0 + 4) for (x in x0 until x0 + 4) count.merge(art[y * GRID + x], 1, Int::plus)
        count.maxByOrNull { it.value }!!.key
    }

    /** Una carpeta: un cajón entreabierto por el que asoman sus tres primeros iconos. */
    fun drawer(arts: List<IntArray>, front: Int, handle: Int, inside: Int): IntArray {
        val out = IntArray(GRID * GRID)
        fun box(x: Int, y: Int, w: Int, h: Int, c: Int) {
            for (j in y until y + h) for (i in x until x + w) out[j * GRID + i] = c
        }
        box(2, 6, 20, 5, inside)
        arts.take(3).forEachIndexed { n, art ->
            mini(art).forEachIndexed { i, c -> if (c != 0) out[(3 + i / MINI) * GRID + 2 + n * (MINI + 1) + i % MINI] = c }
        }
        box(1, 10, 22, 12, front)
        box(1, 10, 22, 1, handle)
        box(8, 15, 8, 2, handle)
        return out
    }

    private fun corner(x: Int, y: Int): Boolean {
        val last = GRID - 3
        val dx = minOf(x, last - x)
        val dy = minOf(y, last - y)
        return dx + dy < 3 && !(dx == 1 && dy == 1)
    }

    /** Corte de mediana: deja como mucho [COLORS] colores. */
    private fun reduce(art: IntArray) {
        val cells = art.indices.filter { art[it] != 0 }
        if (cells.isEmpty()) return
        val boxes = mutableListOf(cells)
        while (boxes.size < COLORS) {
            // Se parte la caja con más rango de color, por su canal más ancho.
            val (box, shift, range) = boxes.map { b ->
                SHIFTS.map { s -> Triple(b, s, b.maxOf { art[it] shr s and 255 } - b.minOf { art[it] shr s and 255 }) }
                    .maxBy { it.third }
            }.maxBy { it.third }
            if (range < 24) break
            val sorted = box.sortedBy { art[it] shr shift and 255 }
            // El corte no separa celdas del mismo tono.
            val mid = art[sorted[sorted.size / 2]] shr shift and 255
            val low = art[sorted[0]] shr shift and 255
            val (a, b) = sorted.partition { (art[it] shr shift and 255).let { v -> if (mid == low) v <= mid else v < mid } }
            boxes -= box
            boxes += a
            boxes += b
        }
        for (box in boxes) {
            // El color más repetido de la caja: los planos conservan su tono.
            val c = box.groupingBy { art[it] }.eachCount().maxBy { it.value }.key
            for (i in box) art[i] = c
        }
    }

    private const val OPAQUE = 0xff shl 24
    private val SHIFTS = listOf(16, 8, 0)
}
