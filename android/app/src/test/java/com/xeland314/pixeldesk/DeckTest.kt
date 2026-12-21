package com.xeland314.pixeldesk

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckTest {
    private val deck = Deck(intArrayOf(0, 1, 2), IntArray(16) { 10 + it }, Random(1))
    private fun run(n: Int, playing: Boolean) = List(n) { deck.tick(playing); deck.frame }

    @Test fun armComesDownSpinsAndGoesBack() {
        assertEquals(listOf(0, 0), run(2, false))
        assertEquals(listOf(1, 2, 10, 11, 12), run(5, true))
        assertEquals(listOf(2, 1, 0, 0), run(4, false))
    }

    @Test fun notesRiseOnlyWhilePlaying() {
        run(40, true)
        assertTrue(List(40) { deck.tick(true); deck.notes.size }.any { it > 0 })
        run(12, false)
        assertEquals(emptyList<Deck.Note>(), deck.notes)
    }
}
