package pl.mdinstal.launcher

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

enum class Type { APP, TILE, WIDGET, FOLDER, CLOCK, ROOM, CHAT, MUSIC }

/**
 * Element pulpitu. [key]: aplikacja, encja, obszar HA, numer widżetu, pogoda zegara albo asystent czatu; [apps]: zawartość folderu.
 * [page] równe [Board.DOCK] oznacza dok.
 */
data class Item(
    val id: Int,
    val type: Type,
    val page: Int = 0,
    val x: Int = 0,
    val y: Int = 0,
    val w: Int = 1,
    val h: Int = 1,
    val key: String = "",
    val name: String = "",
    val apps: List<String> = emptyList(),
) {
    fun overlaps(page: Int, x: Int, y: Int, w: Int, h: Int): Boolean =
        this.page == page && this.x < x + w && x < this.x + this.w && this.y < y + h && y < this.y + this.h
}

/** Układ pulpitu i jego reguły; bez zależności od widoków Androida. */
class Board(items: List<Item> = emptyList(), main: Int = 0) {
    /** Strona, na którą wraca przycisk ekranu głównego; pozostałe mogą być po obu jej stronach. */
    var main: Int = main
        private set

    var items: List<Item> = items
        private set

    val pageCount: Int get() = maxOf(items.maxOfOrNull { it.page } ?: 0, main) + 1

    operator fun get(id: Int): Item? = items.firstOrNull { it.id == id }

    fun on(page: Int): List<Item> = items.filter { it.page == page }

    /** Kafelki oraz pogoda przy zegarze. */
    fun entityIds(): Set<String> =
        items.filter { it.type == Type.TILE || it.type == Type.CLOCK && '.' in it.key }.map { it.key }.toSet()

    fun copy() = Board(items, main)

    fun restore(other: Board) {
        items = other.items
        main = other.main
    }

    private fun nextId() = (items.maxOfOrNull { it.id } ?: 0) + 1

    private fun free(list: List<Item>, page: Int, x: Int, y: Int, w: Int, h: Int): Boolean =
        x >= 0 && y >= 0 && x + w <= cols(page) && y + h <= rows(page) && list.none { it.overlaps(page, x, y, w, h) }

    private fun nearest(list: List<Item>, item: Item): Pair<Int, Int>? =
        (0 until rows(item.page)).flatMap { row -> (0 until cols(item.page)).map { it to row } }
            .filter { free(list, item.page, it.first, it.second, item.w, item.h) }
            .minByOrNull { abs(it.first - item.x) + abs(it.second - item.y) }

    /** Pierwsze wolne miejsce od podanej strony, w razie potrzeby na nowej stronie. */
    fun add(item: Item, fromPage: Int = 0): Item? {
        val w = item.w.coerceIn(1, COLS)
        val h = item.h.coerceIn(1, ROWS)
        for (page in fromPage.coerceAtLeast(0) until MAX_PAGES) {
            for (y in 0 until ROWS) for (x in 0 until COLS) {
                if (free(items, page, x, y, w, h)) {
                    return item.copy(id = nextId(), page = page, x = x, y = y, w = w, h = h).also { items = items + it }
                }
            }
        }
        return null
    }

    /**
     * Upuszcza element na pole. Aplikacja na aplikacji tworzy folder, a pozostałe elementy
     * ustępują miejsca. false: nie ma miejsca i nic się nie zmieniło.
     */
    fun drop(moved: Item, page: Int, x: Int, y: Int): Boolean {
        if (page !in DOCK until MAX_PAGES) return false
        if (page == DOCK && moved.type in setOf(Type.WIDGET, Type.CLOCK)) return false
        val w = if (page == DOCK) 1 else moved.w
        val h = if (page == DOCK) 1 else moved.h
        val left = x.coerceIn(0, cols(page) - w)
        val top = y.coerceIn(0, rows(page) - h)
        val others = items.filter { it.id != moved.id }
        val under = others.filter { it.overlaps(page, left, top, w, h) }
        val target = under.singleOrNull()
        if (moved.type == Type.APP && target != null && target.type in setOf(Type.APP, Type.FOLDER)) {
            if (target.type == Type.APP && target.key == moved.key) return false
            val folder = if (target.type == Type.FOLDER) {
                target.copy(apps = (target.apps + moved.key).distinct())
            } else {
                target.copy(type = Type.FOLDER, key = "", name = "Folder", apps = listOf(target.key, moved.key))
            }
            items = others.map { if (it.id == target.id) folder else it }
            return true
        }
        val id = if (moved.id == 0) nextId() else moved.id
        var next = others - under.toSet() + moved.copy(id = id, page = page, x = left, y = top, w = w, h = h)
        for (item in under.sortedByDescending { it.w * it.h }) {
            val place = nearest(next, item) ?: return false
            next = next + item.copy(x = place.first, y = place.second)
        }
        items = next
        return true
    }

