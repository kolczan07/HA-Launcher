package pl.mdinstal.launcher

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    // Kształt odpowiedzi history/history_during_period
    @Test
    fun readsStatesAndSkipsGaps() {
        val array = JSONArray("""[{"s":"21.5","lu":100.5},{"s":"unavailable","lu":200},{"s":"22","lu":300}]""")
        assertEquals(listOf(Point(100.5, 21.5), Point(300.0, 22.0)), History.parseStates(array, null))
        assertEquals(emptyList<Point>(), History.parseStates(null, null))
    }

    @Test
    fun readsThermostatAttribute() {
        val array = JSONArray("""[{"s":"heat","lu":1,"a":{"current_temperature":46}},{"s":"off","lu":2,"a":{}}]""")
        assertEquals(listOf(Point(1.0, 46.0)), History.parseStates(array, "current_temperature"))
    }

    @Test
    fun readsStatisticsInSeconds() {
        val array = JSONArray("""[{"start":3600000,"mean":5.5},{"start":7200000,"mean":null,"state":7}]""")
        assertEquals(listOf(Point(3600.0, 5.5), Point(7200.0, 7.0)), History.parseStatistics(array))
    }

    @Test
    fun thinsLongSeries() {
        val points = (0..9999).map { Point(it.toDouble(), it.toDouble()) }
        val thin = History.thin(points, 100)
        assertEquals(100, thin.size)
        assertTrue(thin.zipWithNext().all { (a, b) -> a.time < b.time && a.value < b.value })
        assertEquals(points.take(3), History.thin(points.take(3), 100))
    }

    @Test
    fun readsIconPackComponents() {
        assertEquals("com.a/com.a.Main", IconPack.component("ComponentInfo{com.a/.Main}"))
        assertEquals("com.a/com.b.Main", IconPack.component("ComponentInfo{com.a/com.b.Main}"))
        assertNull(IconPack.component(":CALENDAR"))
    }
}
