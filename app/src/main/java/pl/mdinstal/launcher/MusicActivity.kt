package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Ekran Music Assistant: teraz gra, kolejka, biblioteka i szukanie. */
class MusicActivity : Activity() {
    private val app get() = application as App
    private val music get() = app.music
    private val main = Handler(Looper.getMainLooper())

    private lateinit var backdrop: ImageView
    private lateinit var speaker: TextView
    private lateinit var tabs: Tabs
    private lateinit var pager: Pager
    private lateinit var message: TextView

    private lateinit var cover: ImageView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var seek: SeekBar
    private lateinit var passed: TextView
    private lateinit var length: TextView
    private lateinit var play: ImageView
    private lateinit var shuffle: ImageView
    private lateinit var repeat: ImageView
    private lateinit var volume: LevelSlider
    private var seeking = false

    private lateinit var queue: Rows
    private lateinit var queueNote: TextView
    private var queueOf = ""

    private lateinit var library: GridView
    private lateinit var libraryNote: TextView
    private lateinit var kinds: Tabs
    private lateinit var favorites: TextView
    private var kind = 0
    private var favorite = false
    private var shelf: Shelf? = null
    private var loading = false
    private var complete = false
    private var request = 0

    private lateinit var found: Rows
    private lateinit var search: EditText
    private lateinit var searchNote: TextView
    private var searched = 0
    private val find = Runnable { runSearch() }

    private val onStatus = HaClient.Listener { status ->
        when (status) {
            HaClient.Status.ONLINE -> connect()
            HaClient.Status.AUTH_FAILED -> note("Token odrzucony, sprawdź ustawienia")
            HaClient.Status.OFFLINE -> note("Brak połączenia z Home Assistant, próbuję dalej…")
            else -> Unit
        }
    }
    private val onEntities = Entities.Listener { update() }
    private val tick = object : Runnable {
        override fun run() {
            showTime()
            main.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.style(this, home = false)
        super.onCreate(savedInstanceState)
        backdrop = ImageView(this)
        val blurred = Build.VERSION.SDK_INT >= 31
        if (blurred) {
            val radius = Ui.dp(this, 40).toFloat()
            backdrop.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        }
        val shade = View(this).apply { setBackgroundColor(Themes.alpha(Ui.SHEET, if (blurred) 0xB4 else 0xE6)) }

        speaker = Ui.button(this, "Głośnik") { pickSpeaker() }.apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            compoundDrawablePadding = Ui.dp(context, 10)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_speaker, 0, R.drawable.ic_down, 0)
            compoundDrawableTintList = ColorStateList.valueOf(Ui.TEXT)
        }
        tabs = Tabs(this, listOf("Teraz", "Kolejka", "Biblioteka", "Szukaj")) { open(it) }
        pager = Pager(this).apply {
            addView(nowPage())
            addView(queuePage())
            addView(libraryPage())
            addView(searchPage())
            onPage = ::turned
        }
        message = Ui.text(this, "Łączę z Home Assistant…", 17f, Ui.MUTED).apply { gravity = Gravity.CENTER }
        val column = Ui.column(this).apply {
            addView(speaker, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = Ui.dp(context, 12)
                gravity = Gravity.CENTER_HORIZONTAL
            })
            addView(tabs, Ui.wide(context, 12))
            addView(FrameLayout(context).apply {
                addView(pager)
                addView(message)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        SettingsActivity.insets(this, column)
        setContentView(FrameLayout(this).apply {
            addView(backdrop)
            addView(shade)
            addView(column)
        })
        tabs.mark(0)
        if (music.ready) note(null) else note("Łączę z Home Assistant…")
    }

    override fun onStart() {
        super.onStart()
        app.ha.addListener(onStatus)
        app.entities.addListener(onEntities)
        app.hold()
        when {
            !app.prefs.configured -> note("Najpierw podaj adres i token w ustawieniach launchera")
            app.ha.status == HaClient.Status.ONLINE -> connect()
        }
        // Usługa sama się wyłącza po dłuższej ciszy
        if (app.prefs.phonePlayer && PhoneSpeaker.status == PhoneSpeaker.Status.OFF) PhoneSpeaker.start(this)
        update()
        main.post(tick)
    }

    override fun onStop() {
        main.removeCallbacks(tick)
        app.ha.removeListener(onStatus)
        app.entities.removeListener(onEntities)
        app.release()
        super.onStop()
    }

    private fun connect() = music.load { error ->
        if (isDestroyed) return@load
        note(error)
        if (error != null) return@load
        update()
        if (shelf?.items.isNullOrEmpty()) loadShelf(reset = true)
        loadQueue()
    }

    /** Komunikat zamiast treści; null pokazuje treść. */
    private fun note(text: String?) {
        message.text = text
        message.visibility = if (text == null) View.GONE else View.VISIBLE
        pager.visibility = if (text == null) View.VISIBLE else View.INVISIBLE
    }

    private fun open(page: Int) {
        pager.show(page)
        turned(page)
    }

    private fun turned(page: Int) {
        tabs.mark(page)
        if (page == QUEUE) loadQueue()
        if (page != SEARCH) {
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(pager.windowToken, 0)
            search.clearFocus()
        }
    }

    private fun fail(error: String) = toast("Nie udało się: $error")

    private fun send(service: String, data: JSONObject = JSONObject()) {
        music.current?.let { music.send(service, it.id, data, fail = ::fail) }
    }

    // Teraz gra

    /** Kwadrat wpisany w wolne miejsce. */
    private class Square(context: Context) : ImageView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val side = minOf(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
            setMeasuredDimension(side, side)
        }
    }

