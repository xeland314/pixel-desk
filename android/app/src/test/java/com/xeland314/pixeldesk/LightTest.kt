package com.xeland314.pixeldesk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightTest {
    @Test fun plateaus() {
        assertEquals(Light("night", "night", 0), Light.at(0f))
        assertEquals(Light("night", "night", 0), Light.at(5.5f))
        assertEquals(Light("day", "day", 0), Light.at(12f))
        assertEquals(Light("dusk", "dusk", 0), Light.at(18.5f))
        assertEquals(Light("night", "night", 0), Light.at(23.9f))
    }

    @Test fun blendsInEighths() {
        assertEquals(Light("night", "dusk", 4), Light.at(6f))
        assertEquals(Light("day", "dusk", 4), Light.at(18f))
        assertEquals(Light("dusk", "night", 2), Light.at(18.75f))
    }

    @Test fun neverReturnsAFullMix() {
        for (m in 0 until 24 * 60) assertTrue(Light.at(m / 60f).mix in 0..7)
    }
}
