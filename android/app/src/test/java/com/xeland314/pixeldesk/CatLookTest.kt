package com.xeland314.pixeldesk

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatLookTest {
    private val json = """{"v":2,"name":"Azul","palette":["#4060ff","#ffffff","#f9e6c6","#edc699","#483025","#ff80a0"],"extra":["#00ff00"],"ov":{"0":[[0,0,7],[1,0,0],[9,9,1]],"7":[[0,0,1]]}}"""
    private val old = json.replace("\"v\":2,", "")

    @Test fun readsCreatorFiles() {
        for (text in listOf(json, "[$json]", "<script>window.PixelDeskDesigns = [$json,$old];\n</script><p>[")) {
            assertEquals("Azul", CatLook.parse(text)!!.name)
            assertEquals(0xff80a0, CatLook.parse(text)!!.colors[5])
        }
    }

    @Test fun oldCatsHaveStripedNose() {
        val look = CatLook.parse(old)!!
        assertEquals(0xffffff, look.colors[5])
        assertEquals(0xffffff, CatLook.parse(look.json)!!.colors[5])      // y se guarda ya convertido
    }

    @Test fun rejectsOtherFiles() {
        for (text in listOf("", "{}", "[]", "hola", """{"palette":["#fff"]}""", json.replace("#ffffff", "red"), json.replace("\"extra\":[\"#00ff00\"]", "\"extra\":3"))) {
            assertNull(text, CatLook.parse(text))
        }
    }

    @Test fun paintsZonesAndDots() {
        val body = 0xfff1a449.toInt()
        val half = 0xff795225.toInt()
        val day = intArrayOf(body, body, body, 0)
        val px = intArrayOf(body, body, half, 0)
        val roles = intArrayOf(-0xfefeff, -0xfefeff, -0xfefeff, 0)          // gris 1: cuerpo
        CatLook.parse(json)!!.paint(px, day, roles, 4, arrayOf(intArrayOf(0, 0, 4, 1, 0, 0)))
        assertEquals(0, px[1])                                              // borrado
        assertEquals(0xff203081.toInt(), px[2])                             // cuerpo en sombra
        assertEquals(0, px[3])
        assertArrayEquals(intArrayOf(0xff, 0, 213, 0), intArrayOf(px[0] ushr 24, px[0] shr 16 and 255, px[0] shr 8 and 255, px[0] and 255))
    }
}
