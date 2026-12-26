package pl.mdinstal.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SendspinTest {
    @Test
    fun picksFastestExchange() {
        val clock = ClockSync()
        assertNull(clock.offset)
        // Zegar serwera wyprzedza telefon o 1000, a powrót pierwszej wiadomości się opóźnił
        clock.add(sent = 0, received = 1100, answered = 1110, arrived = 5000)
        clock.add(sent = 10_000, received = 11_050, answered = 11_060, arrived = 10_110)
        assertEquals(1000L, clock.offset)
    }

    @Test
    fun describesPhoneForOldAndNewServers() {
        val data = Sendspin.hello("id", "Telefon", "0.1").getJSONObject("payload")
        listOf("player_support", "player@v1_support").forEach {
            val format = data.getJSONObject(it).getJSONArray("supported_formats").getJSONObject(0)
            assertEquals("pcm", format.getString("codec"))
            assertEquals(48000, format.getInt("sample_rate"))
        }
    }

    @Test
    fun ignoresStreamsOfOtherRoles() {
        assertTrue(Sendspin.concerns(JSONObject()))
        assertTrue(Sendspin.concerns(JSONObject("""{"roles":["player"]}""")))
        assertFalse(Sendspin.concerns(JSONObject("""{"roles":["artwork"]}""")))
    }
}
