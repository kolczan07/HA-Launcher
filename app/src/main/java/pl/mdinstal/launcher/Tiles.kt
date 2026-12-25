package pl.mdinstal.launcher

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView

/** Kafelek encji; [update] odświeża stan (encja, czy jest połączenie). */
class Tile(val id: String, val view: View, val update: (Entity?, Boolean) -> Unit)

object Tiles {
    fun create(context: Context, item: Item, history: History): Tile =
        if (item.w == 1) small(context, item) else wide(context, item, history)

    private fun icon(item: Item) = EntityRows.icon(item.key.substringBefore('.'))

    private fun title(item: Item, entity: Entity?) =
        item.name.ifEmpty { entity?.name ?: item.key.substringAfter('.') }

    /** Wygląda jak ikona aplikacji. */
    private fun small(context: Context, item: Item): Tile {
        val view = Ui.appIcon(context, label = item.page != Board.DOCK, wallpaper = true)
        val image = view.findViewById<ImageView>(R.id.app_icon)
        val label = view.findViewById<TextView>(R.id.app_label)
        image.setImageResource(icon(item))
        val inner = Ui.dp(context, 13)
        image.setPadding(inner, inner, inner, inner)
        return Tile(item.key, view) { entity, online ->
            paint(context, image, image, entity)
            label.text = title(item, entity)
            view.contentDescription = "${title(item, entity)}, ${entity?.let { EntityRows.describe(it) } ?: ""}"
            view.alpha = if (online && entity != null) 1f else 0.5f
        }
    }

    private fun wide(context: Context, item: Item, history: History): Tile {
        val image = ImageView(context)
        image.setImageResource(icon(item))
        val name = Ui.text(context, "", 14f)
        val detail = Ui.text(context, "", 12f, Ui.MUTED)
        listOf(name, detail).forEach {
            it.maxLines = 1
            it.ellipsize = TextUtils.TruncateAt.END
        }
        val texts = Ui.column(context).apply {
            addView(name)
            addView(detail)
        }
        val card = Ui.row(context).apply {
            setPadding(Ui.dp(context, 12), Ui.dp(context, 6), Ui.dp(context, 10), Ui.dp(context, 6))
            val size = Ui.dp(context, 24)
            addView(image, LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(context, 10) })
            addView(texts, Ui.stretch())
        }
        // Na szerokim kafelku mieści się jeszcze mały wykres
        val chart = if (item.w >= 3) ChartView(context, small = true) else null
        chart?.let {
            it.visibility = View.GONE
            card.addView(it, LinearLayout.LayoutParams(Ui.dp(context, 110), Ui.dp(context, 40)))
        }
        val frame = FrameLayout(context).apply {
            val gap = Ui.dp(context, 5)
            setPadding(gap, gap, gap, gap)
            addView(card)
        }
        return Tile(item.key, frame) { entity, online ->
            val active = paint(context, card, image, entity)
            val text = entity?.let { EntityRows.describe(it) }
                ?: if (online) EntityRows.NONE else "Brak połączenia"
            name.text = title(item, entity)
            name.setTextColor(if (active) Ui.ON_ACCENT else Ui.TEXT)
            detail.text = text
            detail.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
            detail.setTextColor(if (active) Ui.ON_ACCENT else Ui.MUTED)
            if (chart != null && entity != null && History.charted(entity)) {
                chart.visibility = View.VISIBLE
                history.spark(entity) { chart.set(it) }
            }
            frame.contentDescription = "${name.text}, $text"
            frame.alpha = if (online && entity != null) 1f else 0.5f
        }
    }

    private fun paint(context: Context, card: View, image: ImageView, entity: Entity?): Boolean {
        val active = entity != null && EntityRows.active(entity)
        if (card.tag != active) {
            card.tag = active
            card.background = Ui.round(context, if (active) Ui.ACCENT else Ui.CARD, 16)
            image.imageTintList = ColorStateList.valueOf(if (active) Ui.ON_ACCENT else Ui.TEXT)
        }
        return active
    }

    /** Pokój z HA, otwierany jak folder. */
    fun room(context: Context, item: Item): View =
        Ui.appIcon(context, label = item.page != Board.DOCK, wallpaper = true).also { view ->
            val inner = Ui.dp(context, 13)
            view.findViewById<ImageView>(R.id.app_icon).apply {
                setImageResource(R.drawable.ic_room)
                setPadding(inner, inner, inner, inner)
                background = Ui.round(context, Ui.CARD, 16)
                imageTintList = ColorStateList.valueOf(Ui.TEXT)
            }
            view.findViewById<TextView>(R.id.app_label).text = item.name
            view.contentDescription = "Pokój ${item.name}"
        }

    fun clock(context: Context): View = Ui.column(context).apply {
        gravity = Gravity.CENTER
        fun line(format: String, size: Float) = TextClock(context).apply {
            format24Hour = format
            format12Hour = format
            textSize = size
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            setTextColor(Color.WHITE)
            setShadowLayer(10f, 0f, 2f, Color.BLACK)
        }
        addView(line("HH:mm", 50f), Ui.wide(context))
        addView(line("EEEE, d MMMM", 15f), Ui.wide(context))
    }
}

/** Ikona folderu: do czterech pomniejszonych ikon aplikacji. */
class FolderIcon(private val icons: List<Drawable>) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.CARD }

    override fun draw(canvas: Canvas) {
        val size = bounds.width()
        val radius = size * 0.28f
        canvas.drawRoundRect(
            bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(),
            radius, radius, paint,
        )
        val gap = size / 9
        val one = (size - 3 * gap) / 2
        icons.take(4).forEachIndexed { index, icon ->
            val left = bounds.left + gap + (index % 2) * (one + gap)
            val top = bounds.top + gap + (index / 2) * (one + gap)
            // Ta sama ikona może być jednocześnie widoczna na liście aplikacji
            val before = icon.copyBounds()
            icon.setBounds(left, top, left + one, top + one)
            icon.draw(canvas)
            icon.bounds = before
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
