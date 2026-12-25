package pl.mdinstal.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.Toast

/** Ekran główny telefonu: pulpit, panel domu i lista aplikacji. */
class MainActivity : Activity() {
    private val app get() = application as App
    private lateinit var home: HomePage
    private lateinit var panel: PanelPage
    private lateinit var pages: Pages
    private lateinit var drawer: Drawer
    private var cameraDialog: AlertDialog? = null

    private val onApps: () -> Unit = {
        if (!app.prefs.dockReady && app.apps.all.isNotEmpty()) {
            app.prefs.dock = app.apps.defaultDock()
            app.prefs.dockReady = true
        }
        home.refresh()
        drawer.refresh()
    }
    private val onEntities = Entities.Listener { panel.refresh() }
    private val onStatus = HaClient.Listener { panel.refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        home = HomePage(this, app, ::open) { view, item -> menu(view, item, fromHome = true) }
        panel = PanelPage(this, app, ::openSettings) { entity ->
            cameraDialog?.dismiss()
            cameraDialog = CameraDialog.show(this, app, entity)
        }
        pages = Pages(this, home, panel)
        drawer = Drawer(this, app.apps, ::open) { view, item -> menu(view, item, fromHome = false) }
        home.onDrawer = { drawer.show() }
        home.setOnLongClickListener {
            desktopMenu()
            true
        }
        pages.onSwipeUp = { drawer.show() }
        // Tapeta zostaje na pulpicie, panel ją przyciemnia
        panel.setBackgroundColor(Ui.SHEET)

        val root = FrameLayout(this)
        root.addView(pages)
        root.addView(drawer)
        val side = Ui.dp(this, 16)
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
                pad(home, side, bars.left, bars.top, bars.right, bars.bottom)
                pad(panel, side, bars.left, bars.top, bars.right, bars.bottom)
                pad(drawer, side, bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard))
            } else {
                @Suppress("DEPRECATION")
                listOf(home, panel, drawer).forEach {
                    pad(
                        it, side, insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight, insets.systemWindowInsetBottom,
                    )
                }
            }
            insets
        }
        setContentView(root)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            root.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    private fun pad(view: View, side: Int, left: Int, top: Int, right: Int, bottom: Int) =
        view.setPadding(left + side, top, right + side, bottom)

    override fun onStart() {
        super.onStart()
        app.apps.addListener(onApps)
        app.entities.addListener(onEntities)
        app.ha.addListener(onStatus)
        app.entities.onError = { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        onApps()
        app.entities.selectionChanged()
        app.hold()
        panel.refresh()
    }

    override fun onStop() {
        app.apps.removeListener(onApps)
        app.entities.removeListener(onEntities)
        app.ha.removeListener(onStatus)
        app.entities.onError = null
        cameraDialog?.dismiss()
        cameraDialog = null
        app.release()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Przycisk ekranu głównego zawsze wraca na pulpit
        drawer.hide()
        pages.show(0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Launcher się nie zamyka
        if (drawer.isOpen) drawer.hide() else pages.show(0)
    }

    private fun open(item: AppItem) {
        try {
            app.apps.open(item)
            drawer.hide()
        } catch (error: Exception) {
            AppLog.add("Aplikacje: ${error.message}")
            Toast.makeText(this, "Nie można otworzyć: ${item.label}", Toast.LENGTH_LONG).show()
        }
    }

    private fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    private fun desktopMenu() {
        AlertDialog.Builder(this)
            .setItems(arrayOf("Zmień tapetę", "Ustawienia launchera", "Ustawienia telefonu")) { _, which ->
                runCatching {
                    when (which) {
                        0 -> startActivity(
                            Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Zmień tapetę")
                        )
                        1 -> openSettings()
                        else -> startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                    }
                }.onFailure { AppLog.add("Menu: ${it.message}") }
            }
            .show()
    }

    private fun menu(anchor: View, item: AppItem, fromHome: Boolean) {
        val prefs = app.prefs
        val actions = ArrayList<Pair<String, () -> Unit>>()
        fun change(block: () -> Unit) {
            block()
            home.refresh()
        }
        val onDesktop = item.key in prefs.home
        val inDock = item.key in prefs.dock
        if (fromHome) {
            if (inDock && !labelled(anchor)) {
                actions += "Przesuń w lewo" to { change { prefs.dock = HomeLayout.move(prefs.dock, item.key, -1) } }
                actions += "Przesuń w prawo" to { change { prefs.dock = HomeLayout.move(prefs.dock, item.key, 1) } }
            } else if (onDesktop) {
                actions += "Przesuń wcześniej" to { change { prefs.home = HomeLayout.move(prefs.home, item.key, -1) } }
                actions += "Przesuń dalej" to { change { prefs.home = HomeLayout.move(prefs.home, item.key, 1) } }
            }
        }
        actions += if (onDesktop) {
            "Usuń z pulpitu" to { change { prefs.home = prefs.home - item.key } }
        } else {
            "Dodaj na pulpit" to {
                add(prefs.home, item, HomeLayout.HOME_MAX, "Pulpit jest pełny") { prefs.home = it }
            }
        }
        actions += if (inDock) {
            "Usuń z doku" to { change { prefs.dock = prefs.dock - item.key } }
        } else {
            "Dodaj do doku" to {
                add(prefs.dock, item, HomeLayout.DOCK_MAX, "Dok jest pełny") { prefs.dock = it }
            }
        }
        actions += "Informacje o aplikacji" to { app.apps.info(item) }
        actions += "Odinstaluj" to { app.apps.uninstall(this, item) }
        PopupMenu(this, anchor).apply {
            actions.forEachIndexed { index, action -> menu.add(0, index, index, action.first) }
            setOnMenuItemClickListener { chosen ->
                runCatching { actions[chosen.itemId].second() }
                    .onFailure { AppLog.add("Menu: ${it.message}") }
                true
            }
            show()
        }
    }

    /** Ikony w doku nie mają podpisu. */
    private fun labelled(view: View) = view.findViewById<View>(R.id.app_label)?.visibility == View.VISIBLE

    private fun add(keys: List<String>, item: AppItem, max: Int, full: String, save: (List<String>) -> Unit) {
        val next = HomeLayout.add(keys, item.key, max)
        if (next == null) {
            Toast.makeText(this, full, Toast.LENGTH_SHORT).show()
        } else {
            save(next)
            home.refresh()
        }
    }
}
