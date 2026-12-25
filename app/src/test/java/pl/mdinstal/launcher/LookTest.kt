package pl.mdinstal.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class LookTest {
    private fun look(id: String, state: String, attributes: String = "{}") =
        Look.of(Entity(id, state, JSONObject(attributes)))

    @Test
    fun colorShowsWhatIsGoingOn() {
        assertEquals(Look.ACTIVE, look("light.salon", "on"))
        assertEquals(Look.NEUTRAL, look("light.salon", "off"))
        assertEquals(Look.HEAT, look("water_heater.cwu", "heat_pump"))
        assertEquals(Look.NEUTRAL, look("climate.dom", "off"))
        assertEquals(Look.COOL, look("climate.dom", "cool"))
        assertEquals(Look.ENERGY, look("sensor.pv", "1500", """{"device_class":"power"}"""))
        assertEquals(Look.HEAT, look("sensor.cwu", "46", """{"unit_of_measurement":"°C"}"""))
        assertEquals(Look.NEUTRAL, look("sensor.salon", "21.5", """{"device_class":"temperature"}"""))
        assertEquals(Look.ALERT, look("lock.furtka", "unlocked"))
        assertEquals(Look.ALERT, look("cover.brama", "open", """{"device_class":"gate"}"""))
        assertEquals(Look.NEUTRAL, look("cover.roleta", "open", """{"device_class":"shutter"}"""))
        assertEquals(Look.NEUTRAL, look("binary_sensor.internet", "on", """{"device_class":"connectivity"}"""))
        assertEquals(Look.NEUTRAL, look("lock.furtka", "unavailable"))
    }
}
