package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** Lista aplikacji z grupami i wspólną wyszukiwarką telefonu i domu. */
@SuppressLint("ViewConstructor")
class Drawer(
    context: Context,
    private val app: App,
    private val rows: EntityRows,
    private val open: (AppItem, View?) -> Unit,
    private val hold: (View, AppItem) -> Unit,
    private val editGroup: (String?) -> Unit,
) : LinearLayout(context) {
    /** Jedna siatka ikon: grupa albo wyniki szukania. */
    private inner class Page {
        var items: List<AppItem> = emptyList()
            set(value) {
                // Bez zmian nie ma czego rysować od nowa
                if (value == field) return
                field = value
                adapter.notifyDataSetChanged()
            }

        private val adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (convertView ?: Ui.appIcon(context, label = true)).also { Ui.bind(it, items[position]) }
        }

        val grid = GridView(context).also {
            it.numColumns = 4
            it.isVerticalScrollBarEnabled = false
            it.clipToPadding = false
            // Przewijane ikony rozpływają się przy krawędzi, zamiast ucinać się pod zakładkami
            it.isVerticalFadingEdgeEnabled = true
            it.setFadingEdgeLength(Ui.dp(context, 36))
            it.setPadding(0, Ui.dp(context, 8), 0, Ui.dp(context, 24))
            it.adapter = adapter
            it.setOnItemClickListener { _, view, position, _ -> open(items[position], view) }
            it.setOnItemLongClickListener { _, view, position, _ ->
                hold(view, items[position])
                true
            }
        }
    }

    /** Grupy w kolejności zakładek; null: aplikacje bez grupy. */
    private var tabs: List<String?> = emptyList()
    private var pages: List<Page> = emptyList()
    private val pager = Pager(context)
    private val results = Page()
    private val body = FrameLayout(context)
    private var found: List<EntityRows.Row> = emptyList()
    private val home = Ui.column(context)
    private val chips = Ui.row(context)
    private val chipBar = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(Ui.dp(context, 28))
        addView(chips)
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

    init {
        orientation = VERTICAL
        // Lekko przezroczyste; jasne tło mniej, żeby ciemne napisy były czytelne
        setBackgroundColor(Themes.alpha(Ui.SHEET, if (Ui.light) 0xDC else 0xC4))
        isClickable = true
        // Niewidoczna, ale rozłożona: otwarcie nie buduje już ikon w trakcie ruchu
        visibility = View.INVISIBLE
        addView(search, Ui.wide(context, 12, Ui.dp(context, 52)))
        addView(chipBar, Ui.wide(context, 10))
        addView(home, Ui.wide(context))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        body.addView(pager)
        body.addView(results.grid)
        results.grid.visibility = View.GONE
        pager.onPage = { mark(slide = true) }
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
            results.items.firstOrNull()?.takeIf { search.text.isNotBlank() }?.let { open(it, null) }
            true
        }
    }

    /** Otwarta albo właśnie się otwiera. */
    var isOpen = false
        private set

    /** Wysunięcie od 0 do 1; pulpit przenika się z listą według tej samej wartości. */
    var onProgress: (Float) -> Unit = {}
    private val spring = Spring(::place, ::rested)
    private var held = false
    private var pullStart = 0f
    var onToggle: (Boolean) -> Unit = {}

    /** Po zmianie aplikacji albo grup. */
    fun refresh() {
        val groups = app.prefs.groups
        val fresh = listOf<String?>(null) + groups.keys
        if (fresh != tabs) {
            val current = tabs.getOrNull(pager.page)
            tabs = fresh
            pages = fresh.map { Page() }
            pager.removeAllViews()
            pages.forEach { pager.addView(it.grid) }
            pager.show(fresh.indexOf(current).coerceAtLeast(0), animate = false)
            buildChips()
        }
        fun members(keys: List<String>) = keys.mapNotNull { app.apps[it]?.key }.toSet()
        val hidden = members(app.prefs.hidden.toList())
        val visible = app.apps.all.filter { it.key !in hidden }
        tabs.forEachIndexed { index, name ->
            pages[index].items = if (name != null) {
                members(groups[name].orEmpty()).let { own -> visible.filter { it.key in own } }
            } else {
                members(groups.values.flatten()).let { taken -> visible.filter { it.key !in taken } }
            }
        }
        filter()
    }

    private fun buildChips() {
        chips.removeAllViews()
        fun chip(label: String, click: () -> Unit) = Ui.button(context, label, false, click).also {
            val size = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            size.marginEnd = Ui.dp(context, 8)
            chips.addView(it, size)
        }
        tabs.forEachIndexed { index, name ->
            // Bez grup nie ma czego odejmować, więc zostają wszystkie aplikacje
            val label = name ?: if (tabs.size == 1) "Wszystkie" else "Nieprzypisane"
            val view = chip(label) { turn(index) }
            if (name != null) view.setOnLongClickListener {
                editGroup(name)
                true
            }
        }
        chip("+ Grupa") { editGroup(null) }
        mark(slide = false)
    }

    /** Wyróżnia zakładkę otwartej grupy; [slide]: przewija do niej pasek. */
    private fun mark(slide: Boolean) {
        tabs.indices.forEach { index ->
            val active = index == pager.page
            val chip = chips.getChildAt(index) as TextView
            if (chip.isSelected == active) return@forEach
            chip.isSelected = active
            chip.setTextColor(if (active) Ui.ON_ACCENT else Ui.TEXT)
            chip.background = Ui.pressable(context, if (active) Ui.ACCENT else Ui.FIELD, 24)
        }
        if (slide) chips.getChildAt(pager.page)?.let {
            chipBar.smoothScrollTo(it.left - (chipBar.width - it.width) / 2, 0)
        }
    }

    private fun turn(index: Int) {
        pager.show(index)
        mark(slide = true)
    }

    fun choose(name: String?) {
        refresh()
        turn(tabs.indexOf(name).coerceAtLeast(0))
    }

    // Nie więcej: powyżej tego progu lista zaczyna przewijanie i nie oddaje już gestu
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    /** Chowająca się lista nie blokuje już dotyku pulpitu. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean = isOpen && super.dispatchTouchEvent(event)

    /** W dół od początku listy wraca na pulpit; ruch w bok obsługuje [pager]. */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                pulling = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (downY < body.top || search.text.isNotBlank()) return false
                val dx = event.x - downX
                val dy = event.y - downY
                if (dy > slop && dy > abs(dx) * 1.5f && pages.getOrNull(pager.page)?.grid?.canScrollVertically(-1) != true) {
                    pulling = true
                    tracker = VelocityTracker.obtain()
                    downY = event.y
                    beginPull()
                    return true
                }
            }
        }
        return false
    }

    private var pulling = false
    private var tracker: VelocityTracker? = null

    /** Dalszy ciąg pociągnięcia w dół. */
    @SuppressLint("ClickableViewAccessibility", "Recycle")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!pulling) return true
        tracker?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> pull(downY - event.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pulling = false
                tracker?.computeCurrentVelocity(1000)
                endPull(tracker?.yVelocity ?: 0f)
                tracker?.recycle()
                tracker = null
            }
        }
        return true
    }

    private fun filter() {
        val query = search.text.toString()
        chipBar.visibility = if (query.isBlank()) View.VISIBLE else View.GONE
        // Szukanie obejmuje wszystkie grupy, ale nie ukryte aplikacje
        val hidden = app.prefs.hidden.mapNotNull { app.apps[it]?.key }.toSet()
        results.items = if (query.isBlank()) emptyList() else app.apps.search(query).filter { it.key !in hidden }
        results.grid.visibility = if (query.isBlank()) View.GONE else View.VISIBLE
        pager.visibility = if (query.isBlank()) View.VISIBLE else View.INVISIBLE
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

    /** Droga palca, po której lista jest całkiem otwarta. */
    private val reach: Float get() = (height * 0.38f).coerceAtLeast(1f)

    private fun place(value: Float) {
        val progress = value.coerceIn(0f, 1f)
        // Tło stoi, a treść podjeżdża tylko kawałek, tak jak w pasku powiadomień
        val shift = (1 - progress) * height * 0.14f
        for (i in 0 until childCount) getChildAt(i).translationY = shift
        // Zaczyna być widoczna dopiero nad rozmytym pulpitem, żeby ikony się nie nakładały
        alpha = ((progress - 0.2f) / 0.55f).coerceIn(0f, 1f)
        onProgress(progress)
    }

    private fun rested() {
        if (held) return
        // Praca z siecią i układem dopiero po zakończeniu ruchu
        if (isOpen) loadHome() else closed()
    }

    private fun prepare() {
        if (visibility != View.VISIBLE) {
            spring.jump(0f)
            visibility = View.VISIBLE
        }
        isOpen = true
    }

    /** Początek przeciągania palcem, w górę z pulpitu albo w dół z listy. */
    fun beginPull() {
        prepare()
        held = true
        pullStart = spring.value
    }

    /** [distance]: droga palca w górę w pikselach. */
    fun pull(distance: Float) {
        if (held) spring.go((pullStart + distance / reach).coerceIn(0f, 1f), FOLLOW)
    }

    /** Puszczenie palca; [speed] dodatnia w dół, w pikselach na sekundę. */
    fun endPull(speed: Float) {
        // Przycisk ekranu głównego mógł schować listę w trakcie gestu
        if (!held) return
        held = false
        val fling = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 6
        val open = when {
            speed < -fling -> true
            speed > fling -> false
            else -> spring.target > 0.4f
        }
        if (open) settle(true) else hide()
    }

    private fun settle(open: Boolean) {
        onToggle(open)
        spring.go(if (open) 1f else 0f, SETTLE)
    }

    fun show(keyboard: Boolean = false) {
        if (!isOpen) {
            prepare()
            settle(true)
        }
        if (keyboard) {
            search.requestFocus()
            post { context.getSystemService(InputMethodManager::class.java).showSoftInput(search, 0) }
        }
    }

    /** Bez animacji przy otwieraniu aplikacji i przeciąganiu ikony, gdy pulpit musi być widoczny od razu. */
    fun hide(animated: Boolean = true) {
        if (!isOpen) return
        isOpen = false
        held = false
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        search.clearFocus()
        if (animated) {
            settle(false)
        } else {
            onToggle(false)
            closed()
        }
    }

    private fun closed() {
        spring.jump(0f)
        visibility = View.INVISIBLE
        if (search.text.isNotEmpty()) search.setText("")
        pages.forEach { it.grid.setSelection(0) }
    }

    private companion object {
        /** Więcej wierszy zasłoniłoby aplikacje przy otwartej klawiaturze. */
        const val LIMIT = 3

        /** Jak szybko lista dogania palec i jak szybko dojeżdża po puszczeniu. */
        const val FOLLOW = 36f
        const val SETTLE = 19f
    }
}