    /** Suwak ma pierwszeństwo przed zmianą strony. */
    @SuppressLint("ClickableViewAccessibility")
    private fun guard(slider: View) = slider.setOnTouchListener { view, event ->
        if (event.actionMasked == MotionEvent.ACTION_DOWN) view.parent.requestDisallowInterceptTouchEvent(true)
        false
    }

    private fun nowPage(): View = Ui.column(this).apply {
        val gap = Ui.dp(context, 8)
        setPadding(gap, Ui.dp(context, 16), gap, Ui.dp(context, 16))
        cover = Square(context).apply {
            setBackgroundColor(Ui.FIELD)
            Art.round(this, 28)
        }
        addView(FrameLayout(context).apply {
            addView(cover, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER
            ))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        title = Ui.text(context, "", 23f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            // Długi tytuł przewija się w miejscu
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSelected = true
        }
        artist = Ui.text(context, "", 16f, Ui.MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        addView(title, Ui.wide(context, 18))
        addView(artist, Ui.wide(context, 2))

        seek = SeekBar(context).apply {
            progressTintList = ColorStateList.valueOf(Ui.ACCENT)
            thumbTintList = ColorStateList.valueOf(Ui.ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(Ui.MUTED)
            contentDescription = "Pozycja w utworze"
            setPadding(Ui.dp(context, 8), paddingTop, Ui.dp(context, 8), paddingBottom)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) passed.text = Music.clock(value)
                }

                override fun onStartTrackingTouch(bar: SeekBar) {
                    seeking = true
                }

                override fun onStopTrackingTouch(bar: SeekBar) {
                    send("media_seek", JSONObject().put("seek_position", bar.progress))
                    // Chwila na potwierdzenie z HA, żeby suwak nie skoczył z powrotem
                    main.postDelayed({ seeking = false }, 1500)
                }
            })
        }
        guard(seek)
        addView(seek, Ui.wide(context, 10, Ui.dp(context, 40)))
        passed = Ui.text(context, "", 13f, Ui.MUTED)
        length = Ui.text(context, "", 13f, Ui.MUTED)
        addView(Ui.row(context).apply {
            setPadding(gap, 0, gap, 0)
            addView(passed, Ui.stretch())
            addView(length)
        }, Ui.wide(context))