    fun resize(id: Int, x: Int, y: Int, w: Int, h: Int): Boolean {
        val item = this[id] ?: return false
        if (w < 1 || h < 1 || item.page == DOCK) return false
        if (!free(items.filter { it.id != id }, item.page, x, y, w, h)) return false
        replace(item.copy(x = x, y = y, w = w, h = h))
        return true
    }

    fun remove(id: Int) {
        items = items.filter { it.id != id }
    }

    fun setKey(id: Int, key: String) {
        this[id]?.let { replace(it.copy(key = key)) }
    }

    fun rename(id: Int, name: String) {
        this[id]?.let { replace(it.copy(name = name)) }
    }

    /** Wyjmuje aplikację z folderu; folder z jedną aplikacją zamienia się w zwykłą ikonę. */
    fun takeOut(folder: Int, key: String) {
        this[folder]?.let { setFolder(it, it.apps - key) }
    }

    private fun setFolder(item: Item, left: List<String>) = when (left.size) {
        0 -> remove(item.id)
        1 -> replace(item.copy(type = Type.APP, key = left.single(), name = "", apps = emptyList()))
        else -> replace(item.copy(apps = left))
    }

    fun removePackage(name: String, profile: Long) {
        fun gone(key: String) = key.substringBefore('/') == name && key.substringAfterLast('#') == "$profile"
        items = items.filterNot { it.type == Type.APP && gone(it.key) }
        items.filter { it.type == Type.FOLDER && it.apps.any(::gone) }
            .forEach { setFolder(it, it.apps.filterNot(::gone)) }
    }

    /** Usuwa puste strony poza główną. Zwraca nowy numer strony dla starego. */
    fun closeGaps(): (Int) -> Int {
        val used = (items.map { it.page }.filter { it >= 0 } + main).distinct().sorted()
        // Z usuniętej strony przechodzi się na sąsiednią
        val move = { old: Int -> if (old < 0) old else used.count { it < old }.coerceAtMost(used.size - 1) }
        items = items.map { it.copy(page = move(it.page)) }
        main = move(main)
        return move
    }

    /** Pusta strona przed wszystkimi. false: stron jest już najwięcej, ile można. */
    fun insertLeft(): Boolean {
        if (pageCount >= MAX_PAGES) return false
        items = items.map { if (it.page < 0) it else it.copy(page = it.page + 1) }
        main++
        return true
    }

    fun makeMain(page: Int) {
        main = page.coerceIn(0, MAX_PAGES - 1)
    }

    private fun replace(item: Item) {
        items = items.map { if (it.id == item.id) item else it }
    }

    fun serialize(): String = JSONArray().also { array ->
        items.forEach {
            array.put(
                JSONObject().put("id", it.id).put("type", it.type.name).put("page", it.page)
                    .put("x", it.x).put("y", it.y).put("w", it.w).put("h", it.h)
                    .put("key", it.key).put("name", it.name).put("apps", JSONArray(it.apps))
            )
        }
    }.toString()

    companion object {
        const val COLS = 4
        const val DOCK_COLS = 5
        const val ROWS = 6
        const val DOCK = -1
        const val MAX_PAGES = 9

        fun cols(page: Int) = if (page == DOCK) DOCK_COLS else COLS

        fun rows(page: Int) = if (page == DOCK) 1 else ROWS

        /** Uszkodzony zapis daje pusty pulpit zamiast awarii przy każdym starcie. */
        fun parse(text: String, main: Int = 0): Board = runCatching {
            val array = JSONArray(text)
            Board((0 until array.length()).map { index ->
                val json = array.getJSONObject(index)
                val apps = json.getJSONArray("apps")
                Item(
                    json.getInt("id"), Type.valueOf(json.getString("type")), json.getInt("page"),
                    json.getInt("x"), json.getInt("y"), json.getInt("w"), json.getInt("h"),
                    json.getString("key"), json.getString("name"),
                    (0 until apps.length()).map { apps.getString(it) },
                )
            }, main.coerceIn(0, MAX_PAGES - 1))
        }.getOrDefault(Board())
    }
}
