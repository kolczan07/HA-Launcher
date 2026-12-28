package pl.mdinstal.launcher

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

class SettingsActivity : Activity() {
    private val app get() = application as App
    private lateinit var url: EditText
    private lateinit var token: EditText
    private lateinit var status: TextView
    private val labels = ArrayList<() -> Unit>()
    private var picking: Gesture? = null
    private var look = 0
    private val onStatus = HaClient.Listener { showStatus() }

    override fun onCreate(savedInstanceState: Bundle?) {
        app.refreshColors()
        Themes.style(this, home = false)
        super.onCreate(savedInstanceState)
        look = Themes.version
        val part = Part.entries.firstOrNull { it.name == intent.getStringExtra(PART) }
        val column = Ui.column(this)
        column.addView(Ui.text(this, part?.title ?: "Ustawienia", 30f), Ui.wide(this, 20))
        when (part) {
            null -> parts(column)
            Part.LOOK -> look(column)
            Part.DRAWER -> drawer(column)
            Part.HOME -> home(column)
            Part.MUSIC -> music(column)
            Part.GESTURES -> gestures(column)
            Part.LOCK -> lock(column)
            Part.SYSTEM -> system(column)
            Part.ABOUT -> about(column)
        }
        column.addView(View(this), Ui.wide(this, 24))
        setContentView(scroll(this, column))
    }

    /** Działy ustawień; każdy otwiera się na osobnym ekranie. */
    enum class Part(val title: String, val icon: Int) {
        LOOK("Wygląd", R.drawable.ic_image),
        DRAWER("Ikony i szuflada", R.drawable.ic_apps),
        HOME("Home Assistant", R.drawable.ic_home),
        MUSIC("Muzyka", R.drawable.ic_playlist),
        GESTURES("Gesty na pulpicie", R.drawable.ic_tap),
        LOCK("Ekran blokady", R.drawable.ic_lock),
        SYSTEM("Ekran główny i nawigacja", R.drawable.ic_tune),
        ABOUT("Aktualizacje i dziennik", R.drawable.ic_info),
    }

    private val version: String get() = packageManager.getPackageInfo(packageName, 0).versionName ?: ""

    private fun hiddenCount() = app.prefs.hidden.count { app.apps[it] != null }

    private fun summary(part: Part): String = when (part) {
        Part.LOOK -> if (app.prefs.pixel) "Styl Pixel, tapety" else "Motyw ${Themes.base(app.prefs).title}, kolor, tapety"
        Part.DRAWER -> hiddenCount().let { if (it == 0) "Kształt, paczka ikon, ukrywanie" else "Ukryte aplikacje: $it" }
        Part.HOME -> statusText()
        Part.MUSIC -> if (app.prefs.phonePlayer) "Telefon jest głośnikiem" else "Telefon jako głośnik"
        Part.GESTURES -> "W górę: ${GestureAction.title(app, app.prefs.gesture(Gesture.UP))}"
        Part.LOCK -> if (app.prefs.ownLock) "Własny ekran włączony" else "Własny ekran, żywa tapeta"
        Part.SYSTEM -> if (HomeRole.isDefault(this)) "Launcher jest ekranem głównym" else "Launcher nie jest ekranem głównym"
        Part.ABOUT -> "Wersja $version"
    }

    private fun parts(column: LinearLayout) {
        listOf(
            listOf(Part.LOOK, Part.DRAWER, Part.LOCK, Part.GESTURES), listOf(Part.HOME, Part.MUSIC), listOf(Part.SYSTEM, Part.ABOUT),
        ).forEach { group ->
            section(column, null).apply {
                group.forEach { part -> entry(this, part.icon, part.title, { summary(part) }) { startActivity(intent(context, part)) } }
                if (Part.ABOUT in group) entry(this, R.drawable.ic_cog, "Ustawienia telefonu", { "Wi-Fi, ekran, bateria i reszta" }) {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            }
        }
    }

    /** Wiersz działu: ikona, nazwa i krótko to, co jest ustawione. */
    private fun entry(card: LinearLayout, icon: Int, title: String, value: () -> String, click: () -> Unit) {
        val note = Ui.text(this, "", 13f, Ui.MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val show = { note.text = value() }
        labels += show
        show()
        card.addView(Ui.row(this).apply {
            minimumHeight = Ui.dp(context, 68)
            background = Ui.pressable(context, 0, 18)
            val size = Ui.dp(context, 42)
            val inner = Ui.dp(context, 10)
            addView(ImageView(context).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(Ui.ACCENT)
                setPadding(inner, inner, inner, inner)
                background = Ui.round(context, Themes.alpha(Ui.ACCENT, 0x24), 21)
            }, LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(context, 14) })
            addView(Ui.column(context).apply {
                addView(Ui.text(context, title, 17f))
                addView(note)
            }, Ui.stretch())
            setOnClickListener { click() }
        }, Ui.wide(this))
    }

