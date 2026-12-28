package pl.mdinstal.launcher

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * Zegar z pogodą. Niski leży wprost na tapecie, od dwóch pól wysokości jest kartą
 * z prognozą. Zegar działa także bez połączenia z domem.
 */
object ClockCard {
    private val POLISH = Locale("pl")

    /** Jak na Pixelu: data i pogoda wprost na tapecie, a nad nimi zegar, gdy jest na niego miejsce. */
    private fun glance(context: Context, item: Item, openWeather: () -> Unit): Tile {
        fun shadow(view: TextView, size: Float) = view.apply {
            textSize = size
            setTextColor(Color.WHITE)
            includeFontPadding = false
            maxLines = 1
            setShadowLayer(12f, 0f, 2f, 0x99000000.toInt())
        }
        fun clock(format: String, size: Float) = shadow(TextClock(context).apply {
            format24Hour = format
            format12Hour = format
        }, size)
        val icon = ImageView(context).apply { imageTintList = ColorStateList.valueOf(Color.WHITE) }
        val now = shadow(TextView(context), 17f)
        val sky = Ui.row(context).apply {
            val size = Ui.dp(context, 24)
            addView(icon, LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(context, 8) })
            addView(now)
            minimumHeight = Ui.dp(context, 40)
            visibility = View.GONE
            setOnClickListener { openWeather() }
        }
        val content = Ui.column(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 14), 0, Ui.dp(context, 14), 0)
            if (item.h > 1) addView(clock("HH:mm", if (item.w > 2) 68f else 46f).apply {
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            }, Ui.wide(context))
            addView(clock(if (item.w > 2) "EEEE, d MMMM" else "EEE, d MMM", if (item.w > 2) 23f else 18f), Ui.wide(context, 4))
            addView(sky, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        return Tile(item.key, FrameLayout(context).apply { addView(content) }) { entity, _ ->
            val ready = entity != null && entity.available
            sky.visibility = if (ready) View.VISIBLE else View.GONE
            if (entity != null && ready) {
                icon.setImageResource(Weather.icon(entity.state))
                now.text = listOf(Weather.degrees(entity.number("temperature")), Weather.title(entity.state))
                    .take(if (item.w > 2) 2 else 1).joinToString("  ")
                sky.contentDescription = "Pogoda: ${now.text}"
            }
        }
    }

    fun create(context: Context, item: Item, weather: Weather, openWeather: () -> Unit): Tile {
        if (Ui.pixel) return glance(context, item, openWeather)
        val card = item.h > 1
        // Pod kartą jest zawsze ciemne niebo, niezależnie od motywu
        val ink = Color.WHITE
        val soft = if (card) 0xD9FFFFFF.toInt() else Color.WHITE
        val scene = if (card) WeatherScene(context).apply { set("") } else null
        fun shadow(view: TextView) = view.apply {
            includeFontPadding = false
            maxLines = 1
            if (!card) setShadowLayer(10f, 0f, 2f, Color.BLACK)
        }
        fun line(format: String, size: Float, color: Int) = shadow(TextClock(context).apply {
            format24Hour = format
            format12Hour = format
            textSize = size
            setTextColor(color)
        })
        val time = Ui.column(context).apply {
            addView(line("HH:mm", if (item.w > 2) 48f else 38f, ink).apply {
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            })
            addView(line(if (item.w > 2) "EEEE, d MMMM" else "EEE, d MMM", 14f, soft), Ui.wide(context, 3))
        }

        val icon = ImageView(context).apply { imageTintList = ColorStateList.valueOf(ink) }
        val degrees = shadow(Ui.text(context, "", 26f, ink))
        val condition = shadow(Ui.text(context, "", 13f, soft)).apply {
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = Ui.dp(context, 130)
        }
        val now = Ui.column(context).apply {
            gravity = Gravity.END
            addView(Ui.row(context).apply {
                val size = Ui.dp(context, 32)
                addView(icon, LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(context, 6) })
                addView(degrees)
            })
            addView(condition)
            visibility = View.GONE
            setOnClickListener { openWeather() }
        }
        val days = Ui.row(context)

        val content = Ui.column(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            val side = Ui.dp(context, if (card) 16 else 8)
            setPadding(side, side / 2, side, side / 2)
            addView(Ui.row(context).apply {
                addView(time, Ui.stretch())
                if (item.w > 2) addView(now)
            }, Ui.wide(context))
            if (card && item.w > 2) addView(days, Ui.wide(context, 12))
            if (card && item.w == 2) addView(now, Ui.wide(context, 10))
        }
        val frame = FrameLayout(context).apply {
            val gap = Ui.dp(context, 5)
            setPadding(gap, gap, gap, gap)
            addView(if (scene == null) content else framed(context, scene, content))
        }
        var shown: List<Day>? = null
        return Tile(item.key, frame) { entity, _ ->
            val ready = entity != null && entity.available
            now.visibility = if (ready) View.VISIBLE else View.GONE
            days.visibility = now.visibility
            if (entity != null && ready) {
                scene?.set(entity.state)
                icon.setImageResource(Weather.icon(entity.state))
                degrees.text = Weather.degrees(entity.number("temperature"))
                condition.text = Weather.title(entity.state)
                now.contentDescription = "Pogoda: ${condition.text}, ${degrees.text}"
                if (card && item.w > 2) weather.daily(entity) { list ->
                    if (list !== shown) {
                        shown = list
                        days.removeAllViews()
                        upcoming(list).take(item.w + 1).forEach { days.addView(day(context, it), Ui.stretch()) }
                    }
                }
            }
        }
    }

    /** Scena i treść przycięte do zaokrąglonej karty. */
    private fun framed(context: Context, scene: View, content: View) = FrameLayout(context).apply {
        background = Ui.round(context, 0xFF24345E.toInt(), 24)
        clipToOutline = true
        addView(scene, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        addView(content)
    }

    private fun upcoming(days: List<Day>): List<Day> {
        val today = LocalDate.now()
        return days.filter { !it.date.isBefore(today) }
    }

    private fun name(day: Day, full: Boolean): String {
        val today = LocalDate.now()
        return when (day.date) {
            today -> "Dziś"
            today.plusDays(1) -> "Jutro"
            else -> day.date.dayOfWeek.getDisplayName(if (full) TextStyle.FULL else TextStyle.SHORT, POLISH)
        }.replaceFirstChar { it.uppercase() }
    }

    private fun picture(context: Context, condition: String, color: Int) = ImageView(context).apply {
        setImageResource(Weather.icon(condition))
        imageTintList = ColorStateList.valueOf(color)
    }

    private fun day(context: Context, day: Day): View = Ui.column(context).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        val size = Ui.dp(context, 24)
        addView(Ui.text(context, name(day, full = false), 12f, 0xD9FFFFFF.toInt()).apply { gravity = Gravity.CENTER })
        addView(picture(context, day.condition, Color.WHITE), LinearLayout.LayoutParams(size, size).apply {
            topMargin = Ui.dp(context, 3)
            bottomMargin = Ui.dp(context, 3)
        })
        addView(Ui.text(context, "${Weather.degrees(day.high)} / ${Weather.degrees(day.low)}", 12f, Color.WHITE).apply {
            gravity = Gravity.CENTER
        })
        contentDescription = "${name(day, full = true)}: ${Weather.title(day.condition)}, " +
            "od ${Weather.degrees(day.low)} do ${Weather.degrees(day.high)}"
    }

    /** Pełna prognoza w panelu od dołu. */
    fun forecast(context: Context, entity: Entity, weather: Weather): View {
        val column = Ui.column(context)
        val details = listOfNotNull(
            entity.number("humidity")?.let { "wilgotność ${Math.round(it)}%" },
            entity.number("wind_speed")?.let { "wiatr ${Format.value(it, entity.text("wind_speed_unit") ?: "km/h")}" },
            entity.number("pressure")?.let { "ciśnienie ${Math.round(it)} ${entity.text("pressure_unit") ?: "hPa"}" },
        ).joinToString(", ").replaceFirstChar { it.uppercase() }
        val now = Ui.column(context).apply {
            gravity = Gravity.BOTTOM
            val side = Ui.dp(context, 18)
            setPadding(side, side, side, side)
            addView(Ui.text(context, Weather.degrees(entity.number("temperature")), 46f, Color.WHITE).apply {
                includeFontPadding = false
            })
            addView(Ui.text(context, Weather.title(entity.state), 18f, Color.WHITE))
            if (details.isNotEmpty()) addView(Ui.text(context, details, 13f, 0xD9FFFFFF.toInt()), Ui.wide(context, 2))
        }
        val scene = WeatherScene(context).apply { set(entity.state) }
        column.addView(framed(context, scene, now), Ui.wide(context, 0, Ui.dp(context, 170)))
        val list = Ui.column(context)
        list.addView(Ui.text(context, "Brak prognozy dziennej dla tej encji.", 14f, Ui.MUTED))
        column.addView(list, Ui.wide(context, 14))
        weather.daily(entity) { days ->
            val next = upcoming(days)
            if (next.isEmpty()) return@daily
            list.removeAllViews()
            next.forEach { day ->
                list.addView(Ui.row(context).apply {
                    minimumHeight = Ui.dp(context, 48)
                    val size = Ui.dp(context, 26)
                    addView(Ui.text(context, name(day, full = true), 16f), Ui.stretch())
                    addView(picture(context, day.condition, Ui.ACCENT), LinearLayout.LayoutParams(size, size))
                    addView(Ui.text(context, "${Weather.degrees(day.high)} / ${Weather.degrees(day.low)}", 16f).apply {
                        gravity = Gravity.END
                        minWidth = Ui.dp(context, 96)
                    })
                }, Ui.wide(context))
            }
        }
        return column
    }
}
