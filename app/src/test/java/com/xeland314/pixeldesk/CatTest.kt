package com.xeland314.pixeldesk

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatTest {
    // Cada rutina con cuadros propios, para saber en cuál está.
    private val anim = listOf("sit", "blink", "nod", "napIn", "sleep", "napOut", "peek", "bellyIn", "bellyLoop", "bellyOut")
        .withIndex().associate { (i, n) -> n to IntArray(if (n == "peek" || n == "sleep") 32 else 16) { i * 100 + it } }
    private fun name(frame: Int) = anim.entries.first { frame in it.value }.key

    private fun run(cat: Cat, night: Boolean, from: Long, ms: Long) =
        (from until from + ms step 125).map { cat.tick(it, night); name(cat.frame) }

    @Test fun startsSitting() = assertEquals("sit", name(Cat(anim).frame))

    @Test fun dayGoesThroughEveryRoutine() {
        val seen = run(Cat(anim, Random(1)), false, 1_000_000, 3 * 3600_000).toSet()
        assertEquals(anim.keys - "peek" - "nod", seen)
    }

    @Test fun routinesFollowTheirOrder() {
        val order = run(Cat(anim, Random(2)), false, 1_000_000, 3 * 3600_000)
            .map { if (it == "blink") "sit" else it }.zipWithNext().filter { (a, b) -> a != b }.toSet()
        val allowed = setOf("sit" to "napIn", "napIn" to "sleep", "sleep" to "napOut", "napOut" to "sit",
            "sit" to "bellyIn", "bellyIn" to "bellyLoop", "bellyLoop" to "bellyOut", "bellyOut" to "sit")
        assertEquals(allowed, order)
    }

    @Test fun sleepsAllNightAndWakesInTheMorning() {
        val cat = Cat(anim, Random(3))
        cat.resume(0, true, Long.MAX_VALUE)
        assertEquals(setOf("sleep", "peek"), run(cat, true, 0, 3600_000).toSet())
        assertTrue("napOut" in run(cat, false, 3600_000, 60_000))
    }

    @Test fun nodsToTheMusicWhileSitting() {
        // Un azar siempre alto: al volver de día se queda sentado.
        val cat = Cat(anim, object : Random() { override fun nextBits(bitCount: Int) = (1L shl bitCount).toInt() - 1 })
        cat.resume(1_000, false, 60_000)
        val seen = (1_000L until 3_000L step 125).map { cat.tick(it, false, music = true); name(cat.frame) }.toSet()
        assertEquals(setOf("nod"), seen)
    }

    @Test fun shortAbsencesDoNotChangeTheRoutine() {
        val cat = Cat(anim, Random(4))
        run(cat, true, 1_000_000, 1_000)
        val before = cat.frame
        cat.resume(1_001_000, true, 5_000)
        assertEquals(before, cat.frame)
    }
}
