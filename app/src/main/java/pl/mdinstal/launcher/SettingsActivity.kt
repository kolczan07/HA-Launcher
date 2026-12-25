package pl.mdinstal.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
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
    private val onStatus = HaClient.Listener { showStatus() }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.style(this, home = false)
        super.onCreate(savedInstanceState)
        val column = Ui.column(this)
        column.addView(Ui.text(this, "Ustawienia", 28f), Ui.wide(this, 16))

        section(column, "Ekran główny")
        column.addView(
            Ui.button(this, "Ustaw jako ekran główny", accent = true) { HomeRole.ask(this) }, Ui.wide(this, 8)
        )
        column.addView(
            Ui.button(this, "Wróć do innego launchera") { HomeRole.openSettings(this) }, Ui.wide(this, 8)
        )

        section(column, "Wygląd")
        choice(column, "Motyw", { Themes.base(app.prefs).title }) {
            val bases = Themes.bases
            pick("Motyw", bases.map { it.title }, bases.indexOf(Themes.base(app.prefs))) {
                app.prefs.theme = bases[it].key
                restyle()
            }
        }
        if (Themes.base(app.prefs) != Themes.Base.WALLPAPER) {
            choice(column, "Kolor akcentu", { Themes.accent(app.prefs).title }) {
                val accents = Themes.Accent.entries
                pick("Kolor akcentu", accents.map { it.title }, accents.indexOf(Themes.accent(app.prefs))) {
                    app.prefs.accent = accents[it].key
                    restyle()
                }
            }
        }
        val packs = listOf("" to "Systemowe") + IconPack.installed(this)
        choice(column, "Ikony", { packs.firstOrNull { it.first == app.prefs.iconPack }?.second ?: "Systemowe" }) {
            pick("Paczka ikon", packs.map { it.second }, packs.indexOfFirst { it.first == app.prefs.iconPack }) {
                app.prefs.iconPack = packs[it].first
                app.apps.reload()
                if (packs.size == 1) toast("Zainstaluj paczkę ikon ze Sklepu Play")
            }
        }

        section(column, "Gesty na pulpicie")
        Gesture.entries.forEach { gesture ->
            choice(column, gesture.title, { GestureAction.title(app, app.prefs.gesture(gesture)) }) { pickAction(gesture) }
        }

        section(column, "Nawigacja w telefonie")
        choice(column, "Własne gesty nawigacji", { if (app.prefs.ownGestures) "Włączone" else "Wyłączone" }) {
            app.prefs.ownGestures = !app.prefs.ownGestures
            navigationChanged()
            if (app.prefs.ownGestures && NavigationService.instance == null) explainService()
        }
        choice(column, "Wstecz z boków", { if (app.prefs.sideGestures) "Włączone" else "Wyłączone" }) {
            app.prefs.sideGestures = !app.prefs.sideGestures
            navigationChanged()
        }
        if (Navigation.isXiaomi) {
            choice(column, "Przyciski systemowe", { if (app.prefs.hideButtons) "Ukryte" else "Widoczne" }) { toggleButtons() }
        }

        section(column, "Home Assistant")
        url = field(column, "Adres, np. 192.168.1.10:8123", InputType.TYPE_TEXT_VARIATION_URI)
        token = field(column, "Token długoterminowy", InputType.TYPE_TEXT_VARIATION_PASSWORD)
        url.setText(app.prefs.haUrl)
        if (app.prefs.token.isNotEmpty()) token.hint = "Token zapisany (wpisz, aby zmienić)"
        column.addView(Ui.button(this, "Zapisz i połącz", accent = true) { save() }, Ui.wide(this, 8))
        status = Ui.text(this, "", 14f, Ui.MUTED)
        column.addView(status, Ui.wide(this, 8))

        section(column, "Aplikacja")
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        column.addView(Ui.text(this, "Wersja $version", 14f, Ui.MUTED), Ui.wide(this, 4))
        column.addView(Ui.button(this, "Sprawdź aktualizacje") { update(debug = false, version) }, Ui.wide(this, 8))
        column.addView(Ui.button(this, "Pobierz wersję debug") { update(debug = true, version) }, Ui.wide(this, 8))
        column.addView(Ui.button(this, "Dziennik") { log() }, Ui.wide(this, 8))
        setContentView(scroll(this, column))
    }

    override fun onStart() {
        super.onStart()
        app.ha.addListener(onStatus)
        app.hold()
        labels.forEach { it() }
        showStatus()
    }

    override fun onStop() {
        app.ha.removeListener(onStatus)
        app.release()
        super.onStop()
    }

    /** Przycisk z bieżącą wartością ustawienia. */
    private fun choice(column: LinearLayout, title: String, value: () -> String, click: () -> Unit) {
        lateinit var button: TextView
        val show = { button.text = "$title: ${value()}" }
        button = Ui.button(this, "", accent = false) {
            click()
            show()
        }
        labels += show
        show()
        column.addView(button, Ui.wide(this, 8))
    }

    private fun pick(title: String, names: List<String>, current: Int, done: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(names.toTypedArray(), current) { dialog, which ->
                dialog.dismiss()
                done(which)
                labels.forEach { it() }
            }
            .setNegativeButton("Anuluj", null)
            .show()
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
                    pick("Aplikacja", all.map { it.label }, -1) {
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
        val id = data?.getStringArrayExtra(SelectActivity.IDS)?.firstOrNull() ?: return
        if (requestCode == REQUEST_ENTITY) picking?.let { app.prefs.setGesture(it, GestureAction.ENTITY + id) }
        labels.forEach { it() }
    }

    private fun navigationChanged() {
        NavigationService.instance?.rebuild()
        Navigation.sync(this)
    }

    private fun explainService() {
        AlertDialog.Builder(this).setTitle("Włącz usługę")
            .setMessage(
                "Gesty działają przez usługę ułatwień dostępu „HA Launcher”. Launcher używa jej tylko do akcji Wstecz, " +
                    "Ekran główny i Ostatnie; nie czyta ekranu.\n\nJeśli przełącznik jest zablokowany, wejdź w informacje " +
                    "o aplikacji HA Launcher i w menu ⋮ zezwól na ustawienia z ograniczeniami."
            )
            .setPositiveButton("Otwórz ustawienia") { _, _ ->
                runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
            .setNegativeButton("Później", null)
            .show()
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
                AlertDialog.Builder(this).setTitle("Potrzebne uprawnienie z komputera")
                    .setMessage(
                        "HyperOS nie pozwala ukryć przycisków z poziomu aplikacji. Włącz debugowanie USB, a na Xiaomi " +
                            "także „Debugowanie USB (ustawienia zabezpieczeń)”, i wykonaj raz:\n\n${Navigation.COMMAND}"
                    )
                    .setPositiveButton("Kopiuj") { _, _ ->
                        getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("adb", Navigation.COMMAND))
                    }
                    .setNegativeButton("Zamknij", null)
                    .show()
                return
            }
            else -> app.prefs.hideButtons = true
        }
        Navigation.sync(this)
    }

    private fun section(column: LinearLayout, title: String) =
        column.addView(Ui.text(this, title, 15f, Ui.ACCENT), Ui.wide(this, 26))

    private fun field(column: LinearLayout, label: String, variation: Int) = EditText(this).apply {
        hint = label
        textSize = 16f
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.MUTED)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or variation
        background = Ui.round(this@SettingsActivity, Ui.CARD, 14)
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
        status.text = when (app.ha.status) {
            HaClient.Status.ONLINE -> "Połączono"
            HaClient.Status.CONNECTING -> "Łączenie…"
            HaClient.Status.AUTH_FAILED -> "Token odrzucony"
            HaClient.Status.OFFLINE -> "Brak połączenia"
            HaClient.Status.OFF -> if (app.prefs.configured) "Rozłączono" else "Podaj adres i token"
        }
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
        val text = AppLog.dump() + if (crash.isEmpty()) "" else "\n\nOstatnia awaria:\n$crash"
        android.app.AlertDialog.Builder(this)
            .setTitle("Dziennik")
            .setMessage(text.ifEmpty { "Pusto" })
            .setPositiveButton("Zamknij", null)
            .setNeutralButton("Udostępnij") { _, _ ->
                startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Dziennik"
                    )
                )
            }
            .show()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQUEST_ENTITY = 20

        /** Przewijana treść z odstępem od pasków systemowych i klawiatury. */
        fun scroll(activity: Activity, content: View): View = ScrollView(activity).apply {
            clipToPadding = false
            addView(content)
            insets(activity, this)
        }

        fun insets(activity: Activity, view: View) {
            val side = Ui.dp(activity, 16)
            view.setPadding(side, 0, side, 0)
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
