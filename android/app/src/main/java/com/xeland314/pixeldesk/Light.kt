package com.xeland314.pixeldesk

import kotlin.math.roundToInt

/** Mezcla de dos luces horneadas: [from] opaca y [to] encima con opacidad [mix]/8. */
data class Light(val from: String, val to: String, val mix: Int) {
    companion object {
        // Las mismas horas clave que lighting.js en pixel-desk.
        private val KEYS = listOf(
            5.5f to "night", 6.5f to "dusk", 7.5f to "day",
            17.5f to "day", 18.5f to "dusk", 19.5f to "night",
        )

        /** Luz a una hora decimal; cambia por escalones de 1/8, no en continuo. */
        fun at(hour: Float): Light {
            val i = KEYS.indexOfFirst { hour <= it.first }
            if (i <= 0) return Light("night", "night", 0)
            val (h0, a) = KEYS[i - 1]
            val (h1, b) = KEYS[i]
            val mix = ((hour - h0) / (h1 - h0) * 8).roundToInt()
            return when {
                a == b || mix == 0 -> Light(a, a, 0)
                mix == 8 -> Light(b, b, 0)
                else -> Light(a, b, mix)
            }
        }
    }
}
