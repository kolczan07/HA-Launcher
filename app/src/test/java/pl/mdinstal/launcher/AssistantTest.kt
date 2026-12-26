package pl.mdinstal.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantTest {
    private fun answer(vararg events: String) =
        Assistant.Answer().apply { events.forEach { add(JSONObject(it)) } }

    // Kształt zdarzeń assist_pipeline/run z etapem „intent”
    @Test
    fun readsFinalAnswer() {
        val answer = answer(
            """{"type":"run-start","data":{"pipeline":"a"}}""",
            """{"type":"intent-end","data":{"processed_locally":false,"intent_output":{"response":{"speech":
                {"plain":{"speech":"Włączyłem światło","extra_data":null}}},"conversation_id":"01X"}}}""",
            """{"type":"run-end","data":null}""",
        )
        assertEquals("Włączyłem światło", answer.text)
        assertEquals("01X", answer.conversation)
        assertTrue(answer.finished)
        assertNull(answer.error)
    }

    @Test
    fun joinsPartsAndDropsTextBeforeTool() {
        val answer = answer(
            """{"type":"intent-progress","data":{"chat_log_delta":{"role":"assistant","content":"Sprawdzam"}}}""",
            """{"type":"intent-progress","data":{"chat_log_delta":{"tool_calls":[]}}}""",
            """{"type":"intent-progress","data":{"chat_log_delta":{"role":"assistant"}}}""",
            """{"type":"intent-progress","data":{"chat_log_delta":{"content":"Jest "}}}""",
            """{"type":"intent-progress","data":{"chat_log_delta":{"content":"21°C"}}}""",
            """{"type":"intent-progress","data":{"chat_log_delta":{"content":null}}}""",
        )
        assertEquals("Jest 21°C", answer.text)
    }

    @Test
    fun reportsError() {
        assertEquals("Timeout", answer("""{"type":"error","data":{"code":"timeout","message":"Timeout"}}""").error)
    }
}
