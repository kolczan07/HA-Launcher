package pl.mdinstal.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** Wybór encji z Home Assistanta dla jednej sekcji panelu. */
class SelectActivity : Activity() {
    private val app get() = application as App
    private lateinit var group: Group
    private lateinit var search: EditText
    private lateinit var empty: TextView
    private var all: List<Entity> = emptyList()
    private var hidden: Set<String> = emptySet()
    private var shown: List<Entity> = emptyList()
    private val onStatus = HaClient.Listener { if (it == HaClient.Status.ONLINE && all.isEmpty()) load() }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? TextView) ?: Ui.text(this@SelectActivity, "", 16f).apply {
                minHeight = Ui.dp(context, 60)
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val entity = shown[position]
            val selected = entity.id in app.prefs.selection(group)
            view.text = "${if (selected) "✓  " else ""}${entity.name}\n${entity.id}"
            view.setTextColor(if (selected) Ui.ACCENT else Ui.TEXT)
            return view
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        group = Group.entries.firstOrNull { it.key == intent.getStringExtra(EXTRA) } ?: Group.LIGHTS
        val column = Ui.column(this)
        column.addView(Ui.text(this, group.title, 28f), Ui.wide(this, 16))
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
            val selected = app.prefs.selection(group)
            app.prefs.setSelection(group, if (id in selected) selected - id else selected + id)
            adapter.notifyDataSetChanged()
        }
        column.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        SettingsActivity.insets(this, column)
        setContentView(column)
    }

    override fun onStart() {
        super.onStart()
        app.ha.addListener(onStatus)
        empty.text = if (app.prefs.configured) "Łączę z Home Assistant…" else "Najpierw podaj adres i token."
        app.hold()
        if (app.ha.status == HaClient.Status.ONLINE && all.isEmpty()) load()
    }

    override fun onStop() {
        app.ha.removeListener(onStatus)
        app.release()
        super.onStop()
    }

    private fun load() {
        app.ha.command(JSONObject().put("type", "config/entity_registry/list")) { registry ->
            // Ukryte i diagnostyczne encje tylko zaśmiecałyby listę
            hidden = objects(registry.result)
                .filter { !it.isNull("hidden_by") || it.optString("entity_category") == "diagnostic" }
                .map { it.optString("entity_id") }
                .toSet()
            app.ha.command(JSONObject().put("type", "get_states")) { reply ->
                if (!reply.ok) {
                    empty.text = "Nie można pobrać listy: ${reply.error}"
                    return@command
                }
                all = objects(reply.result).map {
                    Entity(
                        it.optString("entity_id"), it.optString("state"),
                        it.optJSONObject("attributes") ?: JSONObject(),
                    )
                }
                empty.text = "Nic nie pasuje"
                filter()
            }
        }
    }

    private fun objects(result: Any?): List<JSONObject> {
        val array = result as? JSONArray ?: return emptyList()
        return (0 until array.length()).map { array.getJSONObject(it) }
    }

    private fun filter() {
        val query = HomeLayout.normalize(search.text.toString())
        val selected = app.prefs.selection(group)
        shown = all
            .filter { it.domain in group.domains && (it.id !in hidden || it.id in selected) }
            .filter { query.isEmpty() || HomeLayout.normalize(it.name).contains(query) || it.id.contains(query) }
            .sortedWith(
                compareBy<Entity> { it.id !in selected }
                    .thenBy { group.domains.indexOf(it.domain) }
                    .thenBy { it.name.lowercase() }
            )
        adapter.notifyDataSetChanged()
    }

    companion object {
        private const val EXTRA = "group"

        fun intent(context: Context, group: Group): Intent =
            Intent(context, SelectActivity::class.java).putExtra(EXTRA, group.key)
    }
}
