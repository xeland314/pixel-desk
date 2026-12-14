package com.xeland314.pixeldesk

import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.abs

/** Un hueco del inicio: en el dock, que es común, o en la cuadrícula de un cuarto. */
data class Spot(val dock: Boolean, val x: Int, val y: Int, val room: Int = 0)

/** Lo que cabe en un hueco. Las apps son su clave (ver [App.key]). */
sealed interface Item
data class One(val key: String) : Item
data class Folder(val name: String, val keys: List<String>) : Item
/** Un widget de otra app; su hueco es el de arriba a la izquierda. */
data class Widget(val id: Int, val w: Int, val h: Int, val pixel: Boolean = false) : Item

/** Qué hay en cada hueco del inicio. */
class Slots(val cols: Int, val rows: Int) {
    private val map = LinkedHashMap<Spot, Item>()
    val items: Map<Spot, Item> get() = map

    /** Cuántos cuartos se ven: los ocupados y uno vacío al final. */
    val rooms get() = ((map.keys.maxOfOrNull { it.room } ?: 0) + 2).coerceAtMost(ROOMS)

    operator fun get(s: Spot) = map[s]

    /** El hueco de lo que ocupa [s], que en un widget puede ser otro. */
    fun owner(s: Spot): Spot? = if (s in map) s else map.keys.firstOrNull { s in area(it, map.getValue(it)) }

    private fun area(s: Spot, w: Int, h: Int) = (0 until h).flatMap { j -> (0 until w).map { i -> s.copy(x = s.x + i, y = s.y + j) } }
    private fun area(s: Spot, item: Item) = if (item is Widget) area(s, item.w, item.h) else listOf(s)

    /**
     * Suelta [item] en [to]. Viene de [from], o del cajón de apps si es null;
     * con [inside], de dentro de la carpeta que hay en [from].
     *
     * Sobre algo ocupado, con [merge] se juntan en una carpeta; si no, lo que
     * había va al hueco que queda libre o al primero que haya. Los widgets no se
     * apartan: ni los iconos ni otros widgets caben encima. Devuelve false, sin
     * tocar nada, si no hay sitio.
     */
    fun drop(item: Item, to: Spot, from: Spot? = null, inside: Boolean = false, merge: Boolean = false): Boolean {
        if (to == from) return true
        val target = area(to, item)
        if (!target.all { it in this } || (item is Widget && to.dock)) return false
        val before = LinkedHashMap(map)
        if (from != null) if (inside && item is One) take(from, item.key) else map.remove(from)
        val others = target.mapNotNull(::owner).distinct()
        val other = others.singleOrNull()?.let(map::get)
        if (merge && item is One && other != null && other !is Widget) {
            map[to] = join(other, item.key)
            return true
        }
        val moved = others.map { map.remove(it)!! }
        map[to] = item
        var refuge = if (inside || item is Widget) null else from
        for (m in moved) {
            val free = refuge ?: firstFree(to.room)
            if (m is Widget || free == null) {
                map.clear()
                map.putAll(before)
                return false
            }
            map[free] = m
            refuge = null
        }
        return true
    }

    private fun join(a: Item, key: String): Item = when (a) {
        is One -> if (a.key == key) a else Folder("", listOf(a.key, key))
        is Folder -> if (key in a.keys) a else a.copy(keys = a.keys + key)
        is Widget -> a
    }

    /** Cambia el sitio y el tamaño del widget de [from], si lo demás le deja. */
    fun resize(from: Spot, to: Spot, w: Int, h: Int): Boolean {
        val old = map[from] as? Widget ?: return false
        if (w < 1 || h < 1 || !area(to, w, h).all { it in this && owner(it).let { o -> o == null || o == from } }) return false
        map.remove(from)
        map[to] = old.copy(w = w, h = h)
        return true
    }

    fun pixelate(s: Spot, on: Boolean) {
        val w = map[s] as? Widget ?: return
        map[s] = w.copy(pixel = on)
    }

