package pl.mdinstal.launcher

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** Panel domu: wybrane encje z Home Assistanta, pogrupowane w sekcje. */
class PanelPage(
    context: Context,
    private val app: App,
    private val settings: () -> Unit,
    private val camera: (Entity) -> Unit,
) : LinearLayout(context) {
    private val status = Ui.text(context, "", 13f, Ui.MUTED)
    private val content = Ui.column(context)
    private val rows = ArrayList<Row>()
    private var built: List<List<String>>? = null

    /** Jeden wiersz; [update] nanosi nowy stan bez budowania widoków od nowa. */
    private class Row(val id: String, val view: View, val update: (Entity?) -> Unit)

    init {
        orientation = VERTICAL
        val header = Ui.row(context)
        val titles = Ui.column(context)
        titles.addView(Ui.text(context, "Dom", 28f))
        titles.addView(status)
        header.addView(titles, Ui.stretch())
        header.addView(Ui.button(context, "⚙") { settings() }.apply { contentDescription = "Ustawienia" })
        addView(header, Ui.wide(context, 16))
        content.setPadding(0, 0, 0, Ui.dp(context, 24))
        addView(
            ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(content)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f),
        )
    }

    fun refresh() {
        val online = app.ha.status == HaClient.Status.ONLINE
        status.text = when {
            !app.prefs.configured -> "Nie skonfigurowano Home Assistant"
            online -> "Połączono"
            app.ha.status == HaClient.Status.AUTH_FAILED -> "Token odrzucony, sprawdź ustawienia"
            app.ha.status == HaClient.Status.CONNECTING -> "Łączenie…"
            else -> "Brak połączenia, stany mogą być nieaktualne"
        }
        val wanted = Group.entries.map { app.prefs.selection(it) }
        if (wanted != built) build(wanted)
        content.alpha = if (online || rows.isEmpty()) 1f else 0.5f
        rows.forEach { it.update(app.entities[it.id]) }
    }

    private fun build(wanted: List<List<String>>) {
        built = wanted
        rows.clear()
        content.removeAllViews()
        Group.entries.zip(wanted).filter { it.second.isNotEmpty() }.forEach { (group, ids) ->
            content.addView(Ui.text(context, group.title, 15f, Ui.MUTED), Ui.wide(context, 18))
            ids.forEach { id ->
                val row = create(group, id)
                rows += row
                content.addView(row.view, Ui.wide(context, 8))
            }
        }
        if (rows.isEmpty()) {
            content.addView(
                Ui.text(context, "Wybierz w ustawieniach, co ma się tu pokazywać.", 16f, Ui.MUTED),
                Ui.wide(context, 32),
            )
            content.addView(Ui.button(context, "Otwórz ustawienia", accent = true) { settings() }, Ui.wide(context, 16))
        }
    }

    private fun create(group: Group, id: String): Row {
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
            group == Group.DOOR -> door(id, line, detail)
            domain == "media_player" -> player(id, line, detail)
            domain == "light" || domain == "switch" || domain == "input_boolean" -> toggle(id, card, line, detail)
            domain == "sensor" -> { entity -> detail.text = entity?.reading() ?: NONE }
            else -> target(id, line, detail)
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
            button.isEnabled = entity?.available == true || (domain == "button" && entity?.state == "unknown")
            button.alpha = if (button.isEnabled) 1f else 0.4f
            detail.text = when {
                entity == null || !button.isEnabled -> NONE
                domain == "lock" -> if (entity.state == "locked") "Zamknięte" else "Otwarte"
                domain == "cover" -> if (entity.state == "closed") "Zamknięta" else "Otwarta"
                else -> ""
            }
        }
    }

    private fun confirm(entity: Entity) {
        val (service, action) = when (entity.domain) {
            "lock" -> if (entity.state == "locked") "unlock" to "Otworzyć" else "lock" to "Zamknąć"
            "cover" -> if (entity.state == "closed") "open_cover" to "Otworzyć" else "close_cover" to "Zamknąć"
            "button", "input_button" -> "press" to "Uruchomić"
            else -> "turn_on" to "Uruchomić"
        }
        AlertDialog.Builder(context)
            .setTitle("$action: ${entity.name}?")
            .setPositiveButton("Tak") { _, _ -> app.entities.service(entity.domain, service, entity.id) }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private companion object {
        const val NONE = "Niedostępne"
    }
}