    private fun look(column: LinearLayout) {
        section(column, null).apply {
            choice(this, "Styl", { if (app.prefs.pixel) "Pixel" else "Własny" }) {
                pick("Styl", listOf("Własny", "Pixel: kolory z tapety"), if (app.prefs.pixel) 1 else 0) {
                    app.prefs.pixel = it == 1
                    restyle()
                    app.apps.reload()
                }
            }
            choice(this, "Tapety", { "" }) {
                startActivity(Intent(this@SettingsActivity, WallpaperActivity::class.java))
            }
        }
        if (app.prefs.pixel) return
        section(column, "Motyw").addView(themes(), Ui.wide(this, 4))
        if (Themes.base(app.prefs) != Themes.Base.WALLPAPER) section(column, "Kolor").addView(accents(), Ui.wide(this))
    }

    private fun drawer(column: LinearLayout) {
        section(column, "Ikony").apply {
            if (app.prefs.pixel) choice(this, "Ikony w kolorach tapety", { onOff(app.prefs.tonalIcons) }) {
                app.prefs.tonalIcons = !app.prefs.tonalIcons
                app.apps.reload()
            }
            if (!app.prefs.pixel) choice(this, "Kształt ikon", { IconShape.of(app.prefs).title }) {
                val shapes = IconShape.entries
                pick("Kształt ikon", shapes.map { it.title }, shapes.indexOf(IconShape.of(app.prefs))) {
                    app.prefs.iconShape = shapes[it].key
                    app.apps.reload()
                }
            }
            val packs = listOf("" to "Systemowe") + IconPack.installed(context)
            choice(this, "Paczka ikon", { packs.firstOrNull { it.first == app.prefs.iconPack }?.second ?: "Systemowe" }) {
                if (packs.size == 1) toast("Zainstaluj paczkę ikon ze Sklepu Play")
                pick("Paczka ikon", packs.map { it.second }, packs.indexOfFirst { it.first == app.prefs.iconPack }) {
                    app.prefs.iconPack = packs[it].first
                    app.apps.reload()
                }
            }
        }
        section(column, "Szuflada").apply {
            choice(this, "Ukryte aplikacje", {
                hiddenCount().let { if (it == 0) "Brak" else "$it" }
            }) { pickHidden() }
        }
    }

    private fun home(column: LinearLayout) {
        section(column, null).apply {
            url = field(this, "Adres, np. 192.168.1.10:8123", InputType.TYPE_TEXT_VARIATION_URI)
            token = field(this, "Token długoterminowy", InputType.TYPE_TEXT_VARIATION_PASSWORD)
            url.setText(app.prefs.haUrl)
            if (app.prefs.token.isNotEmpty()) token.hint = "Token zapisany (wpisz, aby zmienić)"
            status = Ui.text(context, "", 14f, Ui.MUTED)
            addView(status, Ui.wide(context, 10))
            addView(Ui.button(context, "Zapisz i połącz", accent = true) { save() }, Ui.wide(context, 10))
        }
    }

    private fun music(column: LinearLayout) {
        section(column, null).apply {
            choice(this, "Ten telefon jako głośnik", { onOff(app.prefs.phonePlayer) }) {
                app.prefs.phonePlayer = !app.prefs.phonePlayer
                if (app.prefs.phonePlayer) PhoneSpeaker.start(context) else PhoneSpeaker.stop(context)
            }
            choice(this, "Otwórz Music Assistant", { "" }) { startActivity(Intent(context, MusicActivity::class.java)) }
        }
    }

