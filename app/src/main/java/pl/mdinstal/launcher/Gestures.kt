package pl.mdinstal.launcher

/** Gesty na pulpicie, które można przypisać w ustawieniach. */
enum class Gesture(val key: String, val title: String, val default: String) {
    UP("up", "Przesunięcie w górę", GestureAction.DRAWER),
    DOWN("down", "Przesunięcie w dół", GestureAction.NOTIFICATIONS),
    DOUBLE("double", "Podwójne dotknięcie", GestureAction.NONE),
}

/** Akcja zapisana jako tekst: jedna ze stałych albo „app:klucz” lub „entity:id”. */
object GestureAction {
    const val NONE = "none"
    const val DRAWER = "drawer"
    const val SEARCH = "search"
    const val NOTIFICATIONS = "notifications"
    const val MUSIC = "music"
    const val APP = "app:"
    const val ENTITY = "entity:"
    val FIXED = listOf(
        NONE to "Nic", DRAWER to "Lista aplikacji", SEARCH to "Wyszukiwarka", NOTIFICATIONS to "Powiadomienia",
        MUSIC to "Music Assistant",
    )

    fun entity(action: String): String? = if (action.startsWith(ENTITY)) action.removePrefix(ENTITY) else null

    fun title(app: App, action: String): String = when {
        action.startsWith(APP) -> app.apps[action.removePrefix(APP)]?.label ?: "Aplikacja niedostępna"
        else -> entity(action) ?: FIXED.firstOrNull { it.first == action }?.second ?: "Nic"
    }
}
