package com.xeland314.pixeldesk

import kotlin.math.max
import kotlin.math.min

/**
 * Encaje de la escena en la pantalla: un píxel de escena son [scale] píxeles
 * reales (siempre entero) y el lienzo mide [w]×[h] píxeles de escena.
 */
data class Layout(val scale: Int, val w: Int, val h: Int) {
    /**
     * Centro del tablero de la mesa. Alto a propósito: los launchers apilan los
     * iconos desde abajo, y así caen sobre el suelo y no sobre el gato.
     */
    val x get() = w / 2
    val y get() = h - 156 + max(0, 400 - h) / 3     // en pantallas cortas, algo más abajo

    /** La ventana y la repisa bajan o suben con la altura sobrante. */
    val wallShift get() = (400 - h) / 2 + 8

    companion object {
        fun fit(width: Int, height: Int): Layout {
            val s = max(1, min(width / 176, height / 320))
            return Layout(s, (width + s - 1) / s, (height + s - 1) / s)
        }
    }
}
