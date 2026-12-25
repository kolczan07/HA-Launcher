package pl.mdinstal.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class WeatherTest {
    // Kształt zdarzenia weather/subscribe_forecast
    @Test
    fun readsForecastInLocalDays() {
        val event = JSONObject(
            """{"type":"daily","forecast":[
            {"datetime":"2026-12-26T23:30:00+00:00","condition":"snowy","temperature":1.6,"templow":-3},
            {"datetime":"2026-12-28","condition":"sunny","temperature":4},
            {"condition":"rainy"}]}"""
        )
        assertEquals(
            listOf(
                Day(LocalDate.of(2026, 12, 27), "snowy", 1.6, -3.0),
                Day(LocalDate.of(2026, 12, 28), "sunny", 4.0, null),
            ),
            Weather.parse(event, ZoneId.of("Europe/Warsaw")),
        )
        assertEquals(emptyList<Day>(), Weather.parse(JSONObject("""{"forecast":null}"""), ZoneId.of("UTC")))
    }

    @Test
    fun roundsDegrees() {
        assertEquals("2°", Weather.degrees(1.6))
        assertEquals("-3°", Weather.degrees(-3.0))
        assertEquals("–", Weather.degrees(null))
    }

    @Test
    fun clockWatchesOnlyChosenWeather() {
        val board = Board()
        val clock = board.add(Item(0, Type.CLOCK, w = 4, h = 2))!!
        assertEquals(emptySet<String>(), board.entityIds())
        board.setKey(clock.id, "none")
        assertEquals(emptySet<String>(), board.entityIds())
        board.setKey(clock.id, "weather.dom")
        assertEquals(setOf("weather.dom"), board.entityIds())
    }
}
