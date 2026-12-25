package pl.mdinstal.launcher

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextClock

/** Pulpit: zegar, ikony i dok. Działa bez połączenia z Home Assistant. */
class HomePage(
    context: Context,
    private val app: App,
    private val open: (AppItem) -> Unit,
    private val menu: (View, AppItem) -> Unit,
) : LinearLayout(context) {
    var onDrawer: () -> Unit = {}
    private val icons = Ui.column(context)
    private val dock = Ui.row(context)

    init {
        orientation = VERTICAL
        addView(clock("HH:mm", 64f), Ui.wide(context, 28))
        addView(clock("EEEE, d MMMM", 17f), Ui.wide(context))
        addView(View(context), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(icons, Ui.wide(context))
        addView(
            Ui.text(context, "︿", 16f).apply {
                gravity = Gravity.CENTER
                minHeight = Ui.dp(context, 40)
                contentDescription = "Wszystkie aplikacje"
                setOnClickListener { onDrawer() }
            },
            Ui.wide(context),
        )
        dock.background = Ui.round(context, Ui.CARD, 26)
        dock.setPadding(Ui.dp(context, 6), Ui.dp(context, 4), Ui.dp(context, 6), Ui.dp(context, 4))
        addView(dock, Ui.wide(context).apply { bottomMargin = Ui.dp(context, 12) })
    }

    private fun clock(format: String, size: Float) = TextClock(context).apply {
        format24Hour = format
        format12Hour = format
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setShadowLayer(10f, 0f, 2f, Color.BLACK)
    }

    fun refresh() {
        icons.removeAllViews()
        // Odinstalowane pomijamy, ale zostają zapisane: mogą wrócić po aktualizacji
        app.prefs.home.mapNotNull { app.apps[it] }.chunked(COLUMNS).forEach { line ->
            val row = Ui.row(context)
            line.forEach { row.addView(icon(it, label = true), Ui.stretch()) }
            repeat(COLUMNS - line.size) { row.addView(View(context), Ui.stretch()) }
            icons.addView(row, Ui.wide(context))
        }
        dock.removeAllViews()
        val docked = app.prefs.dock.mapNotNull { app.apps[it] }
        docked.forEach { dock.addView(icon(it, label = false), Ui.stretch()) }
        dock.visibility = if (docked.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun icon(item: AppItem, label: Boolean): View = Ui.appIcon(context, label).also { view ->
        Ui.bind(view, item)
        view.setOnClickListener { open(item) }
        view.setOnLongClickListener {
            menu(view, item)
            true
        }
    }

    private companion object {
        const val COLUMNS = 4
    }
}
