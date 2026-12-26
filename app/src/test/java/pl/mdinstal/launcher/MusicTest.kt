package pl.mdinstal.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicTest {
    // Kształt odpowiedzi według schemas.py integracji music_assistant
    private val track = """{"media_type":"track","uri":"library://track/5","name":"Utwór","version":"Live","image":null,
        "favorite":true,"artists":[{"name":"A","uri":"x"},{"name":"B","uri":"y"}],
        "album":{"name":"Płyta","uri":"z","image":"http://ma/1.jpg"}}"""

    @Test
    fun readsTrack() {
        val media = Music.media(JSONObject(track))
        assertEquals("Utwór (Live)", media.name)
        assertEquals("A, B", media.detail)
        assertEquals("http://ma/1.jpg", media.image)
        assertEquals("library://track/5", media.uri)
    }

    @Test
    fun skipsEmptySections() {
        val found = Music.sections(JSONObject("""{"artists":[],"albums":[],"tracks":[$track],"radio":[]}"""))
        assertEquals(listOf("Utwory"), found.map { it.first })
    }

    @Test
    fun readsQueueItemWithoutMedia() {
        val media = Music.queued(JSONObject("""{"queue_item_id":"1","name":"Radio X","media_item":null,"stream_title":null}"""))
        assertEquals("Radio X", media.name)
        assertEquals("", media.detail)
        assertNull(media.image)
    }

    @Test
    fun countsPositionOnlyWhilePlaying() {
        val now = java.time.Instant.parse("2026-12-26T10:00:10Z").toEpochMilli()
        fun player(state: String) = Entity("media_player.a", state, JSONObject(
            """{"media_position":30,"media_duration":35,"media_position_updated_at":"2026-12-26T10:00:07.000000+00:00"}"""
        ))
        assertEquals(33, Music.position(player("playing"), now))
        assertEquals(30, Music.position(player("paused"), now))
        assertEquals(35, Music.position(player("playing"), now + 60_000))
    }

    @Test
    fun formatsTime() {
        assertEquals("0:05", Music.clock(5))
        assertEquals("3:07", Music.clock(187))
        assertEquals("1:02:03", Music.clock(3723))
    }
}
