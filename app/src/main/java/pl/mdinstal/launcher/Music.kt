package pl.mdinstal.launcher

import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime

/** Utwór, album, wykonawca, playlista albo stacja z Music Assistant. */
class Media(val type: String, val uri: String, val name: String, val detail: String, val image: String?)

/** Music Assistant przez integrację w Home Assistant. Działa na wątku głównym. */
class Music(private val ha: HaClient, private val entities: Entities, private val prefs: Prefs) {
    /** [items] zaczyna się od bieżącej pozycji. */
    class Queue(val items: List<Media>, val total: Int)

    private var ids: List<String> = emptyList()
    private var entry = ""

    /** Encja, pod którą Home Assistant widzi ten telefon. */
    private var phoneId = ""

    /** Ten telefon na liście głośników; null: jeszcze go nie ma. */
    fun phone(name: String): Entity? = players.let { all ->
        all.firstOrNull { it.id == phoneId } ?: all.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }

    val ready: Boolean get() = ids.isNotEmpty()

    /** Dostępne głośniki i grupy. */
    val players: List<Entity>
        get() = ids.mapNotNull { entities[it] }
            .filter { it.available && it.text("mass_player_type") != null }
            .sortedBy { Search.normalize(it.name) }

    /** Wybrany głośnik, a gdy go nie ma: ten, który gra. */
    val current: Entity?
        get() = players.let { all ->
            all.firstOrNull { it.id == prefs.musicPlayer } ?: all.firstOrNull { it.state == "playing" } ?: all.firstOrNull()
        }

    fun choose(id: String) {
        prefs.musicPlayer = id
    }

    /** Znajduje głośniki Music Assistant; null: gotowe, inaczej treść błędu. */
    fun load(done: (String?) -> Unit) {
        ha.command(JSONObject().put("type", "config/entity_registry/list")) { reply ->
            if (!reply.ok) {
                done(reply.error)
                return@command
            }
            val found = objects(reply.result as? JSONArray).filter {
                it.optString("platform") == "music_assistant" && it.isNull("disabled_by") &&
                    it.optString("entity_id").startsWith("media_player.")
            }
            ids = found.map { it.optString("entity_id") }
            entry = found.firstNotNullOfOrNull { text(it, "config_entry_id") }.orEmpty()
            phoneId = prefs.phoneId.takeIf { it.isNotEmpty() }?.let { own ->
                found.firstOrNull { own in it.optString("unique_id") }?.optString("entity_id")
            }.orEmpty()
            entities.watch("muzyka", ids.toSet())
            done(if (ids.isEmpty()) "W Home Assistant nie ma integracji Music Assistant" else null)
        }
    }

    /** Usługa odtwarzacza [id]; [fail] dostaje treść błędu. */
    fun send(
        service: String, id: String, data: JSONObject = JSONObject(), domain: String = "media_player",
        fail: (String) -> Unit,
    ) = ha.command(
        call(domain, service, data).put("target", JSONObject().put("entity_id", id))
    ) { reply ->
        if (!reply.ok) {
            AppLog.add("$domain.$service $id: ${reply.error}")
            fail(reply.error)
        }
    }

    /** [enqueue]: play, next, add albo replace; null: tak, jak ustawiono w Music Assistant. */
    fun play(id: String, media: Media, enqueue: String? = null, radio: Boolean = false, fail: (String) -> Unit) {
        val data = JSONObject().put("media_id", media.uri)
        if (media.type.isNotEmpty()) data.put("media_type", media.type)
        enqueue?.let { data.put("enqueue", it) }
        if (radio) data.put("radio_mode", true)
        send("play_media", id, data, DOMAIN, fail)
    }

    /** null: błąd. */
    fun library(type: String, favorite: Boolean, offset: Int, done: (List<Media>?) -> Unit) {
        val data = JSONObject().put("config_entry_id", entry).put("media_type", type)
            .put("limit", PAGE).put("offset", offset)
        if (favorite) data.put("favorite", true)
        ask("get_library", data) { answer -> done(answer?.let { list(it.optJSONArray("items")) }) }
    }

    /** Wyniki w grupach z polskimi nagłówkami; null: błąd. */
    fun search(query: String, done: (List<Pair<String, List<Media>>>?) -> Unit) = ask(
        "search", JSONObject().put("config_entry_id", entry).put("name", query).put("limit", 8)
    ) { answer -> done(answer?.let(::sections)) }

