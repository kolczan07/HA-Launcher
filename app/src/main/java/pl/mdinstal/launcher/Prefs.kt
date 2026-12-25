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
