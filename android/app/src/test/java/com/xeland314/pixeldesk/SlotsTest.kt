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

    /** Un hueco por cuarto, y todos ocupados. */
    private fun full() = Slots(1, 1).also { s -> for (r in 0 until Slots.ROOMS) s.drop(One("$r"), Spot(false, 0, 0, r)) }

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
        assertTrue(s.drop(c, at(0, 0)))           // este cuarto ya está lleno
        assertEquals(b, s[Spot(false, 0, 0, room = 1)])
    }

    @Test fun withEveryRoomFullNothingChanges() {
        val s = full()
        val before = s.items.toMap()
        assertFalse(s.drop(c, at(0, 0)))
        assertEquals(before, s.items)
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
        val s = full()
        s.remove(at(0, 0))
        s.drop(f, at(0, 0))
        s.drop(c, dock(0))
        assertFalse(s.drop(a, dock(0), at(0, 0), inside = true))
        assertEquals(f, s[at(0, 0)])
        assertEquals(c, s[dock(0)])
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
        assertEquals(emptyMap<Spot, Item>(), Slots.load("h x y a\nh 1\nhz 1 1 a\nh 1 1 #x 1 1 true\nh 1 1 #3 1", 4, 3).items)
    }

    // ── Widgets y cuartos ──
    @Test fun thereIsAlwaysAnEmptyRoomUpToTheLimit() {
        val s = Slots(4, 3)
        assertEquals(2, s.rooms)
        s.drop(a, Spot(false, 0, 0, 1))
        assertEquals(3, s.rooms)
        s.drop(b, Spot(false, 0, 0, Slots.ROOMS - 1))
        assertEquals(Slots.ROOMS, s.rooms)
    }

    @Test fun aWidgetPushesIconsAside() {
        val s = slots(4, 3, at(0, 0) to a, at(1, 1) to b, at(3, 0) to c)
        val w = Widget(7, 2, 2)
        assertTrue(s.drop(w, at(0, 0)))
        assertEquals(w, s[at(0, 0)])
        assertEquals(at(0, 0), s.owner(at(1, 1)))
        assertEquals(setOf(a, b, c, w), s.items.values.toSet())
        assertEquals(c, s[at(3, 0)])
    }

    @Test fun nothingGoesOverAWidget() {
        val w = Widget(7, 2, 2)
        val s = slots(4, 3, at(0, 0) to w, at(3, 0) to a, at(2, 1) to Widget(8, 2, 2))
        val before = s.items.toMap()
        assertFalse(s.drop(a, at(1, 1), at(3, 0)))
        assertFalse(s.drop(a, at(0, 0), at(3, 0), merge = true))
        assertFalse(s.drop(Widget(9, 1, 1), at(1, 0)))
        assertFalse(s.drop(w, at(1, 1), at(0, 0)))
        assertFalse(s.drop(w, at(3, 0), at(0, 0)))       // se sale
        assertFalse(s.drop(Widget(9, 1, 1), dock(0)))
        assertEquals(before, s.items)
    }

    @Test fun aWidgetCanOverlapItsOldPlace() {
        val w = Widget(7, 2, 2)
        val s = slots(4, 3, at(0, 0) to w)
        assertTrue(s.drop(w, at(1, 1), at(0, 0)))
        assertEquals(mapOf(at(1, 1) to w), s.items)
    }

    @Test fun resizingStopsAtOthersAndAtTheEdge() {
        val s = slots(4, 3, at(1, 0) to Widget(7, 2, 1, pixel = true), at(3, 0) to a)
        assertTrue(s.resize(at(1, 0), at(0, 0), 3, 2))
        assertFalse(s.resize(at(0, 0), at(0, 0), 4, 2))
        assertFalse(s.resize(at(0, 0), at(0, 0), 3, 4))
        assertFalse(s.resize(at(0, 0), at(0, 0), 0, 1))
        assertEquals(mapOf(at(0, 0) to Widget(7, 3, 2, pixel = true), at(3, 0) to a), s.items)
    }

    @Test fun findsTheClosestFreePlaceAndThenOtherRooms() {
        val s = slots(4, 3, at(0, 0) to Widget(7, 3, 3))
        assertEquals(at(3, 1), s.findFree(1, 1, at(0, 1)))
        assertEquals(Spot(false, 0, 1, 1), s.findFree(2, 2, at(0, 1)))
        assertEquals(null, s.findFree(5, 1, at(0, 0)))
    }

    @Test fun widgetsAndRoomsAreSaved() {
        val s = slots(4, 3, Spot(false, 1, 1, 2) to Widget(12, 2, 2, pixel = true), at(0, 0) to Widget(13, 4, 1), Spot(false, 0, 0, 1) to a)
        assertEquals(s.items, Slots.load(s.save(), 4, 3).items)
        val small = Slots.load(s.save(), 2, 2)
        assertEquals(setOf(Widget(12, 2, 2, pixel = true), Widget(13, 2, 1), a), small.items.values.toSet())
    }

    @Test fun removedWidgetsLeave() {
        val s = slots(4, 3, at(0, 0) to Widget(7, 2, 2), at(2, 0) to Widget(8, 1, 1))
        s.retain(widget = { it != 7 }) { true }
        assertEquals(mapOf(at(2, 0) to Widget(8, 1, 1)), s.items)
    }
}