    private fun lock(column: LinearLayout) {
        section(column, "Własny ekran nad blokadą").apply {
            choice(this, "Pokazuj po włączeniu ekranu", { onOff(app.prefs.ownLock) }) { toggleLock() }
            choice(this, "Stan domu", { app.lockEntities().size.let { if (it == 0) "Nic" else "$it" } }) { pickLock() }
            choice(this, "Powiadomienia", { if (Notices.allowed(context)) "Ikony i liczba" else "Wyłączone" }) { askNotices() }
            choice(this, "Podgląd", { "" }) { startActivity(LockActivity.intent(context)) }
            if (Navigation.isXiaomi) choice(this, "Zgody w HyperOS", {
                when (LockScreen.allowed(context)) {
                    true -> "Nadane"
                    false -> "Brakuje"
                    null -> "Sprawdź"
                }
            }) { LockScreen.openPermissions(context) }
        }
        section(column, "Systemowa blokada").apply {
            choice(this, "Żywa tapeta z pogodą", { "" }) { WallpaperActivity.live(this@SettingsActivity) }
        }
    }

    private fun askNotices() {
        if (Notices.allowed(this)) {
            Notices.openPermission(this)
            return
        }
        Sheet.message(
            this, "Powiadomienia na blokadzie",
            "Launcher pokaże ikony aplikacji i liczbę powiadomień, bez treści. Android daje jednak dostęp do całych " +
                "powiadomień; launcher zapamiętuje z nich tylko nazwę aplikacji i liczbę.\n\nJeśli przełącznik jest " +
                "zablokowany, wejdź w informacje o aplikacji HA Launcher i w menu ⋮ zezwól na ustawienia z ograniczeniami.",
            "Otwórz zgodę",
        ) { Notices.openPermission(this) }
    }

    private fun toggleLock() {
        if (app.prefs.ownLock) {
            app.prefs.ownLock = false
            return
        }
        if (!HomeRole.isDefault(this)) {
            toast("Najpierw ustaw launcher jako ekran główny")
            return
        }
        app.prefs.ownLock = true
        if (LockScreen.allowed(this) != true) Sheet.message(
            this, "Potrzebne dwie zgody",
            "HyperOS musi pozwolić launcherowi pokazać się na zablokowanym ekranie. W „Inne uprawnienia” włącz:\n\n" +
                "• Pokaż na ekranie blokady\n• Otwieraj nowe okna podczas działania w tle\n\nNazwy mogą się trochę różnić. " +
                "Systemowa blokada zostaje: kod i odcisk działają jak dotąd.",
            "Otwórz zgody",
        ) { LockScreen.openPermissions(this) }
    }

    @Suppress("DEPRECATION")
    private fun pickLock() = startActivityForResult(
        Intent(this, SelectActivity::class.java).putExtra(SelectActivity.TITLE, "Dom na blokadzie")
            .putExtra(SelectActivity.CHOSEN, app.lockEntities().toTypedArray()),
        REQUEST_LOCK,
    )

    private fun gestures(column: LinearLayout) {
        section(column, null).apply {
            Gesture.entries.forEach { gesture ->
                choice(this, gesture.title, { GestureAction.title(app, app.prefs.gesture(gesture)) }) { pickAction(gesture) }
            }
        }
    }

    private fun system(column: LinearLayout) {
        section(column, "Ekran główny").apply {
            choice(this, "Ustaw jako ekran główny", { if (HomeRole.isDefault(context)) "Ustawiony" else "" }) {
                HomeRole.ask(this@SettingsActivity)
            }
            choice(this, "Wróć do innego launchera", { "" }) { HomeRole.openSettings(this@SettingsActivity) }
        }
        section(column, "Nawigacja").apply {
            choice(this, "Własne gesty nawigacji", { onOff(app.prefs.ownGestures) }) {
                app.prefs.ownGestures = !app.prefs.ownGestures
                navigationChanged()
                if (app.prefs.ownGestures && NavigationService.instance == null) explainService()
            }
            choice(this, "Wstecz z boków", { onOff(app.prefs.sideGestures) }) {
                app.prefs.sideGestures = !app.prefs.sideGestures
                navigationChanged()
            }
            if (Navigation.isXiaomi) {
                choice(this, "Przyciski systemowe", { if (app.prefs.hideButtons) "Ukryte" else "Widoczne" }) {
                    toggleButtons()
                }
            }
        }
    }

