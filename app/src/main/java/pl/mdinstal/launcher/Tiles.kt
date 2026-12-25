package pl.mdinstal.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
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
        if (item.w == 1) small(context, item) else card(context, item, history)

    private fun title(item: Item, entity: Entity?) =
        item.name.ifEmpty { entity?.name ?: item.key.substringAfter('.') }

    private fun state(entity: Entity?, online: Boolean) =
        entity?.let { EntityRows.describe(it) } ?: if (online) EntityRows.NONE else "Brak połączenia"

    /** Tło, które przy zmianie stanu płynnie przechodzi w nowy kolor. */
    private class Skin(context: Context, view: View, radius: Int) {
        private val shape = Ui.round(context, Look.NEUTRAL.background, radius)
        private var look: Look? = null
        private var color = Look.NEUTRAL.background

        init {
            view.background = shape
        }

        fun set(next: Look) {
            if (next == look) return
            val target = next.background
            if (look == null) {
                shape.setColor(target)
            } else {
                ValueAnimator.ofArgb(color, target).apply {
                    duration = 260
                    addUpdateListener { shape.setColor(it.animatedValue as Int) }
                    start()
                }
            }
            look = next
            color = target
        }
    }

    /** Wygląda jak ikona aplikacji. */
    private fun small(context: Context, item: Item): Tile {
        val view = Ui.appIcon(context, label = item.page != Board.DOCK, wallpaper = true)
        val image = view.findViewById<ImageView>(R.id.app_icon)
        val label = view.findViewById<TextView>(R.id.app_label)
        val inner = Ui.dp(context, 13)
        image.setPadding(inner, inner, inner, inner)
        val skin = Skin(context, image, 27)
        return Tile(item.key, view) { entity, online ->
            val look = Look.of(entity)
            skin.set(look)
            image.setImageResource(Look.icon(item.key, entity))
            image.imageTintList = ColorStateList.valueOf(look.text)
            label.text = title(item, entity)
            view.contentDescription = "${label.text}, ${state(entity, online)}"
            view.alpha = if (online && entity != null) 1f else 0.6f
        }
    }

    /** Kolorowa karta: niska układa się w poziomie, wysoka w pionie z dużą wartością. */
    private fun card(context: Context, item: Item, history: History): Tile {
        val tall = item.h > 1
        val image = ImageView(context).apply {
            val inner = Ui.dp(context, 8)
            setPadding(inner, inner, inner, inner)
        }
        val name = Ui.text(context, "", if (tall) 15f else 14f)
        val detail = Ui.text(context, "", if (tall) 24f else 13f)
        listOf(name, detail).forEach {
            it.maxLines = 1
            it.ellipsize = TextUtils.TruncateAt.END
            it.includeFontPadding = false
        }
        name.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val texts = Ui.column(context).apply {
            addView(name)
            addView(detail, Ui.wide(context, 3))
        }
        val chart = if (tall || item.w >= 3) ChartView(context, small = true) else null
        chart?.visibility = View.GONE
        val size = Ui.dp(context, 38)
        val card = if (tall) Ui.column(context) else Ui.row(context)
        val side = Ui.dp(context, if (tall) 14 else 10)
        card.setPadding(side, side, side, side)
        card.addView(image, LinearLayout.LayoutParams(size, size).apply { if (!tall) marginEnd = Ui.dp(context, 10) })
        if (tall) {
            // Wykres wypełnia środek, a bez niego to samo miejsce zostaje puste
            card.addView(FrameLayout(context).apply { chart?.let(::addView) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            card.addView(texts, Ui.wide(context, 4))
        } else {
            card.addView(texts, Ui.stretch())
            chart?.let { card.addView(it, LinearLayout.LayoutParams(Ui.dp(context, 104), Ui.dp(context, 40))) }
        }
        val skin = Skin(context, card, 24)
        val frame = FrameLayout(context).apply {
            val gap = Ui.dp(context, 5)
            setPadding(gap, gap, gap, gap)
            addView(card)
        }
        return Tile(item.key, frame) { entity, online ->
            val look = Look.of(entity)
            val text = state(entity, online)
            skin.set(look)
            image.setImageResource(Look.icon(item.key, entity))
            image.imageTintList = ColorStateList.valueOf(look.text)
            if (image.tag != look) {
                image.tag = look
                image.background = Ui.round(context, Themes.alpha(look.text, 0x22), 19)
            }
            name.text = title(item, entity)
            name.setTextColor(look.text)
            detail.text = text
            detail.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
            detail.setTextColor(if (tall) look.text else Themes.alpha(look.text, 0xCC))
            if (chart != null && entity != null && History.charted(entity)) {
                chart.visibility = View.VISIBLE
                history.spark(entity) { chart.set(it, look.text) }
            }
            frame.contentDescription = "${name.text}, $text"
            frame.alpha = if (online && entity != null) 1f else 0.6f
        }
    }

    /** Pokój z HA, otwierany jak folder. */
    fun room(context: Context, item: Item): View =
        Ui.appIcon(context, label = item.page != Board.DOCK, wallpaper = true).also { view ->
            val inner = Ui.dp(context, 13)
            view.findViewById<ImageView>(R.id.app_icon).apply {
                setImageResource(R.drawable.ic_room)
                setPadding(inner, inner, inner, inner)
                background = Ui.round(context, Ui.CARD, 27)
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
