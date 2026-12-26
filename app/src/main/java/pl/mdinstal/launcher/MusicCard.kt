package pl.mdinstal.launcher

import android.content.Context
import android.content.res.ColorStateList
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Odtwarzacz Music Assistant na pulpicie. */
object MusicCard {
    fun create(context: Context, item: Item, app: App, fail: (String) -> Unit): Tile =
        if (item.w == 1) icon(context, item) else card(context, item, app, fail)

    private fun icon(context: Context, item: Item): Tile {
        val view = Ui.appIcon(context, label = item.page != Board.DOCK, wallpaper = true)
        view.findViewById<ImageView>(R.id.app_icon).apply {
            val inner = Ui.dp(context, 13)
            setPadding(inner, inner, inner, inner)
            setImageResource(R.drawable.ic_playlist)
            background = Ui.round(context, Ui.ACCENT, 27)
            imageTintList = ColorStateList.valueOf(Ui.ON_ACCENT)
        }
        view.findViewById<TextView>(R.id.app_label).text = "Muzyka"
        view.contentDescription = "Music Assistant"
        return Tile("", view) { _, _ -> }
    }

    private fun card(context: Context, item: Item, app: App, fail: (String) -> Unit): Tile {
        val tall = item.h > 1
        val wide = item.w > 2
        val cover = ImageView(context).apply {
            setBackgroundColor(Ui.FIELD)
            Art.round(this, if (tall) 18 else 12)
        }
        fun line(size: Float, color: Int) = Ui.text(context, "", size, color).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        val title = line(if (tall) 17f else 15f, Ui.TEXT)
        val artist = line(13f, Ui.MUTED)
        val speaker = line(12f, Ui.MUTED)
        fun send(service: String) = app.music.current?.let { app.music.send(service, it.id, fail = fail) } ?: Unit
        val play = Ui.iconButton(context, R.drawable.ic_play, "Odtwarzaj", accent = true) { send("media_play_pause") }
        val buttons = Ui.row(context).apply {
            if (tall && wide) addView(Ui.iconButton(context, R.drawable.ic_previous, "Poprzedni") { send("media_previous_track") })
            addView(play)
            if (wide) addView(Ui.iconButton(context, R.drawable.ic_next, "Następny") { send("media_next_track") })
        }
        val texts = Ui.column(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            if (tall) addView(speaker, Ui.wide(context))
            addView(title, Ui.wide(context, if (tall) 6 else 0))
            addView(artist, Ui.wide(context, 4))
            if (tall) addView(buttons, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = Ui.dp(context, 10)
                // Pierwszy przycisk ma własny odstęp z lewej
                marginStart = -Ui.dp(context, 6)
            })
        }
        val side = Ui.dp(context, if (tall) 14 else 10)
        val size = Ui.dp(context, if (tall) 104 else 48)
        val card = Ui.row(context).apply {
            setPadding(side, side, side, side)
            background = Ui.round(context, Ui.CARD, 24)
            if (wide || !tall) addView(cover, LinearLayout.LayoutParams(size, size).apply { marginEnd = side })
            addView(texts, Ui.stretch())
            if (!tall) addView(buttons)
        }
        val frame = FrameLayout(context).apply {
            val gap = Ui.dp(context, 5)
            setPadding(gap, gap, gap, gap)
            addView(card)
        }
        return Tile("", frame) { _, online ->
            val player = app.music.current
            val playing = player?.state == "playing"
            title.text = player?.text("media_title") ?: if (player == null) "Music Assistant" else "Nic nie gra"
            artist.text = when {
                !online -> "Brak połączenia"
                player == null -> "Dotknij, aby otworzyć"
                else -> player.text("media_artist") ?: if (tall) "" else player.name
            }
            artist.visibility = if (artist.text.isEmpty()) View.GONE else View.VISIBLE
            speaker.text = player?.name.orEmpty()
            play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            play.contentDescription = if (playing) "Pauza" else "Odtwarzaj"
            app.art.into(cover, player?.text("entity_picture"), size, R.drawable.ic_music)
            frame.contentDescription = "Muzyka: ${title.text}, ${artist.text}"
            frame.alpha = if (online) 1f else 0.6f
        }
    }
}