    private fun about(column: LinearLayout) {
        section(column, null).apply {
            choice(this, "Sprawdź aktualizacje", { version }) { update(debug = false, version) }
            choice(this, "Pobierz wersję debug", { "" }) { update(debug = true, version) }
            choice(this, "Dziennik", { "" }) { log() }
        }
    }

    private fun onOff(on: Boolean) = if (on) "Włączone" else "Wyłączone"

    /** Miniatury pulpitu w kolorach każdego motywu. */
    private fun themes(): View = Ui.row(this).apply {
        Themes.bases.forEach { base ->
            val colors = Themes.palette(context, base)
            val chosen = base == Themes.base(app.prefs)
            fun block(color: Int, height: Int) = View(context).apply {
                background = Ui.round(context, color, 7)
                layoutParams = Ui.wide(context, 5, Ui.dp(context, height))
            }
            val mini = Ui.column(context).apply {
                val inner = Ui.dp(context, 8)
                setPadding(inner, inner, inner, inner)
                background = Ui.round(context, colors.sheet, 16).apply {
                    setStroke(Ui.dp(context, if (chosen) 3 else 1), if (chosen) Ui.ACCENT else Themes.alpha(Ui.MUTED, 0x55))
                }
                addView(block(colors.text, 8))
                addView(block(Themes.accent(app.prefs).color, 18))
                addView(block(colors.card, 18))
            }
            addView(Ui.column(context).apply {
                addView(mini)
                addView(Ui.text(context, base.title, 12f, if (chosen) Ui.TEXT else Ui.MUTED).apply {
                    gravity = Gravity.CENTER
                }, Ui.wide(context, 6))
                contentDescription = "Motyw ${base.title}"
                isSelected = chosen
                Ui.press(this)
                setOnClickListener {
                    app.prefs.theme = base.key
                    restyle()
                }
            }, Ui.stretch().apply { setMargins(Ui.dp(context, 4), 0, Ui.dp(context, 4), 0) })
        }
    }

    private fun accents(): View = Ui.row(this).apply {
        Themes.Accent.entries.forEach { accent ->
            val chosen = accent == Themes.accent(app.prefs)
            addView(FrameLayout(context).apply {
                val dot = ImageView(context).apply {
                    background = Ui.round(context, accent.color, 20)
                    if (chosen) setImageResource(R.drawable.ic_check)
                    imageTintList = ColorStateList.valueOf(Ui.ON_ACCENT)
                    val inner = Ui.dp(context, 8)
                    setPadding(inner, inner, inner, inner)
                }
                addView(dot, FrameLayout.LayoutParams(Ui.dp(context, 40), Ui.dp(context, 40), Gravity.CENTER))
                minimumHeight = Ui.dp(context, 48)
                contentDescription = "Akcent ${accent.title}"
                isSelected = chosen
                Ui.press(this)
                setOnClickListener {
                    app.prefs.accent = accent.key
                    restyle()
                }
            }, Ui.stretch())
        }
    }

    override fun onStart() {
        super.onStart()
        app.ha.addListener(onStatus)
        app.hold()
        labels.forEach { it() }
        showStatus()
        // Motyw zmieniony na otwartym nad tym ekranie dziale
        if (look != Themes.version) window.decorView.post { recreate() }
    }

    override fun onStop() {
        app.ha.removeListener(onStatus)
        app.release()
        super.onStop()
    }

    /** Wiersz karty z bieżącą wartością ustawienia. */
    private fun choice(card: LinearLayout, title: String, value: () -> String, click: () -> Unit) {
        val current = Ui.text(this, "", 14f, Ui.MUTED).apply {
            gravity = Gravity.END
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = Ui.dp(context, 170)
        }
        val show = { current.text = value() }
        labels += show
        show()
        card.addView(Ui.row(this).apply {
            minimumHeight = Ui.dp(context, 54)
            background = Ui.pressable(context, 0, 14)
            addView(Ui.text(context, title, 16f), Ui.stretch())
            addView(current)
            setOnClickListener {
                click()
                show()
            }
        }, Ui.wide(this))
    }

