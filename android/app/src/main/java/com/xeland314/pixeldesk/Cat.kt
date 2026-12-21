package com.xeland314.pixeldesk

import kotlin.random.Random

/**
 * Qué hace el gato. Reproduce las rutinas grabadas de cat.js (ver
 * tools/export): sentado, siesta y panza arriba. De noche duerme.
 *
 * Solo avanza mientras el fondo se ve, así que las esperas son más cortas que
 * en el escritorio y [resume] decide en qué anda al volver a mirarlo.
 */
class Cat(private val anim: Map<String, IntArray>, private val random: Random = Random.Default) {
    private enum class Mode { SIT, NAP_IN, SLEEP, NAP_OUT, BELLY_IN, BELLY, BELLY_OUT }

    private var mode = Mode.SIT
    private var k = 0                  // pasos dentro del modo
    private var until = 0L             // ms en que acaba SIT o SLEEP
    private var bellyLoops = 0
    private var blinkAt = 0L
    private var peekAt = 0L
    private var peek = -1              // paso de la ojeada nocturna, o -1

    /** Cuadro actual (índice en el atlas). */
    var frame = anim.getValue("sit")[0]
        private set

    /** Paso del ciclo de las «Z» (0..23), o -1 si no duerme. */
    var z = -1
        private set

    /** Al volver a verse tras [hiddenMs]: de noche ya está dormido; de día, a veces. */
    fun resume(now: Long, night: Boolean, hiddenMs: Long) {
        if (hiddenMs < 30_000) return
        if (night || random.nextFloat() < 0.3f) {
            enter(Mode.SLEEP, now)
            until = now + random.nextLong(30_000, NAP_MS)
        } else {
            enter(Mode.SIT, now)
        }
    }

    /** Avanza un paso (8 por segundo). Con [music], sentado, cabecea al compás. */
    fun tick(now: Long, night: Boolean, music: Boolean = false) {
        when (mode) {
            Mode.SIT -> if (now >= until) {
                enter(if (night || random.nextFloat() < 0.45f) Mode.NAP_IN else Mode.BELLY_IN, now)
            }
            Mode.SLEEP -> if (now >= until && !night) enter(Mode.NAP_OUT, now)
            Mode.NAP_IN -> if (k >= len("napIn")) enter(Mode.SLEEP, now)
            Mode.NAP_OUT -> if (k >= len("napOut")) enter(Mode.SIT, now)
            Mode.BELLY_IN -> if (k >= len("bellyIn")) enter(Mode.BELLY, now)
            Mode.BELLY -> if (k >= len("bellyLoop") * bellyLoops) enter(Mode.BELLY_OUT, now)
            Mode.BELLY_OUT -> if (k >= len("bellyOut")) enter(Mode.SIT, now)
        }
        z = -1
        frame = when (mode) {
            Mode.SIT -> {
                val blink = now >= blinkAt
                if (blink) blinkAt = now + random.nextLong(3_000, 7_000)
                at(if (blink) "blink" else if (music) "nod" else "sit")
            }
            Mode.SLEEP -> sleeping(now, night)
            Mode.NAP_IN -> at("napIn")
            Mode.NAP_OUT -> at("napOut")
            Mode.BELLY_IN -> at("bellyIn")
            Mode.BELLY -> at("bellyLoop")
            Mode.BELLY_OUT -> at("bellyOut")
        }
        k++
    }

    /** Dormido; de noche, de tanto en tanto, alza una oreja y abre un ojo. */
    private fun sleeping(now: Long, night: Boolean): Int {
        if (night && peek < 0 && now >= peekAt) peek = 0
        if (peek >= 0) {
            val f = anim.getValue("peek")[peek]
            if (peek !in 8..23) z = k % 24       // con el ojo abierto no ronca
            if (++peek >= len("peek")) {
                peek = -1
                peekAt = now + random.nextLong(40_000, 120_000)
            }
            return f
        }
        z = k % 24
        return at("sleep")
    }

    private fun enter(next: Mode, now: Long) {
        mode = next
        k = 0
        peek = -1
        when (next) {
            Mode.SIT -> {
                until = now + random.nextLong(20_000, 60_000)
                blinkAt = now + random.nextLong(3_000, 7_000)
            }
            Mode.SLEEP -> {
                until = now + NAP_MS
                peekAt = now + random.nextLong(10_000, 60_000)
            }
            Mode.BELLY -> bellyLoops = random.nextInt(4, 8)
            else -> Unit
        }
    }

    private fun len(name: String) = anim.getValue(name).size
    private fun at(name: String) = anim.getValue(name).let { it[k % it.size] }

    companion object {
        private const val NAP_MS = 8 * 60_000L

        /** Horario de dormir del gato. */
        fun isNight(hour: Int) = hour >= 22 || hour < 7
    }
}
