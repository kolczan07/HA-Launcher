package pl.mdinstal.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class LandscapeTest {
    private fun sun(time: String) = Landscape.elevation(LocalDateTime.parse(time).atZone(ZoneId.of("Europe/Warsaw")))

    @Test
    fun sunFollowsSeasonAndHour() {
        assertEquals(61.4f, sun("2026-06-21T12:45"), 1f)
        assertEquals(14.6f, sun("2026-12-21T11:40"), 1f)
        // W grudniu słońce zachodzi około 15:30, a w czerwcu o tej porze stoi jeszcze wysoko
        assertTrue(sun("2026-12-26T16:00") < 0)
        assertTrue(sun("2026-06-21T16:00") > 35)
        assertTrue(sun("2026-06-21T00:45") < -10)
    }
}
