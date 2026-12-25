package pl.mdinstal.launcher

import android.content.Context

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

    /** Ikony na pulpicie i w doku, w kolejności wyświetlania. */
    var home: List<String>
        get() = HomeLayout.parse(text("home"))
        set(value) = put("home", HomeLayout.join(value))

    var dock: List<String>
        get() = HomeLayout.parse(text("dock"))
        set(value) = put("dock", HomeLayout.join(value))

    /** false tylko przy pierwszym uruchomieniu: wtedy dok wypełniamy sami. */
    var dockReady: Boolean
        get() = store.getBoolean("dock_ready", false)
        set(value) = store.edit().putBoolean("dock_ready", value).apply()

    fun selection(group: Group): List<String> = HomeLayout.parse(text("selection_${group.key}"))

    fun setSelection(group: Group, ids: List<String>) =
        put("selection_${group.key}", HomeLayout.join(ids))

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
