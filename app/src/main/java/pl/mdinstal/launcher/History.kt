package pl.mdinstal.launcher

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Pomiar: czas w sekundach i wartość. */
data class Point(val time: Double, val value: Double)

/** Historia encji z rejestratora Home Assistanta. */
class History(private val ha: HaClient) {
    private class Cached(val at: Long, val points: List<Point>)

    private val sparks = HashMap<String, Cached>()
    private val loading = HashSet<String>()

    /** Ostatnia doba do małego wykresu; pobierana najwyżej co 10 minut. */
    fun spark(entity: Entity, done: (List<Point>) -> Unit) {
        val id = entity.id
        val known = sparks[id]
        known?.let { done(it.points) }
        if (known != null && System.currentTimeMillis() - known.at < 600_000) return
        if (ha.status != HaClient.Status.ONLINE || !loading.add(id)) return
        load(entity, 24) { points ->
            loading.remove(id)
            // Pusty wynik też zapamiętujemy, żeby nie pytać przy każdej zmianie stanu
            sparks[id] = Cached(System.currentTimeMillis(), points ?: known?.points.orEmpty())
            done(sparks.getValue(id).points)
            onReady()
        }
    }

    /** Nowe dane: widok, który o nie prosił, mógł już zostać zbudowany od nowa. */
    var onReady: () -> Unit = {}

    /** Po utracie połączenia odpowiedzi już nie przyjdą. */
    fun reset() = loading.clear()

    /** null: nie udało się pobrać. */
    fun load(entity: Entity, hours: Int, done: (List<Point>?) -> Unit) {
        // Dłuższy zakres najpierw ze statystyk godzinowych: są o wiele mniejsze
        if (hours > 24 && entity.domain == "sensor") statistics(entity, hours, done) else states(entity, hours, done)
    }

    private fun start(hours: Int) = Instant.now().minusSeconds(hours * 3600L).toString()

    private fun statistics(entity: Entity, hours: Int, done: (List<Point>?) -> Unit) = ha.command(
        JSONObject().put("type", "recorder/statistics_during_period").put("start_time", start(hours))
            .put("statistic_ids", JSONArray(listOf(entity.id))).put("period", "hour")
            .put("types", JSONArray(listOf("mean", "state")))
    ) { reply ->
        val points = parseStatistics((reply.result as? JSONObject)?.optJSONArray(entity.id))
        if (points.isEmpty()) states(entity, hours, done) else done(points)
    }

    private fun states(entity: Entity, hours: Int, done: (List<Point>?) -> Unit) {
        val attribute = if (entity.isThermostat) "current_temperature" else null
        ha.command(
            JSONObject().put("type", "history/history_during_period").put("start_time", start(hours))
                .put("entity_ids", JSONArray(listOf(entity.id)))
                .put("minimal_response", attribute == null)
                .put("no_attributes", attribute == null)
                .put("significant_changes_only", false)
        ) { reply ->
            if (!reply.ok) AppLog.add("Historia: ${reply.error}")
            done(if (reply.ok) parseStates((reply.result as? JSONObject)?.optJSONArray(entity.id), attribute) else null)
        }
    }

    companion object {
        fun charted(entity: Entity): Boolean =
            entity.isThermostat || (entity.domain == "sensor" || entity.isNumber) && entity.state.toDoubleOrNull() != null

        fun parseStates(array: JSONArray?, attribute: String?): List<Point> = objects(array).mapNotNull {
            val value = if (attribute == null) it.optString("s").toDoubleOrNull()
            else it.optJSONObject("a")?.optDouble(attribute)
            point(it.optDouble("lu"), value)
        }

        /** Czas w statystykach jest w milisekundach. */
        fun parseStatistics(array: JSONArray?): List<Point> = objects(array).mapNotNull {
            val value = listOf("mean", "state").map { key -> it.optDouble(key) }.firstOrNull { v -> !v.isNaN() }
            point(it.optDouble("start") / 1000, value)
        }

        private fun point(time: Double, value: Double?) =
            if (value == null || !value.isFinite() || !time.isFinite()) null else Point(time, value)

        private fun objects(array: JSONArray?): List<JSONObject> =
            if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optJSONObject(it) }

        /** Uśrednia do najwyżej [count] punktów w równych odstępach czasu. */
        fun thin(points: List<Point>, count: Int): List<Point> {
            if (points.size <= count) return points
            val from = points.first().time
            val span = points.last().time - from
            if (span <= 0) return points.take(1)
            return points.groupBy { ((it.time - from) / span * count).toInt().coerceAtMost(count - 1) }
                .toSortedMap().values
                .map { part -> Point(part.map { it.time }.average(), part.map { it.value }.average()) }
        }
    }
}