    private fun pick(
        title: String, names: List<String>, current: Int, pictures: List<Drawable> = emptyList(), done: (Int) -> Unit,
    ) =
        Sheet.choice(this, title, names, current, pictures) {
            done(it)
            labels.forEach { label -> label() }
        }

    /** Zaznaczone aplikacje znikają z szuflady; ikony na pulpicie zostają. */
    private fun pickHidden() {
        val before = app.prefs.hidden.mapNotNull { app.apps[it]?.key }.toSet()
        // Już ukryte na początku, żeby łatwo było je przywrócić
        val all = app.apps.all.sortedBy { it.key !in before }
        val on = BooleanArray(all.size) { all[it].key in before }
        Sheet.multi(this, "Ukryj w szufladzie", all.map { it.label }, on, all.map { it.icon }) {
            app.prefs.hidden = all.filterIndexed { index, _ -> on[index] }.map { it.key }.toSet()
            labels.forEach { it() }
        }
    }

    private fun restyle() {
        Themes.apply(this, app.prefs)
        recreate()
    }

    private fun pickAction(gesture: Gesture) {
        val fixed = GestureAction.FIXED
        val names = fixed.map { it.second } + "Aplikacja…" + "Element domu…"
        pick(gesture.title, names, fixed.indexOfFirst { it.first == app.prefs.gesture(gesture) }) { which ->
            when (which) {
                in fixed.indices -> app.prefs.setGesture(gesture, fixed[which].first)
                fixed.size -> {
                    val all = app.apps.all
                    pick("Aplikacja", all.map { it.label }, -1, all.map { it.icon }) {
                        app.prefs.setGesture(gesture, GestureAction.APP + all[it].key)
                    }
                }
                else -> {
                    picking = gesture
                    @Suppress("DEPRECATION")
                    startActivityForResult(
                        Intent(this, SelectActivity::class.java).putExtra(SelectActivity.SINGLE, true), REQUEST_ENTITY
                    )
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val ids = data?.getStringArrayExtra(SelectActivity.IDS) ?: return
        if (requestCode == REQUEST_LOCK) {
            if (ids.size > LOCK_LIMIT) toast("Na blokadzie zmieści się $LOCK_LIMIT, reszta pominięta")
            app.prefs.lockEntities = ids.take(LOCK_LIMIT)
            labels.forEach { it() }
            return
        }
        val id = ids.firstOrNull() ?: return
        if (requestCode == REQUEST_ENTITY) picking?.let { app.prefs.setGesture(it, GestureAction.ENTITY + id) }
        labels.forEach { it() }
    }

    private fun navigationChanged() {
        NavigationService.instance?.rebuild()
        Navigation.sync(this)
    }

    private fun explainService() {
        Sheet.message(
            this, "Włącz usługę",
            "Gesty działają przez usługę ułatwień dostępu „HA Launcher”. Launcher używa jej tylko do akcji Wstecz, " +
                "Ekran główny i Ostatnie; nie czyta ekranu.\n\nJeśli przełącznik jest zablokowany, wejdź w informacje " +
                "o aplikacji HA Launcher i w menu ⋮ zezwól na ustawienia z ograniczeniami.",
            "Otwórz ustawienia",
        ) { runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } }
    }

    private fun toggleButtons() {
        when {
            app.prefs.hideButtons -> app.prefs.hideButtons = false
            // Bez działających gestów telefon zostałby bez nawigacji
            !app.prefs.ownGestures || NavigationService.instance == null -> {
                toast("Najpierw włącz własne gesty i usługę")
                return
            }
            !Navigation.allowed(this) -> {
                Sheet.message(
                    this, "Potrzebne uprawnienie z komputera",
                    "HyperOS nie pozwala ukryć przycisków z poziomu aplikacji. Włącz debugowanie USB, a na Xiaomi " +
                        "także „Debugowanie USB (ustawienia zabezpieczeń)”, i wykonaj raz:\n\n${Navigation.COMMAND}",
                    "Kopiuj polecenie",
                ) {
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("adb", Navigation.COMMAND))
                }
                return
            }
            else -> app.prefs.hideButtons = true
        }
        Navigation.sync(this)
    }

    /** Nagłówek i karta, do której trafiają ustawienia. */
    private fun section(column: LinearLayout, title: String?): LinearLayout {
        if (title != null) column.addView(Ui.text(this, title, 14f, Ui.MUTED).apply {
            setPadding(Ui.dp(context, 6), 0, 0, 0)
        }, Ui.wide(this, 24))
        return Ui.column(this).apply {
            background = Ui.round(context, if (Ui.light) Ui.CARD else Ui.FIELD, 24)
            val side = Ui.dp(context, 16)
            val edge = Ui.dp(context, 10)
            setPadding(side, edge, side, edge)
            column.addView(this, Ui.wide(context, if (title == null) 14 else 8))
        }
    }

    private fun field(column: LinearLayout, label: String, variation: Int) = EditText(this).apply {
        hint = label
        textSize = 16f
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.MUTED)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or variation
        background = Ui.round(this@SettingsActivity, Ui.FIELD, 16)
        val side = Ui.dp(this@SettingsActivity, 16)
        setPadding(side, 0, side, 0)
        column.addView(this, Ui.wide(this@SettingsActivity, 8, Ui.dp(this@SettingsActivity, 52)))
    }