    /** null: kolejka jest pusta albo nie dało się jej pobrać. */
    fun queue(id: String, done: (Queue?) -> Unit) {
        fun fetch(data: JSONObject, then: (JSONObject?) -> Unit) =
            ask("get_queue", data, id) { then(it?.optJSONObject(id)) }
        fetch(JSONObject()) { info ->
            if (info == null) {
                done(null)
                return@fetch
            }
            val total = info.optInt("items")
            val index = if (info.isNull("current_index")) 0 else info.optInt("current_index")
            // Starszy Home Assistant nie zna limitu i podaje tylko dwie pozycje
            val short = listOfNotNull(info.optJSONObject("current_item"), info.optJSONObject("next_item")).map(::queued)
            if (total == 0) {
                done(Queue(emptyList(), 0))
                return@fetch
            }
            fetch(JSONObject().put("limit", 60).put("offset", index)) { full ->
                val items = full?.optJSONArray("queue_items")?.let(::objects)?.map(::queued)
                done(Queue(items ?: short, total - index))
            }
        }
    }

    private fun call(domain: String, service: String, data: JSONObject) = JSONObject()
        .put("type", "call_service").put("domain", domain).put("service", service).put("service_data", data)

    private fun ask(service: String, data: JSONObject, id: String? = null, done: (JSONObject?) -> Unit) {
        val message = call(DOMAIN, service, data).put("return_response", true)
        id?.let { message.put("target", JSONObject().put("entity_id", it)) }
        ha.command(message) { reply ->
            if (!reply.ok) AppLog.add("$DOMAIN.$service: ${reply.error}")
            done((reply.result as? JSONObject)?.optJSONObject("response").takeIf { reply.ok })
        }
    }

    companion object {
        private const val DOMAIN = "music_assistant"

        /** Ile pozycji biblioteki pobiera się naraz. */
        const val PAGE = 60

        private val SECTIONS = listOf(
            "tracks" to "Utwory", "artists" to "Wykonawcy", "albums" to "Albumy", "playlists" to "Playlisty",
            "radio" to "Radio", "podcasts" to "Podcasty", "audiobooks" to "Audiobooki",
        )

        private fun text(json: JSONObject, key: String): String? =
            if (json.isNull(key)) null else json.optString(key).ifEmpty { null }

        private fun objects(array: JSONArray?): List<JSONObject> =
            if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optJSONObject(it) }

        fun media(json: JSONObject): Media {
            val artists = objects(json.optJSONArray("artists")).mapNotNull { text(it, "name") }.joinToString(", ")
            val version = text(json, "version")
            return Media(
                text(json, "media_type").orEmpty(), text(json, "uri").orEmpty(),
                text(json, "name").orEmpty() + if (version == null) "" else " ($version)",
                artists, text(json, "image") ?: json.optJSONObject("album")?.let { text(it, "image") },
            )
        }

        fun list(array: JSONArray?): List<Media> = objects(array).map(::media)

        fun sections(answer: JSONObject): List<Pair<String, List<Media>>> =
            SECTIONS.map { (key, title) -> title to list(answer.optJSONArray(key)) }.filter { it.second.isNotEmpty() }

        /** Pozycja kolejki; radio i zwykłe adresy nie mają opisu utworu. */
        fun queued(json: JSONObject): Media = json.optJSONObject("media_item")?.let(::media)
            ?: Media("", "", text(json, "name").orEmpty(), text(json, "stream_title").orEmpty(), null)

        /** Bieżąca sekunda utworu: HA podaje pozycję tylko przy zmianach. */
        fun position(player: Entity, now: Long): Int {
            val base = player.number("media_position") ?: return 0
            val since = player.text("media_position_updated_at")
                ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
            val passed = if (player.state == "playing" && since != null) (now - since).coerceAtLeast(0) / 1000.0 else 0.0
            val end = player.number("media_duration")?.takeIf { it > 0 } ?: Double.MAX_VALUE
            return (base + passed).coerceAtMost(end).toInt()
        }

        fun clock(seconds: Int): String {
            val rest = "%02d".format(seconds % 60)
            return if (seconds < 3600) "${seconds / 60}:$rest" else "${seconds / 3600}:%02d:$rest".format(seconds / 60 % 60)
        }
    }
}
