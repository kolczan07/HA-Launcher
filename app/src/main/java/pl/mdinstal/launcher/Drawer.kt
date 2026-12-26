package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import kotlin.math.abs

/** Lista aplikacji z grupami i wspólną wyszukiwarką telefonu i domu. */
@SuppressLint("ViewConstructor")
class Drawer(
    context: Context,
    private val app: App,
    private val rows: EntityRows,
    private val open: (AppItem) -> Unit,
    private val hold: (View, AppItem) -> Unit,
    private val editGroup: (String?) -> Unit,
) : LinearLayout(context) {
    private var shown: List<AppItem> = emptyList()
    private var group: String? = null
    private var found: List<EntityRows.Row> = emptyList()
    private val home = Ui.column(context)
    private val chips = Ui.row(context)
    private val chipBar = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(chips)
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            (convertView ?: Ui.appIcon(context, label = true)).also { Ui.bind(it, shown[position]) }
    }

    private val search = EditText(context).apply {
        hint = "Szukaj w telefonie i domu"
        textSize = 17f
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.MUTED)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        background = Ui.round(context, Ui.FIELD, 26)
        setPadding(Ui.dp(context, 20), 0, Ui.dp(context, 20), 0)
    }

    private val grid = GridView(context).apply {
        numColumns = 4
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        setPadding(0, Ui.dp(context, 8), 0, Ui.dp(context, 24))
        setOnItemClickListener { _, _, position, _ -> open(shown[position]) }
        setOnItemLongClickListener { _, view, position, _ ->
            hold(view, shown[position])
            true
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.SHEET)
        isClickable = true
        visibility = View.GONE
        addView(search, Ui.wide(context, 12, Ui.dp(context, 52)))
        addView(chipBar, Ui.wide(context, 10))
        addView(home, Ui.wide(context))
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        grid.adapter = adapter
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                filter()
                findHome()
            }
        })
        // Enter otwiera pierwszą aplikację; domem steruje się tylko dotykiem
        search.setOnEditorActionListener { _, _, _ ->
            shown.firstOrNull()?.takeIf { search.text.isNotBlank() }?.let(open)
            true
        }
    }

    private var closing = false
    val isOpen: Boolean get() = visibility == View.VISIBLE && !closing
    var onToggle: (Boolean) -> Unit = {}

    /** Po zmianie aplikacji albo grup. */
    fun refresh() {
        val groups = app.prefs.groups
        if (group !in groups) group = null
        chips.removeAllViews()
        fun chip(label: String, active: Boolean, click: () -> Unit) = Ui.button(context, label, active, click).also {
            val size = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            size.marginEnd = Ui.dp(context, 8)
            chips.addView(it, size)
        }
        // Bez grup nie ma czego odejmować, więc zostają wszystkie aplikacje
        chip(if (groups.isEmpty()) "Wszystkie" else "Nieprzypisane", group == null) { choose(null) }
        groups.keys.forEach { name ->
            chip(name, group == name) { choose(name) }.setOnLongClickListener {
                editGroup(name)
                true
            }
        }
        chip("+ Grupa", false) { editGroup(null) }
        filter()
    }

    fun choose(name: String?) {
        group = name
        refresh()
        grid.setSelection(0)
    }

    /** Sąsiednia grupa po przesunięciu w bok; na końcach nic się nie dzieje. */
    private fun turn(way: Int) {
        val tabs = listOf<String?>(null) + app.prefs.groups.keys
        val next = tabs.indexOf(group) + way
        if (next !in tabs.indices) return
        choose(tabs[next])
        grid.translationX = way * width * 0.35f
        grid.alpha = 0f
        grid.animate().translationX(0f).alpha(1f).setDuration(320).setInterpolator(DecelerateInterpolator(2f)).start()
        // Wybrana grupa mogła być poza ekranem
        chipBar.post { chips.getChildAt(next)?.let { chipBar.smoothScrollTo(it.left - (chipBar.width - it.width) / 2, 0) } }
    }

    // Nie więcej: powyżej tego progu lista zaczyna przewijanie i nie oddaje już gestu
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    /** W bok zmienia grupę, a w dół od początku listy wraca na pulpit. */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                // Pasek grup przewija się sam, a przy szukaniu grup nie ma
                if (downY < grid.top || search.text.isNotBlank()) return false
                val dx = event.x - downX
                val dy = event.y - downY
                if (abs(dx) > slop && abs(dx) > abs(dy) * 1.5f) {
                    turn(if (dx < 0) 1 else -1)
                    return true
                }
                if (dy > slop && dy > abs(dx) * 1.5f && !grid.canScrollVertically(-1)) {
                    hide()
                    return true
                }
            }
        }
        return false
    }

    // Reszta przechwyconego gestu nie robi już nic więcej
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent) = true

    private fun filter() {
        val query = search.text.toString()
        chipBar.visibility = if (query.isBlank()) View.VISIBLE else View.GONE
        val groups = app.prefs.groups
        fun members(keys: List<String>) = keys.mapNotNull { app.apps[it]?.key }.toSet()
        val name = group
        shown = when {
            // Szukanie zawsze obejmuje wszystkie aplikacje
            query.isNotBlank() -> app.apps.search(query)
            name != null -> members(groups[name].orEmpty()).let { own -> app.apps.all.filter { it.key in own } }
            else -> members(groups.values.flatten()).let { taken -> app.apps.all.filter { it.key !in taken } }
        }
        adapter.notifyDataSetChanged()
    }

    private fun findHome() {
        val query = search.text.toString()
        val ids = if (query.isBlank()) emptyList() else app.entities.catalog
            .mapNotNull { entity -> Search.rank(entity.name, query)?.let { it to entity.id } }
            .sortedBy { it.first }
            .take(LIMIT)
            .map { it.second }
        if (ids == found.map { it.id }) return
        home.removeAllViews()
        found = ids.map { rows.create(it) }
        if (ids.isNotEmpty()) home.addView(Ui.text(context, "Dom", 13f, Ui.MUTED), Ui.wide(context, 12))
        found.forEach { home.addView(it.view, Ui.wide(context, 6)) }
        app.entities.watch("szukaj", ids.toSet())
        update()
    }

    /** Pobiera encje domu, bo ich nazwy i lista mogły się zmienić. */
    fun loadHome() {
        if (isOpen && app.ha.status == HaClient.Status.ONLINE) app.entities.loadCatalog { findHome() }
    }

    /** Świeże stany z HA. */
    fun update() = found.forEach { row ->
        row.update(app.entities[row.id] ?: app.entities.catalog.firstOrNull { it.id == row.id })
    }

    fun show(keyboard: Boolean = false) {
        if (!isOpen) {
            refresh()
            grid.setSelection(0)
            visibility = View.VISIBLE
            onToggle(true)
            if (!closing) {
                translationY = height * 0.5f
                alpha = 0f
            }
            closing = false
            animate().cancel()
            animate().translationY(0f).alpha(1f).setDuration(OPEN).setInterpolator(DecelerateInterpolator(2f))
                .withEndAction(null).start()
            loadHome()
        }
        if (keyboard) {
            search.requestFocus()
            post { context.getSystemService(InputMethodManager::class.java).showSoftInput(search, 0) }
        }
    }

    /** Bez animacji przy otwieraniu aplikacji i przeciąganiu ikony, gdy pulpit musi być widoczny od razu. */
    fun hide(animated: Boolean = true) {
        if (!isOpen) return
        closing = true
        animate().cancel()
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        search.clearFocus()
        onToggle(false)
        if (animated) {
            animate().translationY(height * 0.5f).alpha(0f).setDuration(CLOSE)
                .setInterpolator(AccelerateInterpolator(1.4f)).withEndAction(::closed).start()
        } else {
            closed()
        }
    }

    private fun closed() {
        // Lista mogła zostać otwarta ponownie w trakcie zamykania
        if (!closing) return
        visibility = View.GONE
        closing = false
        search.setText("")
    }

    private companion object {
        /** Więcej wierszy zasłoniłoby aplikacje przy otwartej klawiaturze. */
        const val LIMIT = 3

        /** Czas wysuwania i chowania w milisekundach. */
        const val OPEN = 420L
        const val CLOSE = 280L
    }
}
