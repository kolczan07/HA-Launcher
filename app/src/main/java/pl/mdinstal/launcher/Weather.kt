package pl.mdinstal.launcher

import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/** Prognoza na jeden dzień. */
data class Day(val date: LocalDate, val condition: String, val high: Double?, val low: Double?)

/** Prognoza dzienna z encji pogody w Home Assistant. */
class Weather(private val ha: HaClient) {
    private class Cached(val at: Long, val days: List<Day>)

    private val known = HashMap<String, Cached>()
    private val loading = HashSet<String>()

    /** Nowe dane: widok, który o nie prosił, mógł już zostać zbudowany od nowa. */
    var onReady: () -> Unit = {}

    /** Po utracie połączenia odpowiedzi już nie przyjdą. */
    fun reset() = loading.clear()

    /** Oddaje ostatnią prognozę od razu, a świeżą pobiera najwyżej co 30 minut. */
    fun daily(entity: Entity, done: (List<Day>) -> Unit) {
        val id = entity.id
        val last = known[id]
        last?.let { done(it.days) }
        if (last != null && System.currentTimeMillis() - last.at < 1_800_000) return
        // Bit 1: encja podaje prognozę dzienną
        if ((entity.number("supported_features")?.toInt() ?: 0) and 1 == 0) return
        if (ha.status != HaClient.Status.ONLINE || !loading.add(id)) return
        var subscription: HaClient.Subscription? = null
        subscription = ha.subscribe(
            JSONObject().put("type", "weather/subscribe_forecast").put("entity_id", id).put("forecast_type", "daily"),
            onEvent = { event ->
                subscription?.cancel()
                loading.remove(id)
                val days = parse(event, ZoneId.systemDefault())
                known[id] = Cached(System.currentTimeMillis(), days)
                done(days)
                onReady()
            },
            onReply = { reply ->
                if (!reply.ok) {
                    // Zostaje w „loading”, żeby nie ponawiać przy każdej zmianie stanu
                    AppLog.add("Prognoza: ${reply.error}")
                }
            },
        )
    }

    companion object {
        fun parse(event: JSONObject, zone: ZoneId): List<Day> {
            val array = event.optJSONArray("forecast") ?: return emptyList()
            return (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val time = item.optString("datetime")
                val date = runCatching { OffsetDateTime.parse(time).atZoneSameInstant(zone).toLocalDate() }
                    .recoverCatching { LocalDate.parse(time.take(10)) }.getOrNull() ?: return@mapNotNull null
                Day(date, item.optString("condition"), number(item, "temperature"), number(item, "templow"))
            }
        }

        private fun number(item: JSONObject, key: String): Double? = item.optDouble(key).takeUnless { it.isNaN() }

        fun title(condition: String): String = when (condition) {
            "sunny" -> "Słonecznie"
            "clear-night" -> "Bezchmurnie"
            "partlycloudy" -> "Częściowe zachmurzenie"
            "cloudy" -> "Pochmurno"
            "fog" -> "Mgła"
            "hail" -> "Grad"
            "lightning" -> "Burza"
            "lightning-rainy" -> "Burza z deszczem"
            "pouring" -> "Ulewa"
            "rainy" -> "Deszcz"
            "snowy" -> "Śnieg"
            "snowy-rainy" -> "Deszcz ze śniegiem"
            "windy", "windy-variant" -> "Wietrznie"
            "exceptional" -> "Groźna pogoda"
            else -> condition
        }

        fun icon(condition: String): Int = when (condition) {
            "sunny" -> R.drawable.ic_weather_sunny
            "clear-night" -> R.drawable.ic_weather_night
            "cloudy" -> R.drawable.ic_weather_cloudy
            "fog" -> R.drawable.ic_weather_fog
            "hail" -> R.drawable.ic_weather_hail
            "lightning" -> R.drawable.ic_weather_lightning
            "lightning-rainy" -> R.drawable.ic_weather_storm
            "pouring" -> R.drawable.ic_weather_pouring
            "rainy" -> R.drawable.ic_weather_rainy
            "snowy" -> R.drawable.ic_weather_snowy
            "snowy-rainy" -> R.drawable.ic_weather_sleet
            "windy", "windy-variant" -> R.drawable.ic_weather_windy
            "exceptional" -> R.drawable.ic_alert
            else -> R.drawable.ic_weather
        }

        fun degrees(value: Double?): String = value?.let { "${Math.round(it)}°" } ?: "–"
    }
}
