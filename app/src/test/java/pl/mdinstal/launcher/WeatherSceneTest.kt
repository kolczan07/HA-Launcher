package pl.mdinstal.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class WeatherSceneTest {
    private val conditions = listOf(
        "sunny", "clear-night", "partlycloudy", "cloudy", "fog", "hail", "lightning", "lightning-rainy",
        "pouring", "rainy", "snowy", "snowy-rainy", "windy", "windy-variant", "exceptional", "",
    )

    private fun light(color: Int): Double {
        fun part(shift: Int) = ((color shr shift and 255) / 255.0)
            .let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
    }

    @Test
    fun whiteTextIsReadableOnEverySky() {
        for (condition in conditions) for (night in listOf(true, false)) {
            val (top, bottom) = WeatherScene.colors(condition, night)
            listOf(top, bottom).forEach { assertTrue(1.05 / (light(it) + 0.05) >= 4.5) }
        }
    }

    @Test
    fun everyWeatherMoves() {
        assertTrue(conditions.all { WeatherScene.layers(it, false).isNotEmpty() })
        assertTrue(WeatherScene.Layer.SNOW in WeatherScene.layers("snowy", true))
        assertTrue(WeatherScene.Layer.STARS in WeatherScene.layers("clear-night", true))
    }

    @Test
    fun wrapsBothWays() {
        assertEquals(1f, WeatherScene.wrap(11f, 10f), 0.001f)
        assertEquals(9f, WeatherScene.wrap(-1f, 10f), 0.001f)
    }
}