        shuffle = control(R.drawable.ic_shuffle, "Losowo", 48) {
            val on = music.current?.attributes?.optBoolean("shuffle") == true
            send("shuffle_set", JSONObject().put("shuffle", !on))
        }
        repeat = control(R.drawable.ic_repeat, "Powtarzanie", 48) {
            val next = when (music.current?.text("repeat")) {
                "all" -> "one"
                "one" -> "off"
                else -> "all"
            }
            send("repeat_set", JSONObject().put("repeat", next))
        }
        play = control(R.drawable.ic_play, "Odtwarzaj", 76) { send("media_play_pause") }.apply {
            background = Ui.pressable(context, Ui.ACCENT, 38)
            imageTintList = ColorStateList.valueOf(Ui.ON_ACCENT)
        }
        addView(Ui.row(context).apply {
            listOf(
                shuffle, control(R.drawable.ic_previous, "Poprzedni", 60) { send("media_previous_track") }, play,
                control(R.drawable.ic_next, "Następny", 60) { send("media_next_track") }, repeat,
            ).forEachIndexed { index, button ->
                if (index > 0) addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                addView(button)
            }
        }, Ui.wide(context, 8))

        volume = LevelSlider(context, R.drawable.ic_volume, "Głośność", 0, 100) {
            send("volume_set", JSONObject().put("volume_level", it / 100.0))
        }
        guard(volume)
        addView(volume, Ui.wide(context, 18, Ui.dp(context, 52)))
        addView(Ui.row(context).apply {
            addView(Ui.button(context, "Przenieś") { transfer() }, Ui.stretch())
            addView(Ui.button(context, "Grupuj") { group() }, Ui.stretch().apply { marginStart = Ui.dp(context, 10) })
        }, Ui.wide(context, 12))
    }

    private fun control(icon: Int, label: String, size: Int, click: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(Ui.TEXT)
        val inner = Ui.dp(context, size / 4)
        setPadding(inner, inner, inner, inner)
        background = Ui.pressable(context, 0, size / 2)
        contentDescription = label
        layoutParams = LinearLayout.LayoutParams(Ui.dp(context, size), Ui.dp(context, size))
        Ui.press(this)
        setOnClickListener { click() }
    }

    private fun update() {
        val player = music.current
        speaker.text = player?.name ?: "Brak głośników"
        title.setTextOnce(player?.text("media_title") ?: "Nic nie gra")
        artist.setTextOnce(
            listOfNotNull(player?.text("media_artist"), player?.text("media_album_name")).joinToString(" · ")
        )
        val picture = player?.text("entity_picture")
        app.art.into(cover, picture, Ui.dp(this, 320), R.drawable.ic_music)
        // Mała kopia wystarcza pod rozmycie
        app.art.into(backdrop, picture, 160, 0)
        val playing = player?.state == "playing"
        play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = if (playing) "Pauza" else "Odtwarzaj"
        val mixed = player?.attributes?.optBoolean("shuffle") == true
        shuffle.imageTintList = ColorStateList.valueOf(if (mixed) Ui.ACCENT else Ui.TEXT)
        shuffle.contentDescription = if (mixed) "Losowo, włączone" else "Losowo, wyłączone"
        val loop = player?.text("repeat") ?: "off"
        repeat.setImageResource(if (loop == "one") R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        repeat.imageTintList = ColorStateList.valueOf(if (loop == "off") Ui.TEXT else Ui.ACCENT)
        repeat.contentDescription = when (loop) {
            "one" -> "Powtarzanie jednego utworu"
            "all" -> "Powtarzanie całości"
            else -> "Powtarzanie wyłączone"
        }
        player?.number("volume_level")?.let { volume.set((it * 100).roundToInt()) }
        showTime()
        // Następny utwór przesuwa kolejkę
        val now = "${player?.id} ${player?.text("media_content_id")} ${player?.text("media_title")}"
        if (now != queueOf && pager.page == QUEUE) loadQueue()
    }

    /** Ten sam tekst ustawiony ponownie zaczynałby przewijanie od nowa. */
    private fun TextView.setTextOnce(value: String) {
        if (text.toString() != value) text = value
    }

    private fun showTime() {
        val player = music.current
        val total = player?.number("media_duration")?.toInt() ?: 0
        seek.isEnabled = total > 0
        length.text = if (total > 0) Music.clock(total) else ""
        if (seeking) return
        val now = player?.let { Music.position(it, System.currentTimeMillis()) } ?: 0
        seek.max = total.coerceAtLeast(1)
        seek.progress = if (total > 0) now else 0
        passed.text = if (total > 0) Music.clock(now) else if (player?.state == "playing") "Na żywo" else ""
    }

    // Głośniki

    private fun pickSpeaker() {
        if (!music.ready) return
        val all = music.players
        val phone = music.phone(PhoneSpeaker.name(this))
        val current = music.current?.id
        fun label(player: Entity) = player.name +
            (if (player.id == phone?.id) " (ten telefon)" else "") + if (player.state == "playing") " · gra" else ""
        val names = ArrayList(all.map(::label))
        val runs = ArrayList<() -> Unit>(all.map { player ->
            {
                // Uśpiony głośnik telefonu trzeba najpierw obudzić
                if (player.id == phone?.id) enablePhone()
                music.choose(player.id)
                update()
                loadQueue()
            }
        })
        if (phone == null) {
            names.add(0, "Ten telefon")
            runs.add(0) { enablePhone() }
        } else if (app.prefs.phonePlayer) {
            names += "Wyłącz granie na telefonie"
            runs += {
                app.prefs.phonePlayer = false
                PhoneSpeaker.stop(this)
                toast("Telefon nie jest już głośnikiem")
            }
        }
        val chosen = all.indexOfFirst { it.id == current }
        Sheet.choice(this, "Głośnik", names, if (chosen >= 0 && phone == null) chosen + 1 else chosen) { runs[it]() }
    }

    private fun enablePhone() {
        app.prefs.phonePlayer = true
        if (PhoneSpeaker.status != PhoneSpeaker.Status.OFF && music.phone(PhoneSpeaker.name(this)) != null) return
        toast("Łączę telefon z Music Assistant…")
        PhoneSpeaker.start(this)
        main.removeCallbacksAndMessages(PHONE)
        waitForPhone(0)
    }

    /** Nowy głośnik pojawia się w Home Assistant dopiero po chwili. */
    private fun waitForPhone(turn: Int) {
        main.postDelayed({
            music.load { error ->
                if (isDestroyed) return@load
                val phone = music.phone(PhoneSpeaker.name(this))
                when {
                    phone != null && PhoneSpeaker.status == PhoneSpeaker.Status.READY -> {
                        music.choose(phone.id)
                        update()
                        loadQueue()
                        toast("Możesz grać na telefonie")
                    }
                    turn < 14 -> waitForPhone(turn + 1)
                    PhoneSpeaker.status == PhoneSpeaker.Status.READY -> Sheet.message(
                        this, "Telefon połączony, ale go nie widać",
                        "Music Assistant przyjął telefon jako głośnik „${PhoneSpeaker.name(this)}”, tylko Home Assistant " +
                            "go nie pokazuje. Otwórz ten głośnik w ustawieniach Music Assistant i włącz " +
                            "udostępnianie go w Home Assistant." + error?.let { "\n\n$it" }.orEmpty(),
                        "Sprawdź ponownie",
                    ) { waitForPhone(12) }
                    else -> Sheet.message(
                        this, "Nie mogę połączyć telefonu",
                        "Telefon łączy się z Music Assistant przez port ${Sendspin.PORT} i musi być w domowej sieci. " +
                            "Szczegóły: Ustawienia → Aktualizacje i dziennik → Dziennik.",
                        "Spróbuj ponownie",
                    ) { waitForPhone(8) }
                }
            }
        }, PHONE, 1500)
    }

    /** Muzyka gra dalej od tego samego miejsca na innym głośniku. */
    private fun transfer() {
        val from = music.current ?: return
        val others = music.players.filter { it.id != from.id }
        if (others.isEmpty()) {
            toast("Nie ma innego głośnika")
            return
        }
        Sheet.choice(this, "Przenieś muzykę na", others.map { it.name }, -1) {
            val target = others[it].id
            music.send(
                "transfer_queue", target, JSONObject().put("source_player", from.id), "music_assistant", ::fail
            )
            music.choose(target)
            update()
        }
    }

    private fun group() {
        val leader = music.current ?: return
        val others = music.players.filter { it.id != leader.id && it.groups }
        if (!leader.groups || others.isEmpty()) {
            toast("Tego głośnika nie da się grupować")
            return
        }
        val members = leader.list("group_members")
        val on = BooleanArray(others.size) { others[it].id in members }
        val before = on.copyOf()
        Sheet.multi(this, "Grają razem z: ${leader.name}", others.map { it.name }, on) {
            val joined = others.filterIndexed { index, _ -> on[index] && !before[index] }.map { it.id }
            if (joined.isNotEmpty()) {
                music.send("join", leader.id, JSONObject().put("group_members", JSONArray(joined)), fail = ::fail)
            }
            others.filterIndexed { index, _ -> !on[index] && before[index] }
                .forEach { music.send("unjoin", it.id, fail = ::fail) }
        }
    }

    /** Głośnik potrafi grać w grupie. */
    private val Entity.groups: Boolean get() = (number("supported_features")?.toInt() ?: 0) and GROUPING != 0

    // Odtwarzanie wybranych pozycji

    private fun start(media: Media, enqueue: String? = null, radio: Boolean = false) {
        val player = music.current
        if (player == null) {
            toast("Brak dostępnego głośnika")
            return
        }
        if (media.uri.isEmpty()) return
        toast(
            when (enqueue) {
                "next" -> "Zagra jako następne: ${media.name}"
                "add" -> "Dodano do kolejki: ${media.name}"
                else -> "Włączam: ${media.name}"
            }
        )
        music.play(player.id, media, enqueue, radio, ::fail)
    }

    private fun menu(media: Media) {
        if (media.uri.isEmpty()) return
        val actions = arrayListOf(
            Sheet.Action(R.drawable.ic_play, "Odtwórz teraz") { start(media, "play") },
            Sheet.Action(R.drawable.ic_next, "Odtwórz jako następne") { start(media, "next") },
            Sheet.Action(R.drawable.ic_plus, "Dodaj do kolejki") { start(media, "add") },
            Sheet.Action(R.drawable.ic_playlist, "Zastąp kolejkę") { start(media, "replace") },
        )
        if (media.type in SIMILAR) {
            actions += Sheet.Action(R.drawable.ic_radio, "Włącz podobne") { start(media, "replace", radio = true) }
        }
        Sheet.menu(this, media.name, actions)
    }

    // Kolejka

    /** Lista pozycji; zwykły tekst wśród nich jest nagłówkiem. */
    private inner class Rows : BaseAdapter() {
        var lines: List<Any> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }
        var active = -1

        override fun getCount() = lines.size
        override fun getItem(position: Int) = lines[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (lines[position] is Media) 1 else 0
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = lines[position] is Media

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val media = lines[position] as? Media
                ?: return ((convertView as? TextView) ?: Ui.text(this@MusicActivity, "", 14f, Ui.MUTED).apply {
                    setPadding(0, Ui.dp(context, 16), 0, Ui.dp(context, 6))
                }).also { it.text = lines[position] as String }
            val view = convertView ?: line()
            bind(view, media)
            view.findViewById<TextView>(R.id.app_label).setTextColor(if (position == active) Ui.ACCENT else Ui.TEXT)
            return view
        }
    }

    private fun bind(view: View, media: Media) {
        view.findViewById<TextView>(R.id.app_label).text = media.name
        view.findViewById<TextView>(R.id.media_detail).apply {
            text = media.detail
            visibility = if (media.detail.isEmpty()) View.GONE else View.VISIBLE
        }
        val icon = when (media.type) {
            "album" -> R.drawable.ic_album
            "artist" -> R.drawable.ic_artist
            "playlist" -> R.drawable.ic_playlist
            "radio" -> R.drawable.ic_radio
            else -> R.drawable.ic_music
        }
        app.art.into(view.findViewById(R.id.app_icon), media.image, Ui.dp(this, 110), icon)
    }

    private fun label(size: Float, color: Int, view: Int) = Ui.text(this, "", size, color).apply {
        id = view
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun picture(radius: Int) = ImageView(this).apply {
        id = R.id.app_icon
        setBackgroundColor(Ui.FIELD)
        Art.round(this, radius)
    }

    private fun line(): View = Ui.row(this).apply {
        val size = Ui.dp(context, 52)
        val edge = Ui.dp(context, 6)
        setPadding(0, edge, 0, edge)
        addView(picture(12), LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(context, 14) })
        addView(Ui.column(context).apply {
            addView(label(16f, Ui.TEXT, R.id.app_label))
            addView(label(13f, Ui.MUTED, R.id.media_detail))
        }, Ui.stretch())
    }

    private fun list(rows: Rows) = ListView(this).apply {
        adapter = rows
        divider = null
        isVerticalScrollBarEnabled = false
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(Ui.dp(context, 36))
        setOnItemClickListener { _, _, position, _ -> (rows.lines.getOrNull(position) as? Media)?.let { start(it) } }
        setOnItemLongClickListener { _, _, position, _ ->
            (rows.lines.getOrNull(position) as? Media)?.let { menu(it) }
            true
        }
    }

    private fun hint() = Ui.text(this, "", 15f, Ui.MUTED).apply {
        gravity = Gravity.CENTER
        setPadding(0, Ui.dp(context, 28), 0, 0)
        visibility = View.GONE
    }

    private fun TextView.hint(text: String?) {
        this.text = text
        visibility = if (text == null) View.GONE else View.VISIBLE
    }

    private fun queuePage(): View = Ui.column(this).apply {
        queue = Rows().apply { active = 0 }
        queueNote = hint()
        addView(queueNote, Ui.wide(context))
        val rows = list(queue)
        // Dotknięcie dodałoby utwór drugi raz, więc tu jest tylko menu
        rows.setOnItemClickListener { _, _, position, _ -> (queue.lines.getOrNull(position) as? Media)?.let { menu(it) } }
        addView(rows, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = Ui.dp(context, 10)
        })
        addView(Ui.button(context, "Wyczyść kolejkę") {
            Sheet.message(this@MusicActivity, "Wyczyścić kolejkę?", null, "Wyczyść") {
                send("clear_playlist")
                main.postDelayed({ if (!isDestroyed) loadQueue() }, 700)
            }
        }, Ui.wide(context, 8).apply { bottomMargin = Ui.dp(context, 12) })
    }

    private fun loadQueue() {
        val player = music.current ?: return
        val key = "${player.id} ${player.text("media_content_id")} ${player.text("media_title")}"
        queueOf = key
        music.queue(player.id) { found ->
            if (isDestroyed || queueOf != key) return@queue
            val items = found?.items.orEmpty()
            queue.lines = items
            queueNote.hint(if (items.isEmpty()) "Kolejka jest pusta" else null)
        }
    }

    // Biblioteka

    private inner class Shelf(private val covers: Boolean) : BaseAdapter() {
        var items: List<Media> = emptyList()

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            (convertView ?: if (covers) tile() else line()).also { bind(it, items[position]) }
    }

    private fun tile(): View = Ui.column(this).apply {
        // Trzy okładki w wierszu: odejmujemy marginesy ekranu i odstępy
        val side = (resources.displayMetrics.widthPixels - Ui.dp(context, 32 + 2 * 12)) / 3
        addView(picture(16), LinearLayout.LayoutParams(side, side))
        addView(label(14f, Ui.TEXT, R.id.app_label), Ui.wide(context, 6))
        addView(label(12f, Ui.MUTED, R.id.media_detail), Ui.wide(context))
    }

    private fun libraryPage(): View = Ui.column(this).apply {
        kinds = Tabs(context, KINDS.map { it.second }) { index ->
            kind = index
            kinds.mark(index)
            loadShelf(reset = true)
        }
        favorites = Ui.button(context, "Ulubione") {
            favorite = !favorite
            Tabs.paint(favorites, favorite)
            loadShelf(reset = true)
        }
        addView(kinds, Ui.wide(context, 12))
        addView(favorites, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, 8) })
        libraryNote = hint()
        addView(libraryNote, Ui.wide(context))
        library = GridView(context).apply {
            isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(Ui.dp(context, 36))
            horizontalSpacing = Ui.dp(context, 12)
            setOnItemClickListener { _, _, position, _ -> shelf?.items?.getOrNull(position)?.let { start(it) } }
            setOnItemLongClickListener { _, _, position, _ ->
                shelf?.items?.getOrNull(position)?.let { menu(it) }
                true
            }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(view: AbsListView, state: Int) = Unit
                override fun onScroll(view: AbsListView, first: Int, visible: Int, total: Int) {
                    if (total > 0 && first + visible >= total - 12) loadShelf(reset = false)
                }
            })
        }
        addView(library, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = Ui.dp(context, 12)
        })
        kinds.mark(0)
    }

    private fun loadShelf(reset: Boolean) {
        if (!music.ready) return
        if (reset) {
            request++
            complete = false
            val covers = KINDS[kind].first != "track"
            library.numColumns = if (covers) 3 else 1
            library.verticalSpacing = Ui.dp(this, if (covers) 14 else 0)
            shelf = Shelf(covers).also { library.adapter = it }
            libraryNote.hint("Pobieram…")
        } else if (loading || complete) {
            return
        }
        loading = true
        val mine = request
        val target = shelf ?: return
        music.library(KINDS[kind].first, favorite, target.items.size) { page ->
            // W międzyczasie wybrano inną półkę
            if (isDestroyed || mine != request) return@library
            loading = false
            if (page == null || page.size < Music.PAGE) complete = true
            target.items = target.items + page.orEmpty()
            target.notifyDataSetChanged()
            libraryNote.hint(
                when {
                    target.items.isNotEmpty() -> null
                    page == null -> "Nie udało się pobrać biblioteki"
                    favorite -> "Brak ulubionych"
                    else -> "Pusto"
                }
            )
        }
    }

    // Szukanie

    private fun searchPage(): View = Ui.column(this).apply {
        search = EditText(context).apply {
            hint = "Utwór, wykonawca, album, stacja"
            textSize = 17f
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.MUTED)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = Ui.round(context, Ui.FIELD, 26)
            setPadding(Ui.dp(context, 20), 0, Ui.dp(context, 20), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    main.removeCallbacks(find)
                    // Serwisy streamingowe nie lubią pytania po każdej literze
                    main.postDelayed(find, 600)
                }
            })
            setOnEditorActionListener { _, _, _ ->
                main.removeCallbacks(find)
                runSearch()
                getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
                true
            }
        }
        addView(search, Ui.wide(context, 12, Ui.dp(context, 52)))
        searchNote = hint()
        addView(searchNote, Ui.wide(context))
        found = Rows()
        addView(list(found), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = Ui.dp(context, 8)
        })
    }

    private fun runSearch() {
        val query = search.text.toString().trim()
        val mine = ++searched
        if (query.length < 2) {
            found.lines = emptyList()
            searchNote.hint(null)
            return
        }
        searchNote.hint("Szukam…")
        music.search(query) { groups ->
            if (isDestroyed || mine != searched) return@search
            found.lines = groups.orEmpty().flatMap { (name, items) -> listOf<Any>(name) + items }
            searchNote.hint(
                when {
                    groups == null -> "Szukanie się nie udało"
                    groups.isEmpty() -> "Nic nie znaleziono"
                    else -> null
                }
            )
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private companion object {
        const val QUEUE = 1

        /** Znacznik oczekiwania na telefon wśród zaplanowanych zadań. */
        val PHONE = Any()
        const val SEARCH = 3

        /** Bit funkcji odtwarzacza HA: grupowanie. */
        const val GROUPING = 524288
        val KINDS = listOf(
            "playlist" to "Playlisty", "album" to "Albumy", "artist" to "Wykonawcy", "track" to "Utwory", "radio" to "Radio",
        )

        /** Do czego Music Assistant potrafi dobrać podobne utwory. */
        val SIMILAR = setOf("track", "album", "artist", "playlist")
    }
}
