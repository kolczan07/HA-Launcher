package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Ekran główny telefonu: strony pulpitu, dok, foldery i lista aplikacji. */
class MainActivity : Activity() {
    private val app get() = application as App
    private val board get() = app.board

    private lateinit var root: FrameLayout
    private lateinit var desktop: LinearLayout
    private lateinit var workspace: Workspace
    private lateinit var dots: PageDots
    private lateinit var dock: CellLayout
    private lateinit var dropBar: LinearLayout
    private lateinit var dropRemove: DropIcon
    private lateinit var dropUninstall: DropIcon
    private var bubble: PopupWindow? = null
    private lateinit var folder: FolderView
    private lateinit var drawer: Drawer
    private lateinit var rows: EntityRows
    private lateinit var widgets: Widgets
    private var resize: ResizeOverlay? = null
    private var tiles: List<Tile> = emptyList()
    private var chats: List<Chat.Card> = emptyList()
    private var openChat: (() -> Unit)? = null
    private var dialog: Sheet? = null
    private var look = 0
    private var before: Map<Int, Item> = emptyMap()

    /** Trwające przeciąganie. [folder]: numer folderu, z którego pochodzi aplikacja. */
    private class Drag(val item: Item, val view: View, val folder: Int, val fromDrawer: Boolean) {
        var startX = Float.NaN
        var startY = 0f
        var moved = false
    }

    private var drag: Drag? = null
    private var edge = 0
    private val turnPage = object : Runnable {
        override fun run() {
            if (edge == 0 || drag == null) return
            workspace.show(workspace.page + edge)
            root.postDelayed(this, 900)
        }
    }

    /** Lista aplikacji, z której powstał obecny pulpit. */
    private var drawn: List<AppItem>? = null

    private val onApps: () -> Unit = {
        drawn = app.apps.all
        firstRun()
        // W trakcie przeciągania pulpit odświeży się po upuszczeniu
        if (drag == null) render()
        drawer.refresh()
    }
    private val onEntities = Entities.Listener { updateTiles() }
    private val onStatus = HaClient.Listener { status ->
        updateTiles()
        if (status == HaClient.Status.ONLINE) {
            drawer.loadHome()
            findWeather()
            loadMusic()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        app.refreshColors()
        Themes.style(this, home = true)
        look = Themes.version
        super.onCreate(savedInstanceState)
        widgets = Widgets(this) { item ->
            val placed = board.add(item, workspace.page) != null
            if (placed) changed() else toast("Brak miejsca na pulpicie")
            placed
        }
        widgets.pending = savedInstanceState?.getInt(PENDING) ?: 0
        rows = EntityRows(this, app, ::camera)
        buildDesktop()
        buildDropBar()
        folder = FolderView(
            this, app.apps, ::open,
            hold = { view, item, key -> startDrag(view, Item(0, Type.APP, key = key), folder = item.id) },
            rename = { item, name ->
                board.rename(item.id, name)
                app.saveBoard()
                if (drag == null) render()
            },
        )
        drawer = Drawer(
            this, app, rows, ::open,
            hold = { view, item -> startDrag(view, Item(0, Type.APP, key = item.key), fromDrawer = true) },
            editGroup = ::editGroup,
        )
        drawer.onToggle = ::barIcons
        drawer.onProgress = ::recede
        root = FrameLayout(this).apply {
            addView(desktop)
            addView(folder)
            addView(drawer)
            addView(
                dropBar,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP
                ),
            )
            setOnDragListener { _, event -> onDrag(event) }
        }
        applyInsets()
        setContentView(root)
        render()
        workspace.show(board.main, animate = false)
    }

