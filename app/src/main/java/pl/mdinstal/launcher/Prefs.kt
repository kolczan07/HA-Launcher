package pl.mdinstal.launcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Ustawienia zapisane tylko na tym telefonie. */
class Prefs(context: Context) {
    private val store = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    var haUrl: String
        get() = text("ha_url")
        set(value) = put("ha_url", normalizeUrl(value))

    var token: String
        get() = text("token")
        set(value) = put("token", value.filterNot { it.isWhitespace() })

    val configured: Boolean get() = haUrl.isNotEmpty() && token.isNotEmpty()

    /** Układ pulpitu zapisany przez [Board]. Pusty: pierwsze uruchomienie. */
    var board: String
        get() = text("board")
        set(value) = put("board", value)

    /** Numer strony głównej, patrz [Board.main]. */
    var mainPage: Int
        get() = store.getInt("main_page", 0)
        set(value) = store.edit().putInt("main_page", value).apply()

    /** Grupy na liście aplikacji: nazwa i klucze aplikacji. */
    var groups: Map<String, List<String>>
        get() {
            val json = runCatching { JSONObject(text("groups")) }.getOrNull() ?: return emptyMap()
            return json.keys().asSequence().toList().sorted().associateWith { name ->
                val keys = json.getJSONArray(name)
                (0 until keys.length()).map { keys.getString(it) }
            }
        }
        set(value) {
            val json = JSONObject()
            value.forEach { (name, keys) -> json.put(name, JSONArray(keys)) }
            put("groups", json.toString())
        }

    var theme: String
        get() = text("theme")
        set(value) = put("theme", value)

    var accent: String
        get() = text("accent")
        set(value) = put("accent", value)

    /** Styl telefonów Pixel; własny motyw, akcent i kształt ikon czekają nietknięte na powrót. */
    var pixel: Boolean
        get() = store.getBoolean("pixel", false)
        set(value) = store.edit().putBoolean("pixel", value).apply()

    /** W stylu Pixel: ikony aplikacji w barwach tapety. */
    var tonalIcons: Boolean
        get() = store.getBoolean("tonal_icons", true)
        set(value) = store.edit().putBoolean("tonal_icons", value).apply()

    /** Pakiet z paczką ikon; pusty: ikony systemowe. */
    var iconPack: String
        get() = text("icon_pack")
        set(value) = put("icon_pack", value)

    /** Klucze aplikacji niewidocznych w szufladzie i w wyszukiwarce. */
    var hidden: Set<String>
        get() = text("hidden").split('\n').filter { it.isNotEmpty() }.toSet()
        set(value) = put("hidden", value.joinToString("\n"))

    /** Głośnik wybrany na ekranie muzyki. */
    var musicPlayer: String
        get() = text("music_player")
        set(value) = put("music_player", value)

    /** Telefon ma być głośnikiem Music Assistant. */
    var phonePlayer: Boolean
        get() = store.getBoolean("phone_player", false)
        set(value) = store.edit().putBoolean("phone_player", value).apply()

    var phoneId: String
        get() = text("phone_id")
        set(value) = put("phone_id", value)

    /** Ostatni działający adres głośników Music Assistant. */
    var musicServer: String
        get() = text("music_server")
        set(value) = put("music_server", value)

    /** Własny ekran nad systemową blokadą, patrz [LockActivity]. */
    var ownLock: Boolean
        get() = store.getBoolean("own_lock", false)
        set(value) = store.edit().putBoolean("own_lock", value).apply()

    /** Encje pokazywane na blokadzie; null: jeszcze nie wybierano. */
    var lockEntities: List<String>?
        get() = if (store.contains("lock_entities")) text("lock_entities").split(' ').filter { it.isNotEmpty() } else null
        set(value) = put("lock_entities", value.orEmpty().joinToString(" "))

    /** Zapis klasy [Sky]. */
    var sky: String
        get() = text("sky")
        set(value) = put("sky", value)

    /** Kształt ikon, patrz [IconShape]. */
    var iconShape: String
        get() = text("icon_shape")
        set(value) = put("icon_shape", value)

    fun gesture(gesture: Gesture): String = text("gesture_${gesture.key}").ifEmpty { gesture.default }

    fun setGesture(gesture: Gesture, action: String) = put("gesture_${gesture.key}", action)

    /** Paski gestów z [NavigationService]. */
    var ownGestures: Boolean
        get() = store.getBoolean("own_gestures", false)
        set(value) = store.edit().putBoolean("own_gestures", value).apply()

    /** Wstecz z boków; do wyłączenia, gdy telefon robi to też sam. */
    var sideGestures: Boolean
        get() = store.getBoolean("side_gestures", true)
        set(value) = store.edit().putBoolean("side_gestures", value).apply()

    var hideButtons: Boolean
        get() = store.getBoolean("hide_buttons", false)
        set(value) = store.edit().putBoolean("hide_buttons", value).putBoolean("nav_touched", true).apply()

    /** false: ustawienia systemu nigdy nie zmienialiśmy, więc go nie ruszamy. */
    val navigationTouched: Boolean get() = store.getBoolean("nav_touched", false)

    var crashTimes: List<Long>
        get() = text("crash_times").split(',').mapNotNull { it.toLongOrNull() }
        // commit: proces zaraz się zakończy
        set(value) {
            store.edit().putString("crash_times", value.joinToString(",")).commit()
        }

    var lastCrash: String
        get() = text("last_crash")
        set(value) {
            store.edit().putString("last_crash", value).commit()
        }

    private fun text(key: String): String = store.getString(key, "") ?: ""

    private fun put(key: String, value: String) = store.edit().putString(key, value).apply()

    companion object {
        fun normalizeUrl(raw: String): String {
            val url = raw.trim().trimEnd('/')
            return when {
                url.isEmpty() -> ""
                url.startsWith("http://") || url.startsWith("https://") -> url
                else -> "http://$url"
            }
        }
    }
}
