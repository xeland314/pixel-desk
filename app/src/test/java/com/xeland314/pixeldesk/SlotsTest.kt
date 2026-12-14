package com.xeland314.pixeldesk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlotsTest {
    private fun at(x: Int, y: Int) = Spot(false, x, y)
    private fun dock(x: Int) = Spot(true, x, 0)

    @Test fun movingToAFreeSpotLeavesTheOldOneEmpty() {
        val s = Slots(4, 3)
        s.put("a", at(0, 0))
        assertTrue(s.put("a", dock(1), at(0, 0)))
        assertEquals(mapOf(dock(1) to "a"), s.items)
    }

    @Test fun droppingOnAnAppSwapsThem() {
        val s = Slots(4, 3)
        s.put("a", at(0, 0)); s.put("b", at(1, 0))
        s.put("a", at(1, 0), at(0, 0))
        assertEquals(mapOf(at(0, 0) to "b", at(1, 0) to "a"), s.items)
    }

    @Test fun fromTheDrawerTheOtherMovesToAFreeSpot() {
        val s = Slots(2, 1)
        s.put("a", at(0, 0))
        assertTrue(s.put("b", at(0, 0)))
        assertEquals(mapOf(at(0, 0) to "b", at(1, 0) to "a"), s.items)
        assertFalse(s.put("c", at(0, 0)))          // ya no cabe
        assertEquals("b", s[at(0, 0)])
        assertEquals(2, s.items.size)
    }

    @Test fun droppingInPlaceOrOutsideChangesNothing() {
        val s = Slots(4, 3)
        s.put("a", at(0, 0))
        assertTrue(s.put("a", at(0, 0), at(0, 0)))
        assertFalse(s.put("a", at(4, 0), at(0, 0)))
        assertEquals(mapOf(at(0, 0) to "a"), s.items)
    }

    @Test fun savesAndLoads() {
        val s = Slots(4, 3)
        s.put("0/com.a/.Main", dock(0)); s.put("10/com.b/.X", at(3, 2))
        assertEquals(s.items, Slots.load(s.save(), 4, 3).items)
    }

    @Test fun aSmallerGridRelocatesWhatDoesNotFit() {
        val s = Slots(6, 5)
        s.put("a", at(5, 4)); s.put("b", at(0, 0)); s.put("c", dock(5))
        val small = Slots.load(s.save(), 4, 2)
        assertEquals(setOf("a", "b", "c"), small.items.values.toSet())
        assertTrue(small.items.keys.all { it in small })
    }

    @Test fun ignoresGarbage() {
        assertEquals(emptyMap<Spot, String>(), Slots.load("", 4, 3).items)
        assertEquals(emptyMap<Spot, String>(), Slots.load("h x y a\nh 1", 4, 3).items)
        assertNull(Slots(1, 1).also { it.put("a", at(0, 0)) }.firstFree())
    }
}
