package pl.mdinstal.launcher

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Różnica zegarów z wymiany wiadomości o czasie; wszystko w mikrosekundach. */
class ClockSync {
    private class Sample(val offset: Long, val trip: Long)

    private val samples = ArrayDeque<Sample>()

    /** Zegar serwera minus zegar telefonu; null: jeszcze nieznana. */
    @Volatile
    var offset: Long? = null
        private set

    /** [sent] i [arrived]: zegar telefonu, [received] i [answered]: zegar serwera. */
    fun add(sent: Long, received: Long, answered: Long, arrived: Long) {
        samples.addLast(Sample(((received - sent) + (answered - arrived)) / 2, (arrived - sent) - (answered - received)))
        if (samples.size > 12) samples.removeFirst()
        // Najszybsza wymiana jest najmniej zakłócona przez sieć
        offset = samples.minBy { it.trip }.offset
    }
}

/**
 * Telefon jako głośnik Music Assistant: klient protokołu Sendspin w wersji bez parowania, którą serwer
 * przyjmuje domyślnie. Zdarzenia przychodzą na wątku głównym, a dźwięk ([Listener.onAudio]) na wątku sieci.
 */
class Sendspin(private val id: String, private val name: String, private val version: String, private val listener: Listener) {
    interface Listener {
        fun onOpen()
        fun onClosed(why: String)
        fun onStream(rate: Int, channels: Int)
        fun onClear()
        fun onEnd()
        fun onAudio(at: Long, data: ByteArray)
        fun onVolume(percent: Int)
        fun onMute(on: Boolean)
        fun onPlaying(on: Boolean)
        fun onCommands(names: Set<String>)
        fun onMetadata(metadata: JSONObject)
    }

    val clock = ClockSync()
    private val main = Handler(Looper.getMainLooper())
    private var socket: WebSocket? = null
    private var asked = 0
    private val ask = Runnable { askTime() }

    fun connect(url: String) {
        close()
        asked = 0
        socket = HTTP.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(hello(id, name, version).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val arrived = now()
                val message = runCatching { JSONObject(text) }.getOrNull() ?: return
                val data = message.optJSONObject("payload") ?: JSONObject()
                if (message.optString("type") == "server/time") {
                    clock.add(
                        data.optLong("client_transmitted"), data.optLong("server_received"),
                        data.optLong("server_transmitted"), arrived,
                    )
                    return
                }
                main.post { if (webSocket === socket) handle(message.optString("type"), data) }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                // Rodzaj 4 to dźwięk, potem czas odtworzenia i próbki
                if (bytes.size <= HEADER || bytes[0].toInt() != 4) return
                val buffer = bytes.asByteBuffer()
                buffer.get()
                val at = buffer.getLong()
                val data = ByteArray(buffer.remaining())
                buffer.get(data)
                listener.onAudio(at, data)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                main.post { lost(webSocket, "zamknięte ($code)") }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                main.post { lost(webSocket, t.message ?: t.javaClass.simpleName) }
            }
        })
    }

    private fun lost(which: WebSocket, why: String) {
        if (which !== socket) return
        socket = null
        main.removeCallbacks(ask)
        listener.onClosed(why)
    }

    private fun handle(type: String, data: JSONObject) {
        when (type) {
            "server/hello" -> {
                askTime()
                listener.onOpen()
            }
            "stream/start" -> data.optJSONObject("player")?.let {
                listener.onStream(it.optInt("sample_rate"), it.optInt("channels"))
            }
            "stream/clear" -> if (concerns(data)) listener.onClear()
            "stream/end" -> if (concerns(data)) listener.onEnd()
            "server/command" -> data.optJSONObject("player")?.let {
                when (it.optString("command")) {
                    "volume" -> listener.onVolume(it.optInt("volume"))
                    "mute" -> listener.onMute(it.optBoolean("mute"))
                }
            }
            "group/update" -> if (!data.isNull("playback_state")) {
                listener.onPlaying(data.optString("playback_state") == "playing")
            }
            "server/state" -> {
                data.optJSONObject("controller")?.optJSONArray("supported_commands")?.let { names ->
                    listener.onCommands((0 until names.length()).map { names.optString(it) }.toSet())
                }
                data.optJSONObject("metadata")?.let(listener::onMetadata)
            }
        }
    }

    /** Na początku gęsto, żeby szybko złapać dobry pomiar, potem co kilka sekund. */
    private fun askTime() {
        main.removeCallbacks(ask)
        val current = socket ?: return
        current.send(message("client/time", JSONObject().put("client_transmitted", now())).toString())
        asked++
        main.postDelayed(ask, if (asked < 12) 250 else 4000)
    }

    fun state(volume: Int, muted: Boolean) {
        socket?.send(stateMessage(volume, muted).toString())
    }

    /** Polecenie dla całej grupy: play, pause, stop, next, previous. */
    fun command(name: String) {
        socket?.send(
            message("client/command", JSONObject().put("controller", JSONObject().put("command", name))).toString()
        )
    }

    fun close() {
        main.removeCallbacks(ask)
        val old = socket ?: return
        socket = null
        old.send(message("client/goodbye", JSONObject().put("reason", "user_request")).toString())
        old.close(1000, null)
    }

    companion object {
        const val PORT = 8927
        private const val HEADER = 9
        private val HTTP = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()

        /** Zegar telefonu w mikrosekundach; ten sam, którym AudioTrack opisuje odtwarzanie. */
        fun now(): Long = System.nanoTime() / 1000

        private fun message(type: String, payload: JSONObject) = JSONObject().put("type", type).put("payload", payload)

        /** Wsparcie odtwarzania pod dwiema nazwami: starsze i nowsze serwery czytają inną. */
        fun hello(id: String, name: String, version: String): JSONObject {
            fun format(rate: Int) =
                JSONObject().put("codec", "pcm").put("channels", 2).put("sample_rate", rate).put("bit_depth", 16)
            val support = JSONObject()
                .put("supported_formats", JSONArray().put(format(48000)).put(format(44100)))
                // Około dziesięciu sekund dźwięku
                .put("buffer_capacity", 2_000_000)
                .put("supported_commands", JSONArray().put("volume").put("mute"))
            return message(
                "client/hello",
                JSONObject().put("client_id", id).put("name", name).put("version", 1)
                    .put("supported_roles", JSONArray().put("player@v1").put("controller@v1").put("metadata@v1"))
                    .put(
                        "device_info",
                        JSONObject().put("product_name", "HA Launcher").put("manufacturer", "MD-INSTAL")
                            .put("software_version", version),
                    )
                    .put("player_support", support).put("player@v1_support", support),
            )
        }

        fun stateMessage(volume: Int, muted: Boolean): JSONObject = message(
            "client/state",
            JSONObject().put("state", "synchronized").put("available", true).put(
                "player",
                JSONObject().put("volume", volume).put("muted", muted).put("output_delay_ms", 0)
                    .put("required_lead_time_ms", 500).put("min_buffer_ms", 500)
                    .put("supported_commands", JSONArray().put("volume").put("mute")),
            ),
        )

        /** Brak listy ról oznacza wszystkie. */
        fun concerns(data: JSONObject): Boolean {
            val roles = data.optJSONArray("roles") ?: return true
            return (0 until roles.length()).any { roles.optString(it).substringBefore('@') == "player" }
        }
    }
}
