package pl.mdinstal.launcher

import java.text.Normalizer
import java.util.Locale

/** Czysta logika układu ikon i wyszukiwania, bez zależności od Androida. */
object HomeLayout {
    const val DOCK_MAX = 5
    const val HOME_MAX = 20

    fun parse(text: String): List<String> = text.split('\n').filter { it.isNotEmpty() }.distinct()

    fun join(keys: List<String>): String = keys.joinToString("\n")

    /** null, gdy nie ma już miejsca. */
    fun add(keys: List<String>, key: String, max: Int): List<String>? = when {
        key in keys -> keys
        keys.size >= max -> null
        else -> keys + key
    }

    fun move(keys: List<String>, key: String, by: Int): List<String> {
        val from = keys.indexOf(key)
        val to = from + by
        if (from < 0 || to !in keys.indices) return keys
        return keys.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Bez wielkości liter i polskich znaków: „zolw” znajduje „Żółw”. */
    fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT).replace('ł', 'l'), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .trim()

    /** 0: nazwa zaczyna się od frazy, 1: któreś słowo, 2: gdziekolwiek, null: nie pasuje. */
    fun rank(label: String, query: String): Int? {
        val name = normalize(label)
        val wanted = normalize(query)
        return when {
            name.startsWith(wanted) -> 0
            name.split(' ', '-', '.').any { it.startsWith(wanted) } -> 1
            name.contains(wanted) -> 2
            else -> null
        }
    }
}
