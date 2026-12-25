package pl.mdinstal.launcher

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** Rozszerzone sterowanie w oknie kafelka: kolory światła i wykres. */
class EntityExtras(private val context: Context, private val app: App) {
    /** null, gdy dla tej encji nie ma nic więcej. */
    fun create(entity: Entity): EntityRows.Row? = when {
        entity.domain == "light" -> light(entity)
        History.charted(entity) -> chart(entity)
        else -> null
    }

    private fun light(entity: Entity): EntityRows.Row? {
        val modes = entity.list("supported_color_modes")
        val white = "color_temp" in modes
        val color = modes.any { it in COLOR_MODES }
        if (!white && !color) return null
        val column = Ui.column(context)
        fun send(key: String, value: Any) =
            app.entities.service("light", "turn_on", entity.id, JSONObject().put(key, value))
        var update: (Entity?) -> Unit = {}
        if (white) {
            val low = entity.number("min_color_temp_kelvin")?.toInt() ?: 2200
            val high = (entity.number("max_color_temp_kelvin")?.toInt() ?: 6500).coerceAtLeast(low + 1)
            val title = Ui.text(context, "Barwa bieli", 13f, Ui.MUTED)
            var dragging = false
            val bar = SeekBar(context).apply {
                min = low
                max = high
                contentDescription = "Barwa bieli"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                        title.text = "Barwa bieli: ${value / 100 * 100} K"
                    }

                    override fun onStartTrackingTouch(bar: SeekBar) {
                        dragging = true
                    }

                    override fun onStopTrackingTouch(bar: SeekBar) {
                        dragging = false
                        send("color_temp_kelvin", bar.progress)
                    }
                })
            }
            column.addView(title, Ui.wide(context, 14))
            column.addView(bar, Ui.wide(context, 0, Ui.dp(context, 44)))
            update = { now ->
                val kelvin = now?.number("color_temp_kelvin")
                if (!dragging && kelvin != null) bar.progress = kelvin.toInt()
            }
        }
        if (color) {
            column.addView(Ui.text(context, "Kolor", 13f, Ui.MUTED), Ui.wide(context, 10))
            val row = Ui.row(context)
            COLORS.forEach { (name, value) ->
                val size = Ui.dp(context, 44)
                val gap = Ui.dp(context, 5)
                row.addView(View(context).apply {
                    background = Ui.pressable(context, value, 22)
                    contentDescription = name
                    setOnClickListener {
                        send("rgb_color", JSONArray(listOf(value shr 16 and 255, value shr 8 and 255, value and 255)))
                    }
                }, LinearLayout.LayoutParams(size, size).apply { setMargins(0, gap, gap * 2, gap) })
            }
            column.addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(row)
            }, Ui.wide(context))
        }
        return EntityRows.Row(entity.id, column, update)
    }

    private fun chart(entity: Entity): EntityRows.Row {
        val column = Ui.column(context)
        val unit = if (entity.isThermostat) "°C" else entity.unit
        val chart = ChartView(context, small = false, unit = unit)
        val note = Ui.text(context, "", 13f, Ui.MUTED).apply { gravity = Gravity.CENTER }
        val buttons = Ui.row(context)
        var wanted = 0
        fun show(hours: Int) {
            wanted = hours
            note.text = "Pobieram historię…"
            chart.set(emptyList())
            buttons.removeAllViews()
            listOf(24 to "24 h", 168 to "7 dni").forEach { (value, label) ->
                buttons.addView(
                    Ui.button(context, label, accent = value == hours) { show(value) },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginEnd = Ui.dp(context, 6) },
                )
            }
            app.history.load(entity, hours) { points ->
                // Mógł zostać wybrany już inny zakres
                if (wanted != hours) return@load
                note.text = when {
                    points == null -> "Nie udało się pobrać historii"
                    points.size < 2 -> "Brak danych z tego okresu"
                    else -> ""
                }
                chart.set(points.orEmpty())
            }
        }
        column.addView(chart, Ui.wide(context, 12, Ui.dp(context, 170)))
        column.addView(note, Ui.wide(context, 4))
        column.addView(buttons, Ui.wide(context, 4))
        show(24)
        return EntityRows.Row(entity.id, column) {}
    }

    private companion object {
        val COLOR_MODES = setOf("hs", "rgb", "xy", "rgbw", "rgbww")
        val COLORS = listOf(
            "Ciepły" to 0xFFFFC58F.toInt(), "Czerwony" to 0xFFFF3B30.toInt(), "Pomarańczowy" to 0xFFFF8A00.toInt(),
            "Żółty" to 0xFFFFD60A.toInt(), "Zielony" to 0xFF34C759.toInt(), "Turkusowy" to 0xFF30D5C8.toInt(),
            "Niebieski" to 0xFF2F6BFF.toInt(), "Fioletowy" to 0xFF9B4DFF.toInt(), "Różowy" to 0xFFFF4FA3.toInt(),
        )
    }
}
