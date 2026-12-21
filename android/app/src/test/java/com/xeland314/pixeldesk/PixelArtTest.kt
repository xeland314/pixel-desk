package com.xeland314.pixeldesk

import com.xeland314.pixeldesk.PixelArt.CELL
import com.xeland314.pixeldesk.PixelArt.GRID
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelArtTest {
    private val side = GRID * CELL
    private fun image(f: (Int, Int) -> Int) = IntArray(side * side) { f(it % side, it / side) }
    private fun opaque(rgb: Int) = rgb or (0xff shl 24)

    @Test fun emptyStaysEmpty() = assertTrue(PixelArt.pixelate(image { _, _ -> 0 }, false).all { it == 0 })

    @Test fun takesTheDominantColorNotTheAverage() {
        // 5 de cada 8 columnas rojas y el resto azules.
        val art = PixelArt.pixelate(image { x, _ -> opaque(if (x % CELL < 5) 0xff0000 else 0x0000ff) }, false)
        assertEquals(setOf(opaque(0xfc0404)), art.filter { it != 0 }.toSet())
    }

    @Test fun limitsThePalette() {
        val r = Random(1)
        val art = PixelArt.pixelate(image { _, _ -> opaque(r.nextInt(0x1000000)) }, false)
        assertTrue(art.filter { it != 0 }.toSet().size in 2..10)
    }

    @Test fun marginIsKeptForTheOutline() {
        val art = PixelArt.pixelate(image { _, _ -> opaque(0x336699) }, false)
        val edge = PixelArt.outline(art)
        assertEquals(0, art[GRID + 0])
        assertTrue(edge[GRID + 0])
        assertFalse(edge[0])                        // esquina: no toca de lado
        assertTrue(art.indices.none { art[it] != 0 && edge[it] })
    }

    @Test fun tilesLoseTheirCorners() {
        val art = PixelArt.pixelate(image { _, _ -> opaque(0x336699) }, true)
        assertEquals(0, art[GRID + 1])
        assertTrue(art[GRID + 12] != 0)
    }
}
