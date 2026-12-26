package pl.mdinstal.launcher

import org.json.JSONObject

/** Rozmowa z asystentem HA (Assist). Trwa, dopóki działa launcher. */
class Assistant(private val ha: HaClient) {
    enum class From { ME, HOME, ERROR }

    data class Message(val from: From, val text: String)

    /** Zbiera odpowiedź ze zdarzeń assist_pipeline/run. */
    class Answer {
        var text = ""
            private set
        var error: String? = null
            private set
        var conversation: String? = null
            private set
        var finished = false
            private set

        fun add(event: JSONObject) {
            val data = event.optJSONObject("data") ?: JSONObject()
            when (event.optString("type")) {
                "intent-progress" -> data.optJSONObject("chat_log_delta")?.let { delta ->
                    // Nowa wypowiedź, np. po użyciu narzędzia, zastępuje poprzednią
                    if (delta.has("role")) text = ""
                    if (!delta.isNull("content") && delta.opt("content") is String) text += delta.getString("content")
                }
                "intent-end" -> data.optJSONObject("intent_output")?.let { output ->
                    if (!output.isNull("conversation_id")) conversation = output.optString("conversation_id")
                    val speech = output.optJSONObject("response")?.optJSONObject("speech")
                        ?.optJSONObject("plain")?.optString("speech").orEmpty()
                    if (speech.isNotBlank()) text = speech
                }
                "error" -> error = data.optString("message").ifEmpty { "Nieznany błąd asystenta" }
                "run-end" -> finished = true
            }
        }
    }

    var messages: List<Message> = emptyList()
        private set

    /** Odpowiedź w trakcie pisania; null: na nic nie czekamy. */
    var pending: String? = null
        private set

    var onChange: () -> Unit = {}
    private var run: HaClient.Subscription? = null
    private var conversation: String? = null
    private var lastPipeline = ""

    /** Pusty [pipeline] oznacza asystenta domyślnego w HA. */
    fun send(text: String, pipeline: String) {
        if (text.isBlank() || pending != null) return
        add(Message(From.ME, text.trim()))
        // Inny asystent nie zna poprzedniej rozmowy
        if (pipeline != lastPipeline) conversation = null
        lastPipeline = pipeline
        val message = JSONObject().put("type", "assist_pipeline/run")
            .put("start_stage", "intent").put("end_stage", "intent")
            .put("input", JSONObject().put("text", text.trim()))
        if (pipeline.isNotEmpty()) message.put("pipeline", pipeline)
        conversation?.let { message.put("conversation_id", it) }
        val answer = Answer()
        pending = ""
        run = ha.subscribe(
            message,
            onEvent = { event ->
                answer.add(event)
                pending = answer.text
                answer.conversation?.let { conversation = it }
                val error = answer.error
                when {
                    error != null -> finish(Message(From.ERROR, error))
                    answer.finished -> finish(Message(From.HOME, answer.text.ifBlank { "Gotowe" }))
                    else -> onChange()
                }
            },
            onReply = { reply -> if (!reply.ok) finish(Message(From.ERROR, reply.error)) },
        )
        if (run == null) finish(Message(From.ERROR, "Brak połączenia z Home Assistant")) else onChange()
    }

    /** Połączenie padło, więc odpowiedź już nie przyjdzie. */
    fun lost() {
        if (pending != null) finish(Message(From.ERROR, "Połączenie przerwane, wyślij jeszcze raz"))
    }

    fun clear() {
        run?.cancel()
        run = null
        pending = null
        conversation = null
        messages = emptyList()
        onChange()
    }

    private fun finish(message: Message) {
        run?.cancel()
        run = null
        pending = null
        add(message)
        onChange()
    }

    private fun add(message: Message) {
        messages = (messages + message).takeLast(LIMIT)
    }

    /** Asystenci z HA: identyfikator i nazwa; null: nie udało się pobrać. */
    fun pipelines(done: (List<Pair<String, String>>?) -> Unit) =
        ha.command(JSONObject().put("type", "assist_pipeline/pipeline/list")) { reply ->
            val array = (reply.result as? JSONObject)?.optJSONArray("pipelines")
            done(
                if (!reply.ok || array == null) null
                else (0 until array.length()).map { array.getJSONObject(it) }.map { it.optString("id") to it.optString("name") }
            )
        }

    private companion object {
        const val LIMIT = 60
    }
}
