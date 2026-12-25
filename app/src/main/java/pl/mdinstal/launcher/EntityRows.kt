package pl.mdinstal.launcher

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import org.json.JSONObject

/** Wiersze sterowania encjami: w wynikach wyszukiwania i w oknie kafelka. */
class EntityRows(
    private val context: Context,
    private val app: App,
    private val camera: (Entity) -> Unit,
) {
    /** Jeden wiersz; [update] nanosi nowy stan bez budowania widoków od nowa. */
    class Row(val id: String, val view: View, val update: (Entity?) -> Unit)

    fun create(id: String): Row {
        val name = Ui.text(context, id, 16f)
        val detail = Ui.text(context, "", 13f, Ui.MUTED)
        val line = Ui.row(context)
        line.addView(
            Ui.column(context).apply {
                addView(name)
                addView(detail)
            },
            Ui.stretch(),
        )
        val card = Ui.column(context).apply {
            background = Ui.round(context, Ui.CARD)
            minimumHeight = Ui.dp(context, 64)
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 16), Ui.dp(context, 8), Ui.dp(context, 12), Ui.dp(context, 8))
            addView(line)
        }
        val domain = id.substringBefore('.')
        val update: (Entity?) -> Unit = when {
            domain == "cover" -> cover(id, card, line, detail)
            domain == "scene" -> scene(id, line, detail)
            domain in DOOR -> door(id, line, detail)
            domain == "media_player" -> player(id, line, detail)
            domain == "light" || domain == "switch" || domain == "input_boolean" -> toggle(id, card, line, detail)
            domain in TARGET -> target(id, line, detail)
            else -> { entity -> detail.text = entity?.let { describe(it) } ?: NONE }
        }
        return Row(id, card) { entity ->
            name.text = entity?.name ?: id
            update(entity)
        }
    }

    private fun toggle(id: String, card: LinearLayout, line: LinearLayout, detail: TextView): (Entity?) -> Unit {
        val switch = Switch(context)
        switch.minHeight = Ui.dp(context, 48)
        switch.setOnClickListener {
            // Położenie przełącznika ustala dopiero odpowiedź z HA
            switch.isChecked = app.entities[id]?.isOn == true
            app.entities[id]?.let { app.entities.toggle(it) }
        }
        line.addView(switch)
        val dimmer = SeekBar(context).apply {
            min = 1
            max = 100
            visibility = View.GONE
            contentDescription = "Jasność"
        }
        var dragging = false
        dimmer.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) detail.text = "$value%"
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                dragging = true
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                dragging = false
                app.entities.setBrightness(id, bar.progress)
            }
        })
        card.addView(dimmer, Ui.wide(context, 0, Ui.dp(context, 44)))
        return { entity ->
            val on = entity?.isOn == true
            switch.isChecked = on
            switch.isEnabled = entity?.available == true
            dimmer.visibility = if (on && entity?.dimmable == true) View.VISIBLE else View.GONE
            if (!dragging) {
                val percent = entity?.number("brightness")?.let { Math.round(it / 2.55).toInt().coerceIn(1, 100) }
                percent?.let { dimmer.progress = it }
                detail.text = when {
                    entity == null || !entity.available -> NONE
                    on && percent != null -> "$percent%"
                    on -> "Włączone"
                    else -> "Wyłączone"
                }
            }
        }
    }

    private fun target(id: String, line: LinearLayout, detail: TextView): (Entity?) -> Unit {
        val minus = Ui.button(context, "−") { app.entities.adjust(id, -1) }
        val plus = Ui.button(context, "+") { app.entities.adjust(id, 1) }
        minus.contentDescription = "Zmniejsz"
        plus.contentDescription = "Zwiększ"
        val value = Ui.text(context, "", 17f).apply {
            gravity = android.view.Gravity.CENTER
            minWidth = Ui.dp(context, 72)
        }
        line.addView(minus)
        line.addView(value)
        line.addView(plus)
        return { entity ->
            val setpoint = entity?.setpoint()
            val wanted = entity?.let { app.entities.target(it) }
            val visible = if (setpoint != null) View.VISIBLE else View.GONE
            listOf(minus, value, plus).forEach { it.visibility = visible }
            if (setpoint != null && wanted != null) value.text = Format.value(wanted, setpoint.unit)
            detail.text = when {
                entity == null || !entity.available -> NONE
                entity.isThermostat -> listOfNotNull(entity.reading(), Format.mode(entity.state)).joinToString(" · ")
                else -> ""
            }
        }
    }

    private fun player(id: String, line: LinearLayout, detail: TextView): (Entity?) -> Unit {
        fun send(service: String) = app.entities.service("media_player", service, id)
        val play = Ui.button(context, "▶") { send("media_play_pause") }
        line.addView(Ui.button(context, "⏮") { send("media_previous_track") }.apply { contentDescription = "Poprzedni" })
        line.addView(play)
        line.addView(Ui.button(context, "⏭") { send("media_next_track") }.apply { contentDescription = "Następny" })
        return { entity ->
            val playing = entity?.state == "playing"
            play.text = if (playing) "⏸" else "▶"
            play.contentDescription = if (playing) "Pauza" else "Odtwarzaj"
            detail.text = when {
                entity == null || !entity.available -> NONE
                else -> listOfNotNull(entity.text("media_title"), entity.text("media_artist"))
                    .joinToString(" · ").ifEmpty { if (playing) "Gra" else "Zatrzymany" }
            }
        }
    }

    /** Kamera otwiera podgląd, reszta wymaga potwierdzenia: chodzi o drzwi i bramę. */
    private fun door(id: String, line: LinearLayout, detail: TextView): (Entity?) -> Unit {
        val domain = id.substringBefore('.')
        val button = Ui.button(context, if (domain == "camera") "Podgląd" else "Uruchom", accent = true) {
            val entity = app.entities[id] ?: return@button
            if (domain == "camera") camera(entity) else confirm(entity)
        }
        line.addView(button)
        return { entity ->
            // Nieużywany jeszcze przycisk ma stan „unknown”
            button.isEnabled = entity != null && entity.state != "unavailable"
            button.alpha = if (button.isEnabled) 1f else 0.4f
            detail.text = when {
                entity == null || !button.isEnabled -> NONE
                domain == "lock" -> if (entity.state == "locked") "Zamknięte" else "Otwarte"
                else -> ""
            }
        }
    }

    private fun scene(id: String, line: LinearLayout, detail: TextView): (Entity?) -> Unit {
        line.addView(Ui.button(context, "Włącz", accent = true) { app.entities.service("scene", "turn_on", id) })
        return { entity -> detail.text = entity?.let { describe(it) } ?: NONE }
    }

    private fun cover(id: String, card: LinearLayout, line: LinearLayout, detail: TextView): (Entity?) -> Unit {
        fun send(service: String, question: String) {
            val entity = app.entities[id] ?: return
            if (isShade(entity) || service == "stop_cover") {
                app.entities.service("cover", service, id)
            } else {
                ask("$question: ${entity.name}?") { app.entities.service("cover", service, id) }
            }
        }
        val open = Ui.button(context, "▲") { send("open_cover", "Otworzyć") }
        val stop = Ui.button(context, "■") { send("stop_cover", "") }
        val close = Ui.button(context, "▼") { send("close_cover", "Zamknąć") }
        open.contentDescription = "Otwórz"
        stop.contentDescription = "Stop"
        close.contentDescription = "Zamknij"
        listOf(open, stop, close).forEach(line::addView)
        val slider = SeekBar(context).apply {
            max = 100
            visibility = View.GONE
            contentDescription = "Pozycja"
        }
        var dragging = false
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) detail.text = "$value%"
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                dragging = true
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                dragging = false
                app.entities.service("cover", "set_cover_position", id, JSONObject().put("position", bar.progress))
            }
        })
        card.addView(slider, Ui.wide(context, 0, Ui.dp(context, 44)))
        return { entity ->
            val ready = entity?.available == true
            listOf(open, stop, close).forEach {
                it.isEnabled = ready
                it.alpha = if (ready) 1f else 0.4f
            }
            // Bit 4 oznacza ustawianie pozycji; bramy suwakiem nie ruszamy
            val features = entity?.number("supported_features")?.toInt() ?: 0
            val sliding = ready && entity != null && features and 4 != 0 && isShade(entity)
            slider.visibility = if (sliding) View.VISIBLE else View.GONE
            if (!dragging) {
                entity?.number("current_position")?.let { slider.progress = it.toInt() }
                detail.text = entity?.let { describe(it) } ?: NONE
            }
        }
    }

    fun confirm(entity: Entity) {
        val (service, action) = when (entity.domain) {
            "lock" -> if (entity.state == "locked") "unlock" to "Otworzyć" else "lock" to "Zamknąć"
            "button", "input_button" -> "press" to "Uruchomić"
            else -> "turn_on" to "Uruchomić"
        }
        ask("$action: ${entity.name}?") { app.entities.service(entity.domain, service, entity.id) }
    }

    private fun ask(question: String, yes: () -> Unit) {
        AlertDialog.Builder(context)
            .setTitle(question)
            .setPositiveButton("Tak") { _, _ -> yes() }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    companion object {
        const val NONE = "Niedostępne"
        val TOGGLE = setOf("light", "switch", "input_boolean")
        val DOOR = setOf("camera", "lock", "button", "input_button", "script")
        val TARGET = setOf("climate", "water_heater", "number", "input_number")

        /** Rodzaje encji, które można znaleźć w wyszukiwarce i położyć na pulpicie. */
        val SUPPORTED = TOGGLE + DOOR + TARGET +
            setOf("cover", "scene", "media_player", "sensor", "binary_sensor", "weather")

        /** Kolejność w pokoju. */
        val ORDER = listOf(
            "light", "scene", "cover", "climate", "water_heater", "media_player", "switch", "input_boolean", "lock",
            "button", "input_button", "script", "camera", "number", "input_number", "weather", "binary_sensor", "sensor",
        )

        private val SHADES = setOf("shutter", "blind", "curtain", "shade", "awning", "window", "damper")

        /** Osłony okien działają od razu; brama i wszystko nieznane pyta o potwierdzenie. */
        fun isShade(entity: Entity) = entity.text("device_class") in SHADES

        private val STATELESS = setOf("button", "input_button", "scene", "script")

        /** Krótki opis stanu na kafelku. */
        fun describe(entity: Entity): String {
            if (entity.domain in STATELESS) return if (entity.state == "unavailable") NONE else ""
            if (!entity.available) return NONE
            return when (entity.domain) {
                "light" -> {
                    val percent = entity.number("brightness")?.let { Math.round(it / 2.55) }
                    if (entity.isOn) percent?.let { "$it%" } ?: "Włączone" else "Wyłączone"
                }
                "switch", "input_boolean" -> if (entity.isOn) "Włączone" else "Wyłączone"
                "lock" -> if (active(entity)) "Otwarte" else "Zamknięte"
                "cover" -> {
                    val position = entity.number("current_position")?.let { Math.round(it) }
                    when {
                        entity.state == "opening" -> "Otwiera się"
                        entity.state == "closing" -> "Zamyka się"
                        position != null && position in 1L..99L -> "Otwarte w $position%"
                        else -> if (active(entity)) "Otwarte" else "Zamknięte"
                    }
                }
                "camera" -> "Podgląd"
                "media_player" ->
                    entity.text("media_title") ?: if (entity.state == "playing") "Gra" else "Zatrzymany"
                "binary_sensor" -> when (entity.text("device_class")) {
                    "door", "window", "opening", "garage_door" -> if (entity.isOn) "Otwarte" else "Zamknięte"
                    "motion", "occupancy" -> if (entity.isOn) "Ruch" else "Brak ruchu"
                    else -> if (entity.isOn) "Tak" else "Nie"
                }
                else -> entity.reading() ?: Format.mode(entity.state)
            }
        }

        fun active(entity: Entity): Boolean = when (entity.domain) {
            "light", "switch", "input_boolean", "binary_sensor" -> entity.isOn
            "media_player" -> entity.state == "playing"
            "lock" -> entity.available && entity.state != "locked"
            "cover" -> entity.available && entity.state != "closed"
            else -> false
        }

        fun icon(domain: String): Int = when (domain) {
            "light" -> R.drawable.ic_bulb
            "switch", "input_boolean" -> R.drawable.ic_power
            "climate", "water_heater", "weather" -> R.drawable.ic_thermo
            "number", "input_number" -> R.drawable.ic_tune
            "media_player" -> R.drawable.ic_music
            "camera" -> R.drawable.ic_camera
            "lock", "cover" -> R.drawable.ic_door
            "sensor", "binary_sensor" -> R.drawable.ic_gauge
            else -> R.drawable.ic_play
        }
    }
}