    private fun save() {
        app.prefs.haUrl = url.text.toString()
        if (token.text.isNotBlank()) {
            app.prefs.token = token.text.toString()
            token.setText("")
            token.hint = "Token zapisany (wpisz, aby zmienić)"
        }
        url.setText(app.prefs.haUrl)
        app.connect()
        showStatus()
    }

    private fun showStatus() {
        if (::status.isInitialized) status.text = statusText() else labels.forEach { it() }
    }

    private fun statusText(): String =
        when (app.ha.status) {
            HaClient.Status.ONLINE -> "Połączono"
            HaClient.Status.CONNECTING -> "Łączenie…"
            HaClient.Status.AUTH_FAILED -> "Token odrzucony"
            HaClient.Status.OFFLINE -> "Brak połączenia"
            HaClient.Status.OFF -> if (app.prefs.configured) "Rozłączono" else "Podaj adres i token"
        }

    private fun update(debug: Boolean, version: String) {
        toast("Sprawdzam…")
        thread(name = "check") {
            val result = runCatching { if (debug) Updater.latestDebug() else Updater.latest() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val info = result.getOrNull()
                when {
                    result.isFailure -> toast("Nie udało się: ${result.exceptionOrNull()?.message}")
                    info == null -> toast("Brak wydania")
                    debug -> UpdateDialog.show(this, info, "Wersja debug")
                    Updater.isNewer(info.version, version) -> UpdateDialog.show(this, info)
                    else -> toast("Masz najnowszą wersję")
                }
            }
        }
    }

    private fun log() {
        val crash = app.prefs.lastCrash
        val text = Notices.report(this) + "\n\n" + AppLog.dump() + if (crash.isEmpty()) "" else "\n\nOstatnia awaria:\n$crash"
        Sheet.message(this, "Dziennik", text.ifEmpty { "Pusto" }, "Udostępnij") {
            startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Dziennik"
                )
            )
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQUEST_ENTITY = 20
        private const val REQUEST_LOCK = 21
        private const val LOCK_LIMIT = 6
        private const val PART = "part"

        /** null: spis działów. */
        fun intent(context: Context, part: Part?): Intent =
            Intent(context, SettingsActivity::class.java).putExtra(PART, part?.name)

        /** Przewijana treść z odstępem od pasków systemowych i klawiatury. */
        fun scroll(activity: Activity, content: View): View = ScrollView(activity).apply {
            clipToPadding = false
            addView(content)
            insets(activity, this)
        }

        fun insets(activity: Activity, view: View) {
            val side = Ui.dp(activity, 16)
            view.setPadding(side, 0, side, 0)
            // Przy trzech przyciskach system dokłada pod nimi własne tło
            activity.window.isNavigationBarContrastEnforced = false
            if (android.os.Build.VERSION.SDK_INT < 30) return
            activity.window.setDecorFitsSystemWindows(false)
            view.setOnApplyWindowInsetsListener { target, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()
                )
                target.setPadding(bars.left + side, bars.top, bars.right + side, bars.bottom)
                insets
            }
        }
    }
}
