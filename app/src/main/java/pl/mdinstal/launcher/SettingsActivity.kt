package pl.mdinstal.launcher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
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
    private val onStatus = HaClient.Listener { showStatus() }

    override fun onCreate(savedInstanceState: Bundle?) {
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

        section(column, "Home Assistant")
        url = field(column, "Adres, np. 192.168.1.10:8123", InputType.TYPE_TEXT_VARIATION_URI)
        token = field(column, "Token długoterminowy", InputType.TYPE_TEXT_VARIATION_PASSWORD)
        url.setText(app.prefs.haUrl)
        if (app.prefs.token.isNotEmpty()) token.hint = "Token zapisany (wpisz, aby zmienić)"
        column.addView(Ui.button(this, "Zapisz i połącz", accent = true) { save() }, Ui.wide(this, 8))
        status = Ui.text(this, "", 14f, Ui.MUTED)
        column.addView(status, Ui.wide(this, 8))

        section(column, "Co pokazywać w panelu domu")
        Group.entries.forEach { group ->
            column.addView(
                Ui.button(this, group.title) { startActivity(SelectActivity.intent(this, group)) },
                Ui.wide(this, 8),
            )
        }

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
        showStatus()
    }

    override fun onStop() {
        app.ha.removeListener(onStatus)
        app.release()
        super.onStop()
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
