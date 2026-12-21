package com.xeland314.pixeldesk

import kotlin.random.Random

/** El tocadiscos: baja el brazo, gira el disco y suelta notas mientras suena. */
class Deck(private val arm: IntArray, private val spin: IntArray, private val random: Random = Random.Default) {
    /** Una nota que sube: posición en la escena y dibujo (0 o 1). */
    data class Note(val x: Int, val y: Int, val kind: Int)
    private class Rising(val x: Int, val kind: Int) { var age = 0 }

    private var k = 0                    // 0 = brazo en reposo … arm.size = puesto
    private var angle = 0
    private var wait = 0
    private val rising = mutableListOf<Rising>()

    /** Cuadro actual (índice en el atlas). */
    var frame = arm[0]
        private set
    var notes: List<Note> = emptyList()
        private set

    /** Avanza un paso (8 por segundo). */
    fun tick(playing: Boolean) {
        if (!playing) {
            if (k > 0) k--
            angle = 0
        } else if (k < arm.size) k++
        else {
            angle = (angle + 1) % spin.size
            if (--wait <= 0 && rising.size < 3) {
                rising += Rising(LEFT + random.nextInt(14), random.nextInt(2))
                wait = random.nextInt(8, 17)
            }
        }
        frame = if (k == arm.size) spin[angle] else arm[k]
        rising.removeAll { ++it.age > 10 }
        // Parpadean al irse.
        notes = rising.filter { it.age < 7 || it.age % 2 == 0 }
            .map { Note(it.x + if (it.age % 4 < 2) 0 else 1, TOP - it.age * 2, it.kind) }
    }

    private companion object {
        const val LEFT = 40
        const val TOP = -26
    }
}