    /** Sitio libre de [w]×[h]: el más cercano a [near] en su cuarto o, si no, en los siguientes. */
    fun findFree(w: Int, h: Int, near: Spot): Spot? {
        val taken = taken()
        for (i in 0 until ROOMS) {
            val room = (near.room + i) % ROOMS
            val free = (0..rows - h).flatMap { y -> (0..cols - w).map { x -> Spot(false, x, y, room) } }
                .filter { s -> area(s, w, h).none(taken::contains) }
            free.minByOrNull { abs(it.x - near.x) + abs(it.y - near.y) }?.let { return it }
        }
        return null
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

    /** Quita las apps y los widgets que ya no están. */
    fun retain(widget: (Int) -> Boolean = { true }, app: (String) -> Boolean) {
        for ((s, item) in map.toList()) when (item) {
            is One -> if (!app(item.key)) map.remove(s)
            is Folder -> if (!item.keys.all(app)) put(s, item.copy(keys = item.keys.filter(app)))
            is Widget -> if (!widget(item.id)) map.remove(s)
        }
    }

    private fun put(s: Spot, f: Folder) {
        when (f.keys.size) {
            0 -> map.remove(s)
            1 -> map[s] = One(f.keys[0])
            else -> map[s] = f
        }
    }

    private fun taken() = map.flatMapTo(HashSet()) { (s, item) -> area(s, item) }

    /** Primer hueco libre de la cuadrícula, de abajo arriba, empezando por [room]. */
    private fun firstFree(room: Int): Spot? {
        val taken = taken()
        for (i in 0 until ROOMS) for (y in rows - 1 downTo 0) for (x in 0 until cols) {
            Spot(false, x, y, (room + i) % ROOMS).let { if (it !in taken) return it }
        }
        return null
    }

    operator fun contains(s: Spot) = s.x in 0 until cols && (if (s.dock) s.y == 0 && s.room == 0 else s.y in 0 until rows && s.room in 0 until ROOMS)

    /**
     * Una línea por hueco, «sitio x y qué»: el sitio es «d» en el dock y «h» en la
     * cuadrícula, con el número de cuarto si no es el primero; qué, la clave de una
     * app, «*nombre clave clave…» de una carpeta o «#id ancho alto pixelado».
     */
    fun save() = map.entries.joinToString("\n") { (s, item) ->
        val what = when (item) {
            is One -> item.key
            is Folder -> "*${URLEncoder.encode(item.name, "UTF-8")} ${item.keys.joinToString(" ")}"
            is Widget -> "#${item.id} ${item.w} ${item.h} ${item.pixel}"
        }
        "${if (s.dock) "d" else if (s.room == 0) "h" else "h${s.room}"} ${s.x} ${s.y} $what"
    }

    companion object {
        /** Máximo de cuartos. */
        const val ROOMS = 5

        /** Lee lo guardado; lo que no quepa en esta pantalla se recoloca. */
        fun load(text: String, cols: Int, rows: Int): Slots {
            val slots = Slots(cols, rows)
            val homeless = mutableListOf<Pair<Spot, Item>>()
            for (line in text.lines()) {
                val p = line.split(" ")
                if (p.size < 4) continue
                val room = if (p[0].length > 1) p[0].drop(1).toIntOrNull() ?: continue else 0
                val s = Spot(p[0] == "d", p[1].toIntOrNull() ?: continue, p[2].toIntOrNull() ?: continue, room)
                val item = when (p[3][0]) {
                    '*' -> Folder(URLDecoder.decode(p[3].drop(1), "UTF-8"), p.drop(4))
                    '#' -> widget(p.drop(3)) ?: continue
                    else -> One(p[3])
                }
                if (slots.area(s, item).all { it in slots && slots.owner(it) == null }) slots.map[s] = item else homeless += s to item
            }
            // Primero los widgets, que son los más difíciles de encajar.
            for ((s, item) in homeless.sortedBy { it.second !is Widget }) {
                if (item is Widget) {
                    val w = item.copy(w = item.w.coerceIn(1, cols), h = item.h.coerceIn(1, rows))
                    slots.findFree(w.w, w.h, s)?.let { slots.map[it] = w }
                } else {
                    slots.firstFree(s.room.coerceIn(0, ROOMS - 1))?.let { slots.map[it] = item }
                }
            }
            return slots
        }

        private fun widget(p: List<String>): Widget? {
            if (p.size < 4) return null
            return Widget(p[0].drop(1).toIntOrNull() ?: return null, p[1].toIntOrNull() ?: return null, p[2].toIntOrNull() ?: return null, p[3] == "true")
        }
    }
}
