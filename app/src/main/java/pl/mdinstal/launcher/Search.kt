package pl.mdinstal.launcher

import java.text.Normalizer
import java.util.Locale

/** Porównywanie nazw w wyszukiwarce. */
object Search {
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
