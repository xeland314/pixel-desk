package com.xeland314.pixeldesk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SlotsTest {
    private fun at(x: Int, y: Int) = Spot(false, x, y)
    private fun dock(x: Int) = Spot(true, x, 0)
    private val a = One("a")
    private val b = One("b")
    private val c = One("c")
    private fun slots(cols: Int, rows: Int, vararg items: Pair<Spot, Item>) = Slots(cols, rows).also { s -> for ((at, i) in items) s.drop(i, at) }

    @Test fun movingToAFreeSpotLeavesTheOldOneEmpty() {
        val s = slots(4, 3, at(0, 0) to a)
        assertTrue(s.drop(a, dock(1), at(0, 0)))
        assertEquals(mapOf(dock(1) to a), s.items)
    }

    @Test fun droppingBesideAnAppSwapsThem() {
        val s = slots(4, 3, at(0, 0) to a, at(1, 0) to b)
        s.drop(a, at(1, 0), at(0, 0))
        assertEquals(mapOf(at(0, 0) to b, at(1, 0) to a), s.items)
    }

    @Test fun fromTheDrawerTheOtherMovesToAFreeSpot() {
        val s = slots(2, 1, at(0, 0) to a)
        assertTrue(s.drop(b, at(0, 0)))
        assertEquals(mapOf(at(0, 0) to b, at(1, 0) to a), s.items)
        assertFalse(s.drop(c, at(0, 0)))          // ya no cabe
        assertEquals(mapOf(at(0, 0) to b, at(1, 0) to a), s.items)
    }

    @Test fun droppingInPlaceOrOutsideChangesNothing() {
        val s = slots(4, 3, at(0, 0) to a)
        assertTrue(s.drop(a, at(0, 0), at(0, 0), merge = true))
        assertFalse(s.drop(a, at(4, 0), at(0, 0)))
        assertEquals(mapOf(at(0, 0) to a), s.items)
    }

    @Test fun droppingOnTopMakesAFolder() {
        val s = slots(4, 3, at(0, 0) to a, at(1, 0) to b)
        s.drop(b, at(0, 0), at(1, 0), merge = true)
        s.drop(c, at(0, 0), merge = true)
        s.drop(c, at(0, 0), merge = true)          // repetida: no se duplica
        assertEquals(mapOf(at(0, 0) to Folder("", listOf("a", "b", "c"))), s.items)
    }

    @Test fun theSameAppTwiceDoesNotMakeAFolder() {
        val s = slots(4, 3, at(0, 0) to a)
        s.drop(a, at(0, 0), merge = true)
        assertEquals(mapOf(at(0, 0) to a), s.items)
    }

    @Test fun foldersSwapButDoNotNest() {
        val f = Folder("x", listOf("a", "b"))
        val g = Folder("y", listOf("c", "d"))
        val s = slots(4, 3, at(0, 0) to f, at(1, 0) to g)
        s.drop(f, at(1, 0), at(0, 0), merge = true)
        assertEquals(mapOf(at(0, 0) to g, at(1, 0) to f), s.items)
    }

    @Test fun takingOutTheSecondToLastAppUndoesTheFolder() {
        val s = slots(4, 3, at(0, 0) to Folder("x", listOf("a", "b")))
        s.drop(a, at(2, 0), at(0, 0), inside = true)
        assertEquals(mapOf(at(0, 0) to b, at(2, 0) to a), s.items)
    }

    @Test fun aFailedDropFromAFolderPutsTheAppBack() {
        val f = Folder("x", listOf("a", "b"))
        val s = slots(1, 1, at(0, 0) to f, dock(0) to c)
        assertFalse(s.drop(a, dock(0), at(0, 0), inside = true))
        assertEquals(mapOf(at(0, 0) to f, dock(0) to c), s.items)
    }

    @Test fun uninstalledAppsLeaveTheirFolder() {
        val s = slots(4, 3, at(0, 0) to Folder("x", listOf("a", "b", "c")), at(1, 0) to a, at(2, 0) to Folder("y", listOf("a", "b")))
        s.retain { it != "a" }
        assertEquals(mapOf(at(0, 0) to Folder("x", listOf("b", "c")), at(2, 0) to b), s.items)
    }

    @Test fun savesAndLoads() {
        val s = slots(4, 3, dock(0) to One("0/com.a/.Main"), at(3, 2) to Folder("Ocio y *más*", listOf("0/com.b/.X", "10/com.c/.Y")), at(0, 0) to Folder("", listOf("a", "b")))
        assertEquals(s.items, Slots.load(s.save(), 4, 3).items)
    }

    @Test fun aSmallerGridRelocatesWhatDoesNotFit() {
        val s = slots(6, 5, at(5, 4) to a, at(0, 0) to b, dock(5) to c)
        val small = Slots.load(s.save(), 4, 2)
        assertEquals(setOf(a, b, c), small.items.values.toSet())
        assertTrue(small.items.keys.all { it in small })
    }

    @Test fun ignoresGarbage() {
        assertEquals(emptyMap<Spot, Item>(), Slots.load("", 4, 3).items)
        assertEquals(emptyMap<Spot, Item>(), Slots.load("h x y a\nh 1", 4, 3).items)
    }
}
