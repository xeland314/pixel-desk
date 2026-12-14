package com.xeland314.pixeldesk

/** Un hueco del inicio: en el dock o en la cuadrícula. */
data class Spot(val dock: Boolean, val x: Int, val y: Int)

/** Qué app hay en cada hueco. Las apps son su clave (ver [App.key]). */
class Slots(val cols: Int, val rows: Int) {
    private val map = LinkedHashMap<Spot, String>()
    val items: Map<Spot, String> get() = map

    operator fun get(s: Spot) = map[s]

    /**
     * Pone [key] en [to]. Si estaba ocupado, la otra app va al hueco [from] de
     * donde viene esta o, si viene del cajón, al primero libre. Devuelve false,
     * sin tocar nada, si no hay sitio.
     */
    fun put(key: String, to: Spot, from: Spot? = null): Boolean {
        if (to !in this) return false
        if (to == from) return true
        val other = map[to]
        val refuge = if (other == null) null else from ?: firstFree() ?: return false
        if (from != null) map.remove(from)
        map[to] = key
        if (refuge != null && other != null) map[refuge] = other
        return true
    }

    fun remove(s: Spot) { map.remove(s) }

    fun retain(keep: (String) -> Boolean) { map.values.retainAll { keep(it) } }

    /** Primer hueco libre de la cuadrícula, de abajo arriba. */
    fun firstFree(): Spot? {
        for (y in rows - 1 downTo 0) for (x in 0 until cols) Spot(false, x, y).let { if (it !in map) return it }
        return null
    }

    operator fun contains(s: Spot) = s.x in 0 until cols && (if (s.dock) s.y == 0 else s.y in 0 until rows)

    /** Una línea por app: «d|h x y clave». */
    fun save() = map.entries.joinToString("\n") { (s, key) -> "${if (s.dock) "d" else "h"} ${s.x} ${s.y} $key" }

    companion object {
        /** Lee lo guardado; lo que no quepa en esta pantalla se recoloca. */
        fun load(text: String, cols: Int, rows: Int): Slots {
            val slots = Slots(cols, rows)
            val homeless = mutableListOf<String>()
            for (line in text.lines()) {
                val p = line.split(" ", limit = 4)
                if (p.size < 4) continue
                val s = Spot(p[0] == "d", p[1].toIntOrNull() ?: continue, p[2].toIntOrNull() ?: continue)
                if (s in slots && slots[s] == null) slots.map[s] = p[3] else homeless += p[3]
            }
            for (key in homeless) slots.map[slots.firstFree() ?: break] = key
            return slots
        }
    }
}
