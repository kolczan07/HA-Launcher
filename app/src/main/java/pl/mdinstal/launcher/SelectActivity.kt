package pl.mdinstal.launcher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/** Wybór encji, które mają trafić na pulpit jako kafelki. */
class SelectActivity : Activity() {
    private val app get() = application as App
    private lateinit var search: EditText
    private lateinit var empty: TextView
    private lateinit var add: TextView
    private val chosen = LinkedHashSet<String>()
    private var shown: List<Entity> = emptyList()
    private val onStatus = HaClient.Listener {
        when (it) {
            HaClient.Status.ONLINE -> load()
            HaClient.Status.OFFLINE -> empty.text = "Brak połączenia z Home Assistant, próbuję dalej…"
            HaClient.Status.AUTH_FAILED -> empty.text = "Token odrzucony, sprawdź ustawienia."
            else -> Unit
        }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? TextView) ?: Ui.text(this@SelectActivity, "", 16f).apply {
                minHeight = Ui.dp(context, 60)
                gravity = Gravity.CENTER_VERTICAL
            }
            val entity = shown[position]
            val selected = entity.id in chosen
            view.text = "${if (selected) "✓  " else ""}${entity.name}\n${entity.id}"
            view.setTextColor(if (selected) Ui.ACCENT else Ui.TEXT)
            return view
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.style(this, home = false)
        super.onCreate(savedInstanceState)
        val single = intent.getBooleanExtra(SINGLE, false)
        if (savedInstanceState == null) intent.getStringArrayExtra(CHOSEN)?.let { chosen += it }
        val column = Ui.column(this)
        column.addView(Ui.text(this, intent.getStringExtra(TITLE) ?: if (single) "Wybierz element" else "Dodaj kafelki", 28f), Ui.wide(this, 16))
        search = EditText(this).apply {
            hint = "Szukaj"
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.MUTED)
            isSingleLine = true
            background = Ui.round(context, Ui.CARD, 26)
            setPadding(Ui.dp(context, 20), 0, Ui.dp(context, 20), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) = filter()
            })
        }
        column.addView(search, Ui.wide(this, 12, Ui.dp(this, 52)))
        empty = Ui.text(this, "", 16f, Ui.MUTED)
        column.addView(empty, Ui.wide(this, 24))
        val list = ListView(this)
        list.adapter = adapter
        list.emptyView = empty
        list.setOnItemClickListener { _, _, position, _ ->
            val id = shown[position].id
            if (single) {
                finishWith(listOf(id))
                return@setOnItemClickListener
            }
            if (!chosen.remove(id)) chosen.add(id)
            adapter.notifyDataSetChanged()
            showCount()
        }
        column.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        add = Ui.button(this, "", accent = true) { finishWith(chosen) }
        column.addView(add, Ui.wide(this, 8).apply { bottomMargin = Ui.dp(this@SelectActivity, 12) })
        SettingsActivity.insets(this, column)
        setContentView(column)
        showCount()
    }

    override fun onStart() {
        super.onStart()
        app.ha.addListener(onStatus)
        empty.text = if (app.prefs.configured) "Łączę z Home Assistant…"
        else "Najpierw podaj adres i token w ustawieniach launchera."
        filter()
        if (app.ha.status == HaClient.Status.ONLINE) load()
        app.hold()
    }

    override fun onStop() {
        app.ha.removeListener(onStatus)
        app.release()
        super.onStop()
    }

    private fun load() = app.entities.loadCatalog { error ->
        empty.text = if (error == null) "Nic nie pasuje" else "Nie można pobrać listy: $error"
        filter()
    }

    private fun finishWith(ids: Collection<String>) {
        setResult(RESULT_OK, Intent().putExtra(IDS, ids.toTypedArray()))
        finish()
    }

    private fun showCount() {
        // Zmiana wcześniejszego wyboru może też oznaczać „nic”
        val change = intent.hasExtra(CHOSEN)
        add.visibility = if (chosen.isEmpty() && !change) View.GONE else View.VISIBLE
        add.text = if (change) "Zapisz (${chosen.size})" else "Dodaj na pulpit (${chosen.size})"
    }

    private fun filter() {
        val query = Search.normalize(search.text.toString())
        shown = app.entities.catalog
            .filter { query.isEmpty() || Search.normalize(it.name).contains(query) || it.id.contains(query) }
            // Czujników jest zwykle najwięcej, więc trafiają na koniec
            .sortedBy { it.domain == "sensor" || it.domain == "binary_sensor" }
        adapter.notifyDataSetChanged()
    }

    companion object {
        const val IDS = "ids"

        /** Własny nagłówek i encje zaznaczone na początku. */
        const val TITLE = "title"
        const val CHOSEN = "chosen"

        /** Wybór jednej encji, od razu po dotknięciu. */
        const val SINGLE = "single"
    }
}
