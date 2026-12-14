package com.xeland314.pixeldesk

import java.net.URLDecoder
import java.net.URLEncoder

/** Un hueco del inicio: en el dock o en la cuadrícula. */
data class Spot(val dock: Boolean, val x: Int, val y: Int)

/** Lo que cabe en un hueco. Las apps son su clave (ver [App.key]). */
sealed interface Item
data class One(val key: String) : Item
data class Folder(val name: String, val keys: List<String>) : Item

/** Qué hay en cada hueco del inicio. */
class Slots(val cols: Int, val rows: Int) {
    private val map = LinkedHashMap<Spot, Item>()
    val items: Map<Spot, Item> get() = map

    operator fun get(s: Spot) = map[s]

    /**
     * Suelta [item] en [to]. Viene de [from], o del cajón de apps si es null;
     * con [inside], de dentro de la carpeta que hay en [from].
     *
     * Sobre algo ocupado, con [merge] se juntan en una carpeta; si no, lo que
     * había va al hueco que queda libre o al primero que haya. Devuelve false,
     * sin tocar nada, si no hay sitio.
     */
    fun drop(item: Item, to: Spot, from: Spot? = null, inside: Boolean = false, merge: Boolean = false): Boolean {
        if (to !in this) return false
        if (to == from) return true
        val before = LinkedHashMap(map)
        if (from != null) if (inside && item is One) take(from, item.key) else map.remove(from)
        val other = map[to]
        if (other == null) {
            map[to] = item
        } else if (merge && item is One) {
            map[to] = join(other, item.key)
        } else {
            val refuge = (if (inside) null else from) ?: firstFree()
            if (refuge == null) {
                map.clear()
                map.putAll(before)
                return false
            }
            map[to] = item
            map[refuge] = other
        }
        return true
    }

    private fun join(a: Item, key: String): Item = when (a) {
        is One -> if (a.key == key) a else Folder("", listOf(a.key, key))
        is Folder -> if (key in a.keys) a else a.copy(keys = a.keys + key)
    }

    fun remove(s: Spot) { map.remove(s) }

    /** Saca [key] de la carpeta en [s]; si queda una sola app, deja de ser carpeta. */
    fun take(s: Spot, key: String) {
        val f = map[s] as? Folder ?: return
        put(s, f.copy(keys = f.keys - key))
    }

    fun rename(s: Spot, name: String) {
        val f = map[s] as? Folder ?: return
        map[s] = f.copy(name = name.trim())
    }

    fun retain(keep: (String) -> Boolean) {
        for ((s, item) in map.toList()) when (item) {
            is One -> if (!keep(item.key)) map.remove(s)
            is Folder -> if (!item.keys.all(keep)) put(s, item.copy(keys = item.keys.filter(keep)))
        }
    }

    private fun put(s: Spot, f: Folder) {
        when (f.keys.size) {
            0 -> map.remove(s)
            1 -> map[s] = One(f.keys[0])
            else -> map[s] = f
        }
    }

    /** Primer hueco libre de la cuadrícula, de abajo arriba. */
    private fun firstFree(): Spot? {
        for (y in rows - 1 downTo 0) for (x in 0 until cols) Spot(false, x, y).let { if (it !in map) return it }
        return null
    }

    operator fun contains(s: Spot) = s.x in 0 until cols && (if (s.dock) s.y == 0 else s.y in 0 until rows)

    /** Una línea por hueco: «d|h x y clave», o «d|h x y *nombre clave clave…» si es carpeta. */
    fun save() = map.entries.joinToString("\n") { (s, item) ->
        val what = when (item) {
            is One -> item.key
            is Folder -> "*${URLEncoder.encode(item.name, "UTF-8")} ${item.keys.joinToString(" ")}"
        }
        "${if (s.dock) "d" else "h"} ${s.x} ${s.y} $what"
    }

    companion object {
        /** Lee lo guardado; lo que no quepa en esta pantalla se recoloca. */
        fun load(text: String, cols: Int, rows: Int): Slots {
            val slots = Slots(cols, rows)
            val homeless = mutableListOf<Item>()
            for (line in text.lines()) {
                val p = line.split(" ")
                if (p.size < 4) continue
                val s = Spot(p[0] == "d", p[1].toIntOrNull() ?: continue, p[2].toIntOrNull() ?: continue)
                val item = if (p[3].startsWith("*")) Folder(URLDecoder.decode(p[3].drop(1), "UTF-8"), p.drop(4)) else One(p[3])
                if (s in slots && slots[s] == null) slots.map[s] = item else homeless += item
            }
            for (item in homeless) slots.map[slots.firstFree() ?: break] = item
            return slots
        }
    }
}