    /** Pulpit rozmywa się i przygasa pod listą aplikacji, jak pod paskiem powiadomień. */
    private fun recede(value: Float) {
        val gone = (value / 0.65f).coerceAtMost(1f)
        WeatherScene.paused = value > 0f
        // Bez rozmycia (Android 10 i 11) ostre ikony przeszkadzałyby pod listą, więc pulpit znika cały
        desktop.alpha = 1 - gone * gone * (if (Build.VERSION.SDK_INT >= 31) 0.25f else 1f)
        desktop.scaleX = 1 - 0.06f * value
        desktop.scaleY = 1 - 0.06f * value
        if (Build.VERSION.SDK_INT >= 31) {
            val radius = gone * Ui.dp(this, 24)
            desktop.setRenderEffect(
                if (radius < 1f) null else RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.DECAL)
            )
        }
    }

    private fun buildDesktop() {
        workspace = Workspace(this)
        workspace.onSwipeUp = { perform(Gesture.UP) }
        workspace.onPullStart = {
            val list = app.prefs.gesture(Gesture.UP) == GestureAction.DRAWER
            if (list) drawer.beginPull()
            list
        }
        workspace.onPull = { drawer.pull(it) }
        workspace.onPullEnd = { drawer.endPull(it) }
        workspace.onSwipeDown = { perform(Gesture.DOWN) }
        workspace.onPage = ::showDots
        dots = PageDots(this)
        workspace.onScroll = { dots.set(workspace.childCount, it) }
        val pill = Ui.row(this).apply {
            background = Ui.pressable(context, Ui.CARD, 27)
            setPadding(Ui.dp(context, 18), 0, Ui.dp(context, if (Ui.pixel) 6 else 18), 0)
            val size = Ui.dp(context, 22)
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_search)
                imageTintList = ColorStateList.valueOf(Ui.MUTED)
            }, size, size)
            addView(Ui.text(context, "Szukaj w telefonie i domu", 15f, Ui.MUTED).apply {
                setPadding(Ui.dp(context, 12), 0, 0, 0)
            }, Ui.stretch())
            if (Ui.pixel) addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_chat)
                imageTintList = ColorStateList.valueOf(Ui.ACCENT)
                val inner = Ui.dp(context, 12)
                setPadding(inner, inner, inner, inner)
                contentDescription = "Asystent domu"
                setOnClickListener { showChat(0) }
            }, Ui.dp(context, 48), Ui.dp(context, 48))
            setOnClickListener { drawer.show(keyboard = true) }
        }
        dock = CellLayout(this, Board.DOCK)
        desktop = Desktop(this, workspace).apply {
            addView(workspace, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(dots, Ui.wide(context, 0, Ui.dp(context, 20)))
            if (Ui.pixel) {
                addView(dock, Ui.wide(context, 2, Ui.dp(context, 78)))
                addView(pill, Ui.wide(context, 4, Ui.dp(context, 54)).apply {
                    marginStart = Ui.dp(context, 8)
                    marginEnd = marginStart
                    bottomMargin = Ui.dp(context, 10)
                })
            } else {
                addView(pill, Ui.wide(context, 2, Ui.dp(context, 48)))
                addView(dock, Ui.wide(context, 6, Ui.dp(context, 78)))
            }
        }
    }

    private fun buildDropBar() {
        dropRemove = DropIcon(this, R.drawable.ic_minus, "Usuń", 0xFF202124.toInt())
        dropUninstall = DropIcon(this, R.drawable.ic_delete, "Odinstaluj", 0xFFD93025.toInt())
        dropBar = Ui.row(this).apply {
            gravity = Gravity.CENTER
            addView(dropRemove)
            addView(dropUninstall)
            // INVISIBLE, żeby pasek miał już rozmiar w chwili rozpoczęcia przeciągania
            visibility = View.INVISIBLE
        }
    }

    private fun applyInsets() {
        // Przy trzech przyciskach system dokłada pod nimi własne tło
        window.isNavigationBarContrastEnforced = false
        val side = Ui.dp(this, 10)
        fun apply(left: Int, top: Int, right: Int, bottom: Int, keyboard: Int) {
            desktop.setPadding(left + side, top, right + side, bottom)
            folder.setPadding(left + side * 2, top, right + side * 2, maxOf(bottom, keyboard))
            drawer.setPadding(left + side, top, right + side, maxOf(bottom, keyboard))
            dropBar.setPadding(left, top, right, 0)
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                apply(bars.left, bars.top, bars.right, bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom)
            } else {
                @Suppress("DEPRECATION")
                apply(
                    insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom, 0,
                )
            }
            insets
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            root.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(PENDING, widgets.pending)
    }

    override fun onStart() {
        super.onStart()
        app.refreshColors()
        if (look != Themes.version) {
            // Zmiana motywu w ustawieniach; recreate() dokończy cykl życia za nas
            root.post { recreate() }
        }
        Navigation.sync(this)
        widgets.start()
        app.apps.addListener(onApps)
        app.entities.addListener(onEntities)
        app.ha.addListener(onStatus)
        app.entities.onError = { toast(it) }
        app.weather.onReady = ::updateTiles
        app.history.onReady = ::updateTiles
        app.assistant.onChange = ::updateChats
        app.watchDesktop()
        app.hold()
        if (drawn !== app.apps.all) {
            onApps()
        } else {
            // Nic się nie zmieniło: budowanie pulpitu od nowa zacinałoby każdy powrót z aplikacji
            updateTiles()
            updateChats()
            // Ukryte aplikacje mogły się zmienić w ustawieniach
            drawer.refresh()
        }
        enter()
    }

    override fun onStop() {
        widgets.stop()
        app.apps.removeListener(onApps)
        app.entities.removeListener(onEntities)
        app.ha.removeListener(onStatus)
        app.entities.onError = null
        app.weather.onReady = {}
        app.history.onReady = {}
        app.assistant.onChange = {}
        dialog?.closeNow()
        dialog = null
        bubble?.dismiss()
        bubble = null
        app.release()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Przycisk ekranu głównego zawsze wraca na stronę główną
        endResize()
        drawer.hide()
        folder.hide()
        workspace.show(board.main)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Przejście w tryb nocny przy otwartym pulpicie
        app.refreshColors()
        if (look != Themes.version) root.post { recreate() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Launcher się nie zamyka
        when {
            resize != null -> endResize()
            drawer.isOpen -> drawer.hide()
            folder.isOpen -> folder.hide()
            else -> workspace.show(board.main)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        when (requestCode) {
            Widgets.REQUEST_BIND, Widgets.REQUEST_CONFIGURE -> widgets.onResult(requestCode, resultCode == RESULT_OK)
            REQUEST_TILES -> {
                val ids = data?.getStringArrayExtra(SelectActivity.IDS) ?: return
                val added = ids.count { board.add(Item(0, Type.TILE, w = 2, key = it), workspace.page) != null }
                if (added < ids.size) toast("Zabrakło miejsca, pominięto: ${ids.size - added}")
                changed()
            }
        }
    }

    // Układ pulpitu

    private fun firstRun() {
        if (app.prefs.board.isNotEmpty() || app.apps.all.isEmpty()) return
        board.add(Item(0, Type.CLOCK, w = Board.COLS, h = 2))
        app.apps.defaultDock().take(Board.DOCK_COLS).forEachIndexed { index, key ->
            board.drop(Item(0, Type.APP, key = key), Board.DOCK, index, 0)
        }
        app.saveBoard()
    }

    private fun changed() {
        val move = board.closeGaps()
        // Zniknięcie pustej strony po lewej przesuwa numery pozostałych
        val here = move(workspace.page)
        before = before.mapValues { it.value.copy(page = move(it.value.page)) }
        app.saveBoard()
        render()
        if (here != workspace.page) workspace.show(here, animate = false)
    }

    private fun insertLeft(): Boolean {
        if (!board.insertLeft()) return false
        before = before.mapValues { (_, item) -> if (item.page < 0) item else item.copy(page = item.page + 1) }
        workspace.insertLeft(page(0))
        return true
    }

    private fun addLeft() {
        if (!insertLeft()) {
            toast("Nie da się dodać więcej ekranów")
            return
        }
        app.saveBoard()
        workspace.show(0)
        toast("Dodaj tu coś, bo pusty ekran sam zniknie")
    }

    private fun page(index: Int) = CellLayout(this, index).apply {
        setOnLongClickListener {
            desktopMenu(it as CellLayout)
            true
        }
        onDoubleTap = { perform(Gesture.DOUBLE) }
    }

    private fun layouts() = (0 until workspace.childCount).mapNotNull { workspace.cells(it) } + dock

    private fun render() {
        val fresh = ArrayList<Tile>()
        chats = emptyList()
        val pages = board.pageCount
        while (workspace.childCount > pages) workspace.removeViewAt(workspace.childCount - 1)
        while (workspace.childCount < pages) workspace.addView(page(workspace.childCount))
        layouts().forEach { layout ->
            layout.removeAllViews()
            board.on(layout.page).forEach { item ->
                val view = create(item, fresh)
                layout.add(view, item)
                glide(view, layout, before[item.id], item)
            }
        }
        before = board.items.associateBy { it.id }
        tiles = fresh
        updateTiles()
        updateChats()
        if (workspace.page >= pages) workspace.show(pages - 1, animate = false) else showDots()
    }

    /** Element jedzie ze starego miejsca, a nowy albo przeniesiony z innej strony wyskakuje. */
    private fun glide(view: View, layout: CellLayout, old: Item?, now: Item) {
        // Pierwsze rysowanie po starcie ma własną animację całego pulpitu
        if (before.isEmpty() || layout.width == 0) return
        if (old == null || old.page != now.page || old.type != now.type) {
            Ui.pop(view)
            return
        }
        if (old.x == now.x && old.y == now.y) return
        val one = layout.cell(0, 0, 1, 1)
        view.translationX = (old.x - now.x) * one.width().toFloat()
        view.translationY = (old.y - now.y) * one.height().toFloat()
        view.animate().translationX(0f).translationY(0f).setDuration(340)
            .setInterpolator(DecelerateInterpolator(2f)).start()
    }

    /** Powrót na pulpit: całość delikatnie podjeżdża do przodu. */
    private fun enter() {
        if (drawer.isOpen) return
        workspace.scaleX = 0.93f
        workspace.scaleY = 0.93f
        workspace.alpha = 0f
        workspace.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420)
            .setInterpolator(DecelerateInterpolator(2f)).start()
        dock.translationY = Ui.dp(this, 36).toFloat()
        dock.animate().translationY(0f).setDuration(420).setInterpolator(DecelerateInterpolator(2f)).start()
    }

    private fun showDots() {
        val count = workspace.childCount
        if (workspace.width > 0) dots.set(count, workspace.scrollX.toFloat() / workspace.width)
        dots.contentDescription = "Strona ${workspace.page + 1} z $count"
    }

    private fun updateTiles() {
        val online = app.ha.status == HaClient.Status.ONLINE
        tiles.forEach { it.update(app.entities[it.id], online) }
        drawer.update()
    }

    private fun create(item: Item, fresh: MutableList<Tile>): View {
        if (item.type == Type.WIDGET) return widget(item)
        val view: View = when (item.type) {
            Type.APP -> appView(item)
            Type.FOLDER -> folderView(item)
            Type.TILE -> Tiles.create(this, item, app.history).also { fresh += it }.view.apply {
                setOnClickListener { tapTile(item.key, it) }
            }
            Type.CHAT -> Chat.card(this, item, app.assistant).also { chats = chats + it }.view.apply {
                setOnClickListener { showChat(item.id) }
            }
            Type.MUSIC -> MusicCard.create(this, item, app) { toast("Nie udało się: $it") }.also { fresh += it }.view.apply {
                setOnClickListener { openMusic() }
            }
            Type.ROOM -> Tiles.room(this, item).apply { setOnClickListener { openRoom(item) } }
            else -> ClockCard.create(this, item, app.weather) { openWeather(item.key) }.also { fresh += it }.view.apply {
                setOnClickListener { runCatching { startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS)) } }
            }
        }
        Ui.press(view)
        view.setOnLongClickListener {
            startDrag(view, item)
            true
        }
        return view
    }

    private fun appView(item: Item): View = Ui.appIcon(this, label = item.page != Board.DOCK, wallpaper = true).also { view ->
        val found = app.apps[item.key]
        if (found != null) {
            Ui.bind(view, found)
            view.setOnClickListener { open(found, view) }
        } else if (app.apps.all.isNotEmpty()) {
            view.findViewById<ImageView>(R.id.app_icon).apply {
                setImageResource(R.drawable.ic_apps)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
            }
            view.findViewById<TextView>(R.id.app_label).text = "Niedostępna"
            view.alpha = 0.5f
        }
    }

    private fun folderView(item: Item): View = Ui.appIcon(this, label = item.page != Board.DOCK, wallpaper = true).also { view ->
        view.findViewById<ImageView>(R.id.app_icon)
            .setImageDrawable(FolderIcon(item.apps.mapNotNull { app.apps[it]?.icon }))
        view.findViewById<TextView>(R.id.app_label).text = item.name
        view.contentDescription = "Folder ${item.name}"
        view.setOnClickListener { folder.show(item) }
    }

    private fun widget(item: Item): View {
        val content = runCatching { widgets.view(item.key.toInt()) }.getOrNull()
            ?: Ui.text(this, "Widżet niedostępny", 14f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
                background = Ui.round(context, Ui.CARD)
            }
        return HoldFrame(this) { startDrag(it, item) }.apply { addView(content) }
    }

    // Kafelki domu

    /** [from]: dotknięty kafelek; przy nim otwiera się dymek. */
    private fun tapTile(id: String, from: View? = null) {
        val entity = app.entities[id]
        if (app.ha.status != HaClient.Status.ONLINE || entity == null) {
            when {
                !app.prefs.configured -> openSettings(SettingsActivity.Part.HOME)
                app.ha.status == HaClient.Status.ONLINE -> toast(EntityRows.NONE)
                else -> toast("Brak połączenia z Home Assistant")
            }
            return
        }
        when (entity.domain) {
            in EntityRows.TOGGLE -> if (entity.available) app.entities.toggle(entity) else toast(EntityRows.NONE)
            "scene" -> app.entities.service("scene", "turn_on", id)
            "camera" -> camera(entity)
            in EntityRows.DOOR ->
                if (entity.state == "unavailable") toast(EntityRows.NONE) else rows.confirm(entity)
            else -> control(id, from)
        }
    }

    private fun perform(gesture: Gesture) {
        val action = app.prefs.gesture(gesture)
        when {
            action == GestureAction.DRAWER -> drawer.show()
            action == GestureAction.SEARCH -> drawer.show(keyboard = true)
            action == GestureAction.NOTIFICATIONS -> openNotifications()
            action == GestureAction.MUSIC -> openMusic()
            action.startsWith(GestureAction.APP) ->
                app.apps[action.removePrefix(GestureAction.APP)]?.let { open(it) } ?: toast("Aplikacja niedostępna")
            else -> GestureAction.entity(action)?.let { tapTile(it) }
        }
    }

    /** Lista aplikacji zasłania tapetę, więc w jasnym motywie potrzebuje ciemnych ikon paska stanu. */
    private fun barIcons(overSheet: Boolean) {
        if (Build.VERSION.SDK_INT < 30) return
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (overSheet && Ui.light) mask else 0, mask)
    }

    // Pokoje

    private fun withRooms(done: () -> Unit) {
        if (app.entities.rooms.isNotEmpty() && app.entities.catalog.isNotEmpty()) {
            done()
            return
        }
        if (app.ha.status != HaClient.Status.ONLINE) {
            toast("Brak połączenia z Home Assistant")
            return
        }
        app.entities.loadCatalog { error ->
            when {
                isDestroyed -> Unit
                error != null -> toast("Nie udało się: $error")
                else -> done()
            }
        }
    }

    private fun pickRoom() = withRooms {
        val rooms = app.entities.rooms.entries.sortedBy { Search.normalize(it.value) }
        if (rooms.isEmpty()) {
            toast("W Home Assistant nie ma jeszcze obszarów")
            return@withRooms
        }
        Sheet.menu(this, "Dodaj pokój", rooms.map { room ->
            Sheet.Action(R.drawable.ic_room, room.value) {
                val item = Item(0, Type.ROOM, key = room.key, name = room.value)
                if (board.add(item, workspace.page) != null) changed() else toast("Brak miejsca na pulpicie")
            }
        })
    }

    private fun openRoom(item: Item) = withRooms {
        val entities = app.entities.inRoom(item.key)
        if (entities.isEmpty()) {
            toast("Pokój nie ma przypisanych urządzeń")
            return@withRooms
        }
        val made = entities.map { rows.create(it.id) }
        val column = Ui.column(this).apply {
            made.forEach { addView(it.view, Ui.wide(context, 8)) }
        }
        app.entities.watch("pokój", entities.map { it.id }.toSet())
        showLive(item.name, column) {
            made.forEach { row -> row.update(app.entities[row.id] ?: entities.first { it.id == row.id }) }
        }
    }

    // Pogoda przy zegarze

    /** Zegar bez wybranej pogody dostaje pierwszą encję pogody z HA. */
    private fun findWeather() {
        if (board.items.none { it.type == Type.CLOCK && it.key.isEmpty() }) return
        if (app.ha.status != HaClient.Status.ONLINE) return
        app.entities.loadCatalog {
            val found = app.entities.catalog.firstOrNull { it.domain == "weather" }
            if (found == null || isDestroyed || drag != null) return@loadCatalog
            board.items.filter { it.type == Type.CLOCK && it.key.isEmpty() }.forEach { board.setKey(it.id, found.id) }
            changed()
        }
    }

    private fun pickWeather(id: Int) = withRooms {
        val found = app.entities.catalog.filter { it.domain == "weather" }
        if (found.isEmpty()) {
            toast("W Home Assistant nie ma encji pogody")
            return@withRooms
        }
        val keys = found.map { it.id } + NO_WEATHER
        Sheet.choice(this, "Pogoda", found.map { it.name } + "Bez pogody", keys.indexOf(board[id]?.key)) {
            board.setKey(id, keys[it])
            changed()
        }
    }

    private fun openWeather(id: String) {
        val entity = app.entities[id] ?: return
        dialog?.dismiss()
        dialog = Sheet(this, entity.name, ClockCard.forecast(this, entity, app.weather)).also { it.show() }
    }

    // Muzyka

    private fun openMusic() = startActivity(Intent(this, MusicActivity::class.java))

    /** Odtwarzacz na pulpicie potrzebuje listy głośników z HA. */
    private fun loadMusic() {
        if (app.ha.status != HaClient.Status.ONLINE || board.items.none { it.type == Type.MUSIC && it.w > 1 }) return
        app.music.load { if (!isDestroyed) updateTiles() }
    }

    // Asystent

    private fun updateChats() {
        chats.forEach { it.update() }
        openChat?.invoke()
    }

    private fun showChat(id: Int) {
        if (!app.prefs.configured) {
            openSettings(SettingsActivity.Part.HOME)
            return
        }
        dialog?.dismiss()
        val (sheet, update) = Chat.open(this, app.assistant) { board[id]?.key.orEmpty() }
        dialog = sheet
        openChat = update
        sheet.setOnDismissListener { if (openChat === update) openChat = null }
    }

    private fun pickAssistant(id: Int) {
        if (app.ha.status != HaClient.Status.ONLINE) {
            toast("Brak połączenia z Home Assistant")
            return
        }
        app.assistant.pipelines { found ->
            if (isDestroyed) return@pipelines
            if (found == null) {
                toast("Nie udało się pobrać listy asystentów")
                return@pipelines
            }
            val all = listOf("" to "Domyślny w Home Assistant") + found
            Sheet.choice(this, "Asystent", all.map { it.second }, all.indexOfFirst { it.first == board[id]?.key }) {
                board.setKey(id, all[it].first)
                changed()
            }
        }
    }

    /** Okno odświeżane przy każdej zmianie stanów. */
    private fun showLive(title: String?, content: View, update: () -> Unit) {
        dialog?.dismiss()
        val listener = Entities.Listener { update() }
        app.entities.addListener(listener)
        update()
        val sheet = Sheet(this, title, content)
        dialog = sheet
        sheet.setOnDismissListener {
            app.entities.removeListener(listener)
            // Następne okno mogło już ustawić swoje encje
            if (dialog === sheet || dialog == null) app.entities.watch("pokój", emptySet())
        }
        sheet.show()
    }

    /** Stan albo sterowanie jedną encją w dymku przy kafelku [from]; bez kafelka, np. z gestu, w oknie od dołu. */
    private fun control(id: String, from: View? = null) {
        val extras = app.entities[id]?.let { EntityExtras(this, app).create(it) }
        val near = from?.takeIf { it.isAttachedToWindow }?.let(::bounds)
        if (near != null && extras == null && id.substringBefore('.') in READ_ONLY) {
            val state = Ui.text(this, "", 16f)
            val name = Ui.text(this, "", 12f, Ui.MUTED)
            val text = Ui.column(this).apply {
                setPadding(Ui.dp(context, 4), 0, Ui.dp(context, 4), 0)
                addView(state)
                addView(name)
            }
            liveBubble({ Bubble.note(root, near, text) }) {
                val entity = app.entities[id]
                state.text = entity?.let { EntityRows.describe(it) } ?: EntityRows.NONE
                name.text = entity?.name ?: id
            }
            return
        }
        val row = rows.create(id)
        if (near != null) {
            // Karta w dymku byłaby ramką w ramce
            row.view.background = null
            row.view.minimumHeight = 0
            val side = Ui.dp(this, 6)
            row.view.setPadding(side, side, side, side)
        }
        val box = Ui.column(this).apply {
            addView(row.view)
            extras?.let { addView(it.view) }
        }
        val update = {
            row.update(app.entities[id])
            extras?.update?.invoke(app.entities[id])
            Unit
        }
        if (near != null) liveBubble({ Bubble.panel(root, near, box) }, update) else showLive(null, box, update)
    }

    /** Dymek odświeżany przy każdej zmianie stanów; [update] przed pokazaniem, żeby znany był rozmiar. */
    private fun liveBubble(show: () -> PopupWindow, update: () -> Unit) {
        bubble?.dismiss()
        val listener = Entities.Listener { update() }
        app.entities.addListener(listener)
        update()
        bubble = show().apply { setOnDismissListener { app.entities.removeListener(listener) } }
    }

    private fun camera(entity: Entity) {
        dialog?.dismiss()
        dialog = CameraDialog.show(this, app, entity)
    }

    // Przeciąganie

    private fun startDrag(view: View, item: Item, folder: Int = 0, fromDrawer: Boolean = false) {
        if (drag != null) return
        val next = Drag(item, view, folder, fromDrawer)
        drag = next
        if (!view.startDragAndDrop(null, View.DragShadowBuilder(view), next, 0)) {
            drag = null
            menu(next)
        }
    }

    private fun onDrag(event: DragEvent): Boolean {
        val current = drag ?: return false
        if (event.localState !== current) return false
        when (event.action) {
            DragEvent.ACTION_DRAG_LOCATION -> {
                if (current.startX.isNaN()) {
                    current.startX = event.x
                    current.startY = event.y
                }
                val distance = hypot(event.x - current.startX, event.y - current.startY)
                if (!current.moved && distance > Ui.dp(this, 14)) beginMove(current)
                if (current.moved) hover(current, event)
            }
            DragEvent.ACTION_DROP -> if (current.moved) finishDrop(current, event)
            DragEvent.ACTION_DRAG_ENDED -> {
                clearMarks()
                drag = null
                current.view.alpha = 1f
                dropBar.animate().alpha(0f).setDuration(140).withEndAction { dropBar.visibility = View.INVISIBLE }.start()
                // Przytrzymanie bez ruchu otwiera menu elementu
                if (current.moved) root.post { changed() } else menu(current)
            }
        }
        return true
    }

    private fun beginMove(current: Drag) {
        current.moved = true
        drawer.hide(animated = false)
        folder.hide()
        current.view.alpha = 0.3f
        dropUninstall.visibility = if (current.item.type == Type.APP) View.VISIBLE else View.GONE
        if (current.fromDrawer) dropRemove.set(R.drawable.ic_close, "Anuluj") else dropRemove.set(R.drawable.ic_minus, "Usuń")
        dropBar.animate().cancel()
        dropBar.visibility = View.VISIBLE
        dropBar.alpha = 0f
        dropBar.animate().alpha(1f).setDuration(200).start()
        // Puste strony po obu stronach; pustą usuwa najbliższe odświeżenie
        insertLeft()
        // Dodatkowa pusta strona na końcu; znika przy najbliższym odświeżeniu, jeśli nic na nią nie trafi
        if (workspace.childCount < Board.MAX_PAGES) {
            workspace.addView(page(workspace.childCount))
            showDots()
        }
    }

    private fun position(view: View): IntArray {
        val base = IntArray(2).also { root.getLocationInWindow(it) }
        val at = IntArray(2).also { view.getLocationInWindow(it) }
        return intArrayOf(at[0] - base[0], at[1] - base[1])
    }

    private fun over(view: View, event: DragEvent): Boolean {
        if (!view.isShown) return false
        val at = position(view)
        return event.x >= at[0] && event.x < at[0] + view.width && event.y >= at[1] && event.y < at[1] + view.height
    }

    /** Strona i pole pod palcem; element jest trzymany za środek. */
    private fun target(item: Item, event: DragEvent): Triple<CellLayout, Int, Int>? {
        val layout = if (over(dock, event)) dock else workspace.cells(workspace.page) ?: return null
        val one = layout.cell(0, 0, 1, 1)
        if (one.isEmpty) return null
        val at = position(layout)
        val w = if (layout === dock) 1 else item.w
        val h = if (layout === dock) 1 else item.h
        val x = ((event.x - at[0]) / one.width() - w / 2f).roundToInt().coerceIn(0, Board.cols(layout.page) - w)
        val y = ((event.y - at[1]) / one.height() - h / 2f).roundToInt().coerceIn(0, Board.rows(layout.page) - h)
        return Triple(layout, x, y)
    }

    private fun hover(current: Drag, event: DragEvent) {
        val remove = over(dropRemove, event)
        val uninstall = over(dropUninstall, event)
        dropRemove.light(remove)
        dropUninstall.light(uninstall)
        val spot = if (remove || uninstall) null else target(current.item, event)
        val w = if (spot?.first === dock) 1 else current.item.w
        val h = if (spot?.first === dock) 1 else current.item.h
        layouts().forEach {
            it.highlight(if (spot != null && it === spot.first) it.cell(spot.second, spot.third, w, h) else null)
        }
        val margin = Ui.dp(this, 26)
        val side = when {
            spot == null || spot.first === dock -> 0
            event.x < margin -> -1
            event.x > root.width - margin -> 1
            else -> 0
        }
        if (side != edge) {
            edge = side
            root.removeCallbacks(turnPage)
            if (side != 0) root.postDelayed(turnPage, 500)
        }
    }

    private fun clearMarks() {
        edge = 0
        root.removeCallbacks(turnPage)
        layouts().forEach { it.highlight(null) }
        dropRemove.light(false)
        dropUninstall.light(false)
    }

    /** Zmienia układ; zapis i odświeżenie następują po zakończeniu przeciągania. */
    private fun finishDrop(current: Drag, event: DragEvent) {
        val item = current.item
        if (over(dropUninstall, event)) {
            app.apps[item.key]?.let(::uninstall)
            return
        }
        if (over(dropRemove, event)) {
            remove(current)
            return
        }
        val spot = target(item, event) ?: return
        val before = board.copy()
        if (current.folder != 0) board.takeOut(current.folder, item.key)
        if (!board.drop(item, spot.first.page, spot.second, spot.third)) {
            board.restore(before)
            toast("Tu się nie zmieści")
        }
    }

    private fun remove(current: Drag) {
        when {
            current.folder != 0 -> board.takeOut(current.folder, current.item.key)
            current.fromDrawer -> Unit
            else -> {
                board.remove(current.item.id)
                if (current.item.type == Type.WIDGET) current.item.key.toIntOrNull()?.let(widgets::discard)
            }
        }
    }

    // Menu

    private fun menu(current: Drag) {
        val item = current.item
        val actions = ArrayList<Sheet.Action>()
        if (item.type == Type.TILE) {
            actions += Sheet.Action(R.drawable.ic_tune, "Steruj") { control(item.key, current.view) }
            actions += Sheet.Action(R.drawable.ic_edit, "Zmień nazwę") {
                ask("Nazwa kafelka", item.name) { name ->
                    board.rename(item.id, name)
                    changed()
                }
            }
        }
        if (item.type == Type.CHAT) {
            actions += Sheet.Action(R.drawable.ic_chat, "Wybierz asystenta") { pickAssistant(item.id) }
            actions += Sheet.Action(R.drawable.ic_delete, "Wyczyść rozmowę") { app.assistant.clear() }
        }
        if (item.type == Type.CLOCK) actions += Sheet.Action(R.drawable.ic_weather, "Pogoda") { pickWeather(item.id) }
        if (item.page != Board.DOCK && item.type in setOf(Type.TILE, Type.WIDGET, Type.CLOCK, Type.CHAT, Type.MUSIC)) {
            actions += Sheet.Action(R.drawable.ic_resize, "Zmień rozmiar") { startResize(item.id) }
        }
        if (current.fromDrawer) {
            actions += Sheet.Action(R.drawable.ic_plus, "Dodaj na pulpit") {
                if (board.add(item, workspace.page) != null) {
                    changed()
                    toast("Dodano")
                } else {
                    toast("Brak miejsca na pulpicie")
                }
            }
        } else {
            actions += Sheet.Action(R.drawable.ic_minus, if (current.folder != 0) "Wyjmij z folderu" else "Usuń z pulpitu") {
                remove(current)
                folder.hide()
                changed()
            }
        }
        if (item.type == Type.APP) app.apps[item.key]?.let { found ->
            actions += Sheet.Action(R.drawable.ic_folder, "Grupy") { chooseGroups(found) }
            if (current.fromDrawer) actions += Sheet.Action(R.drawable.ic_hide, "Ukryj w szufladzie") {
                app.prefs.hidden = app.prefs.hidden + found.key
                drawer.refresh()
                toast("Ukryto. Przywrócisz w ustawieniach: Ikony i szuflada")
            }
            actions += Sheet.Action(R.drawable.ic_info, "Informacje") { app.apps.info(found) }
            actions += Sheet.Action(R.drawable.ic_delete, "Odinstaluj") { uninstall(found) }
        }
        popup(bounds(current.view), actions)
    }

    private fun bounds(view: View): Rect {
        val at = position(view)
        return Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
    }

    private fun popup(near: Rect, actions: List<Sheet.Action>) {
        bubble?.dismiss()
        bubble = Bubble.show(root, near, actions.map { Sheet.Action(it.icon, it.label) { attempt(it.label, it.run) } })
    }

    private fun uninstall(item: AppItem) = attempt("Odinstalowanie") { app.apps.uninstall(this, item) }

    private fun desktopMenu(cells: CellLayout) {
        val here = workspace.page
        val at = position(cells)
        val x = at[0] + cells.touchX.toInt()
        val y = at[1] + cells.touchY.toInt()
        popup(Rect(x, y, x, y), listOfNotNull(
            Sheet.Action(R.drawable.ic_plus, "Dodaj…", run = ::addMenu),
            Sheet.Action(R.drawable.ic_image, "Tapety") { startActivity(Intent(this, WallpaperActivity::class.java)) },
            Sheet.Action(R.drawable.ic_page_left, "Nowy ekran po lewej", run = ::addLeft),
            if (here == board.main) null else Sheet.Action(R.drawable.ic_home, "Ustaw jako główny") {
                board.makeMain(here)
                app.saveBoard()
                toast("Tu wróci przycisk ekranu głównego")
            },
            Sheet.Action(R.drawable.ic_cog, "Ustawienia") { openSettings() },
        ))
    }

    /** Wszystko, co można położyć na pulpicie, w jednym miejscu. */
    private fun addMenu() {
        val content = Ui.column(this)
        val sheet = Sheet(this, "Dodaj na pulpit", content)
        fun group(title: String, vararg items: Triple<Int, String, () -> Unit>) {
            content.addView(Ui.text(this, title, 13f, Ui.MUTED), Ui.wide(this, 8))
            content.addView(Ui.row(this).apply {
                items.forEachIndexed { index, (icon, label, run) ->
                    addView(Ui.column(context).apply {
                        gravity = Gravity.CENTER
                        background = Ui.pressable(context, Ui.FIELD, 22)
                        minimumHeight = Ui.dp(context, 88)
                        val size = Ui.dp(context, 26)
                        addView(ImageView(context).apply {
                            setImageResource(icon)
                            imageTintList = ColorStateList.valueOf(Ui.ACCENT)
                        }, LinearLayout.LayoutParams(size, size))
                        addView(Ui.text(context, label, 14f).apply { gravity = Gravity.CENTER }, Ui.wide(context, 8))
                        Ui.press(this)
                        setOnClickListener {
                            sheet.dismiss()
                            attempt(label, run)
                        }
                    }, Ui.stretch().apply { if (index > 0) marginStart = Ui.dp(context, 10) })
                }
            }, Ui.wide(this, 8))
        }
        group(
            "Dom",
            Triple(R.drawable.ic_bulb, "Kafelek", ::pickTiles),
            Triple(R.drawable.ic_room, "Pokój") { pickRoom() },
            Triple(R.drawable.ic_chat, "Asystent") { put(Type.CHAT) },
        )
        group(
            "Telefon",
            Triple(R.drawable.ic_clock, "Zegar") { put(Type.CLOCK) },
            Triple(R.drawable.ic_playlist, "Muzyka") { put(Type.MUSIC) },
            Triple(R.drawable.ic_widgets, "Widżet", ::pickWidget),
        )
        sheet.show()
    }

    private fun put(type: Type) {
        if (board.add(Item(0, type, w = Board.COLS, h = 2), workspace.page) == null) {
            toast("Brak miejsca na pulpicie")
            return
        }
        changed()
        if (type == Type.CLOCK) findWeather()
        if (type == Type.MUSIC) loadMusic()
    }

    @Suppress("DEPRECATION")
    private fun pickTiles() = startActivityForResult(Intent(this, SelectActivity::class.java), REQUEST_TILES)

    /** Najpierw aplikacja, potem jeden z jej widżetów. */
    private fun pickWidget() {
        workspace.cells(0)?.cell(0, 0, 1, 1)?.let { widgets.cell = it.width() to it.height() }
        val byApp = widgets.providers().groupBy { info ->
            val name = info.provider.packageName
            runCatching {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString()
            }.getOrDefault(name)
        }
        val names = byApp.keys.sortedBy { Search.normalize(it) }
        Sheet.menu(this, "Dodaj widżet", names.map { name ->
            val list = byApp.getValue(name)
            val owner = list.first().provider.packageName
            val picture = app.apps.all.firstOrNull { it.component.packageName == owner }?.icon
                ?: runCatching { packageManager.getApplicationIcon(owner) }.getOrNull()
            Sheet.Action(R.drawable.ic_widgets, if (list.size == 1) name else "$name (${list.size})", picture) {
                Sheet.menu(this, name, list.map { info ->
                    val (w, h) = widgets.span(info)
                    Sheet.Action(
                        R.drawable.ic_widgets, info.loadLabel(packageManager), note = "$w × $h",
                        load = { info.loadPreviewImage(this, 0) ?: info.loadIcon(this, 0) },
                    ) { attempt("Widżet") { widgets.request(info) } }
                })
            }
        })
    }

    private fun startResize(id: Int) {
        endResize()
        val page = board[id]?.page ?: return
        resize = ResizeOverlay(
            this,
            cells = { workspace.cells(page) },
            item = { board[id] },
            resize = { x, y, w, h -> resizeTo(id, x, y, w, h) },
            done = { root.post { endResize() } },
        ).also { root.addView(it) }
        toast("Przeciągnij kropki. Dotknij obok, aby skończyć")
    }

    private fun resizeTo(id: Int, x: Int, y: Int, w: Int, h: Int) {
        val old = board[id] ?: return
        if (old.x == x && old.y == y && old.w == w && old.h == h) return
        if (!board.resize(id, x, y, w, h)) return
        app.saveBoard()
        render()
        if (old.type == Type.WIDGET) {
            val rect = workspace.cells(old.page)?.cell(x, y, w, h) ?: return
            attempt("Widżet") { widgets.resized(old.key.toInt(), rect.width(), rect.height()) }
        }
    }

    private fun endResize() {
        resize?.let(root::removeView)
        resize = null
    }

    // Grupy na liście aplikacji

    private fun editGroup(name: String?) {
        if (name == null) {
            ask("Nowa grupa", "") { fresh ->
                if (fresh.isNotEmpty() && fresh !in app.prefs.groups) pickApps(fresh)
            }
            return
        }
        val groups = app.prefs.groups
        Sheet.menu(this, name, listOf(
            Sheet.Action(R.drawable.ic_apps, "Wybierz aplikacje") { pickApps(name) },
            Sheet.Action(R.drawable.ic_edit, "Zmień nazwę") {
                ask("Nazwa grupy", name) { fresh ->
                    if (fresh.isNotEmpty() && fresh !in groups) {
                        app.prefs.groups = groups - name + (fresh to groups[name].orEmpty())
                        drawer.choose(fresh)
                    }
                }
            },
            Sheet.Action(R.drawable.ic_delete, "Usuń grupę") {
                app.prefs.groups = groups - name
                drawer.refresh()
            },
        ))
    }

    private fun pickApps(name: String) {
        val all = app.apps.all
        val chosen = app.prefs.groups[name].orEmpty().mapNotNull { app.apps[it]?.key }.toSet()
        val on = BooleanArray(all.size) { all[it].key in chosen }
        Sheet.multi(this, name, all.map { it.label }, on, all.map { it.icon }) {
            app.prefs.groups = app.prefs.groups + (name to all.filterIndexed { index, _ -> on[index] }.map { it.key })
            drawer.choose(name)
        }
    }

    private fun chooseGroups(item: AppItem) {
        val groups = app.prefs.groups
        val names = groups.keys.toList()
        if (names.isEmpty()) {
            toast("Najpierw utwórz grupę na liście aplikacji")
            return
        }
        val on = BooleanArray(names.size) { item.key in groups.getValue(names[it]) }
        Sheet.multi(this, item.label, names, on) {
            app.prefs.groups = names.withIndex().associate { (index, name) ->
                val rest = groups.getValue(name) - item.key
                name to if (on[index]) rest + item.key else rest
            }
            drawer.refresh()
        }
    }

    private fun ask(title: String, value: String, done: (String) -> Unit) = Sheet.ask(this, title, value, done)

    private fun open(item: AppItem, from: View? = null) = attempt(item.label) {
        app.apps.open(item, from)
        // Ikona musi jeszcze chwilę być na ekranie, bo z niej wyrasta okno aplikacji
        root.postDelayed({
            drawer.hide(animated = false)
            folder.hide()
        }, 350)
    }

    /** Bez adresu domu prowadzi od razu tam, gdzie się go wpisuje. */
    private fun openSettings(part: SettingsActivity.Part? = null) = startActivity(SettingsActivity.intent(this, part))

    /** Android nie ma na to oficjalnej funkcji; gdy telefon odmówi, zostaje wpis w dzienniku. */
    @SuppressLint("WrongConstant", "PrivateApi")
    private fun openNotifications() {
        runCatching {
            val service = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(service)
        }.onFailure { AppLog.add("Powiadomienia: $it") }
    }

    /** Ekran główny nie może paść przez cudzą aplikację. */
    private fun attempt(what: String, block: () -> Unit) {
        try {
            block()
        } catch (error: Exception) {
            AppLog.add("$what: $error")
            toast("Nie udało się: $what")
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private companion object {
        /** Encje, które tylko coś pokazują. */
        val READ_ONLY = setOf("sensor", "binary_sensor", "weather")

        const val REQUEST_TILES = 10
        const val PENDING = "widget"
        const val NO_WEATHER = "none"
    }
}
