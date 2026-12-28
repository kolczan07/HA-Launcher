package pl.mdinstal.launcher

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * Własny ekran nad systemową blokadą: zegar, pogoda, muzyka i podgląd domu. Niczego nie odblokowuje sam;
 * przesunięcie w górę oddaje telefon systemowi, który pyta o odcisk lub kod.
 */
class LockActivity : Activity() {
    private val app get() = application as App
    private lateinit var scene: LandscapeView
    private lateinit var panel: LinearLayout
    private lateinit var now: LinearLayout
    private lateinit var nowIcon: ImageView
    private lateinit var nowText: TextView
    private lateinit var days: LinearLayout
    private lateinit var music: FrameLayout
    private lateinit var notices: LinearLayout
    private var shownNotices: List<Notices.Notice> = emptyList()
    private var after: (() -> Unit)? = null
    private var tiles: List<Tile> = emptyList()
    private var player: Tile? = null
    private var shownDays: List<Day>? = null
    private var holding = false
    private var leaving = false

    private val onEntities = Entities.Listener { update() }
    private val onStatus = HaClient.Listener { status ->
        update()
        if (status == HaClient.Status.ONLINE) app.music.load { if (!isDestroyed) update() }
    }

    private val onForecast: () -> Unit = { update() }
    private val onNotices: () -> Unit = { showNotices() }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = when (intent.action) {
            // Odblokowanie odciskiem kończy ten ekran bez przesuwania
            Intent.ACTION_USER_PRESENT -> close()
            Intent.ACTION_SCREEN_ON -> wake()
            else -> sleep()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_App_Lock)
        super.onCreate(savedInstanceState)
        Ui.fast(window)
        setShowWhenLocked(true)
        registerReceiver(screen, IntentFilter(Intent.ACTION_USER_PRESENT).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
        scene = LandscapeView(this).apply { set(app.sky.condition) }
        panel = Ui.column(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(clock("HH:mm", 88f).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) })
            addView(clock("EEEE, d MMMM", 18f))
            addView(weather(), Ui.wide(context, 14))
            notices = Ui.row(context).apply {
                gravity = Gravity.CENTER
                visibility = View.GONE
            }
            addView(notices, Ui.wide(context, 20))
            addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
            music = FrameLayout(context)
            addView(music, Ui.wide(context, 0, Ui.dp(context, 150)))
            addView(home(), Ui.wide(context, 4))
            addView(shadow(Ui.text(context, "Przesuń w górę, aby odblokować", 13f, 0xCCFFFFFF.toInt())).apply {
                gravity = Gravity.CENTER
            }, Ui.wide(context, 14))
        }
        player = MusicCard.create(this, Item(0, Type.MUSIC, w = 4, h = 2), app) { toast("Nie udało się: $it") }
            .also { music.addView(it.view) }
        val root = Swipe(this).apply {
            addView(scene)
            addView(panel)
        }
        bars(root)
        setContentView(root)
        update()
    }

    private fun shadow(view: TextView) = view.apply {
        // W kolumnie napis zajmuje całą szerokość, więc sam musi się wyśrodkować
        gravity = Gravity.CENTER
        includeFontPadding = false
        setShadowLayer(14f, 0f, 2f, 0x73000000)
    }

    private fun clock(format: String, size: Float) = shadow(TextClock(this).apply {
        format24Hour = format
        format12Hour = format
        textSize = size
        setTextColor(Color.WHITE)
    })

    private fun weather(): View = Ui.column(this).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        nowIcon = ImageView(context).apply { imageTintList = ColorStateList.valueOf(Color.WHITE) }
        nowText = shadow(Ui.text(context, "", 18f, Color.WHITE))
        now = Ui.row(context).apply {
            gravity = Gravity.CENTER
            val size = Ui.dp(context, 26)
            addView(nowIcon, LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(context, 8) })
            addView(nowText)
            visibility = View.GONE
        }
        days = Ui.row(context).apply { visibility = View.GONE }
        addView(now)
        addView(days, Ui.wide(context, 16))
    }

    /** Wybrane encje jako karty bez reakcji na dotyk: na zablokowanym telefonie tylko podgląd. */
    private fun home(): View = Ui.column(this).apply {
        tiles = app.lockEntities().map { Tiles.create(context, Item(0, Type.TILE, w = 2, key = it), app.history) }
        tiles.chunked(2).forEach { pair ->
            addView(Ui.row(context).apply {
                pair.forEach { addView(it.view, LinearLayout.LayoutParams(0, Ui.dp(context, 70), 1f)) }
                if (pair.size == 1) addView(View(context), Ui.stretch())
            }, Ui.wide(context))
        }
    }

    @Suppress("DEPRECATION")
    private fun bars(root: View) {
        window.isNavigationBarContrastEnforced = false
        val side = Ui.dp(this, 14)
        if (Build.VERSION.SDK_INT < 30) {
            root.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            panel.setPadding(side, Ui.dp(this, 90), side, Ui.dp(this, 60))
            return
        }
        window.setDecorFitsSystemWindows(false)
        root.setOnApplyWindowInsetsListener { _, insets ->
            val edges = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            panel.setPadding(edges.left + side, edges.top + Ui.dp(this, 52), edges.right + side, edges.bottom + Ui.dp(this, 22))
            insets
        }
    }

    override fun onStart() {
        super.onStart()
        wake()
    }

    override fun onResume() {
        super.onResume()
        wake()
    }

    override fun onStop() {
        sleep()
        super.onStop()
    }

    /** Kolejność zdarzeń przy budzeniu zależy od telefonu, więc zaczyna to, które przyjdzie pierwsze. */
    private fun wake() {
        // Ekran otwiera się już przy gaszeniu telefonu; bez światła nie ma czego odświeżać
        if (holding || isFinishing || !getSystemService(PowerManager::class.java).isInteractive) return
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(WindowInsets.Type.navigationBars())
        leaving = false
        place(0f)
        holding = true
        app.ha.addListener(onStatus)
        app.entities.addListener(onEntities)
        app.weather.onReady = onForecast
        Notices.onChange = onNotices
        Notices.refresh(this)
        showNotices()
        app.entities.watch(WATCH, app.lockEntities().toSet() + setOfNotNull(app.weatherId()))
        app.hold()
        if (app.ha.status == HaClient.Status.ONLINE) app.music.load { if (!isDestroyed) update() }
        scene.set(app.sky.condition)
        scene.play()
        update()
    }

    private fun sleep() {
        if (!holding) return
        holding = false
        app.ha.removeListener(onStatus)
        app.entities.removeListener(onEntities)
        if (Notices.onChange === onNotices) Notices.onChange = null
        // Pulpit mógł już przejąć powiadomienia o prognozie
        if (app.weather.onReady === onForecast) app.weather.onReady = {}
        app.entities.watch(WATCH, emptySet())
        app.release()
    }

    override fun onDestroy() {
        unregisterReceiver(screen)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    private fun update() {
        val online = app.ha.status == HaClient.Status.ONLINE
        tiles.forEach { it.update(app.entities[it.id], online) }
        player?.update?.invoke(null, online)
        val state = app.music.current?.state
        music.visibility = if (state == "playing" || state == "paused") View.VISIBLE else View.GONE
        val entity = app.weatherId()?.let { app.entities[it] }
        if (entity == null || !entity.available) return
        scene.set(entity.state)
        now.visibility = View.VISIBLE
        nowIcon.setImageResource(Weather.icon(entity.state))
        nowText.text = "${Weather.degrees(entity.number("temperature"))}  ${Weather.title(entity.state)}"
        app.weather.daily(entity) { list ->
            if (isDestroyed || list === shownDays) return@daily
            shownDays = list
            days.removeAllViews()
            val today = LocalDate.now()
            list.filter { it.date.isAfter(today) }.take(4).forEach { days.addView(day(it), Ui.stretch()) }
            days.visibility = if (days.childCount > 0) View.VISIBLE else View.GONE
        }
    }

    private fun day(day: Day): View = Ui.column(this).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        val name = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale("pl")).replaceFirstChar { it.uppercase() }
        val size = Ui.dp(context, 24)
        addView(shadow(Ui.text(context, name, 13f, Color.WHITE)))
        addView(ImageView(context).apply {
            setImageResource(Weather.icon(day.condition))
            imageTintList = ColorStateList.valueOf(Color.WHITE)
        }, LinearLayout.LayoutParams(size, size).apply {
            topMargin = Ui.dp(context, 5)
            bottomMargin = Ui.dp(context, 5)
        })
        addView(shadow(Ui.text(context, "${Weather.degrees(day.high)} / ${Weather.degrees(day.low)}", 13f, Color.WHITE)))
    }

    // Powiadomienia

    private fun showNotices() {
        val list = Notices.list
        if (list == shownNotices && notices.childCount > 0) return
        shownNotices = list
        notices.removeAllViews()
        list.take(ICONS).forEach { notices.addView(notice(it)) }
        if (list.size > ICONS) notices.addView(shadow(Ui.text(this, "+${list.size - ICONS}", 15f, Color.WHITE)).apply {
            setPadding(Ui.dp(context, 6), 0, 0, 0)
        })
        notices.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Ikona z liczbą; dotknięcie otwiera aplikację dopiero po odblokowaniu telefonu. */
    private fun notice(item: Notices.Notice): View = FrameLayout(this).apply {
        val found = app.apps.all.firstOrNull { it.component.packageName == item.pack && it.user == item.user }
            ?: app.apps.all.firstOrNull { it.component.packageName == item.pack }
        val picture = found?.icon ?: runCatching { packageManager.getApplicationIcon(item.pack) }.getOrNull()
        val size = Ui.dp(context, 38)
        val edge = Ui.dp(context, 5)
        addView(ImageView(context).apply {
            if (picture != null) setImageDrawable(picture) else setImageResource(R.drawable.ic_apps)
        }, FrameLayout.LayoutParams(size, size).apply { setMargins(edge, edge, edge, edge) })
        if (item.count > 1) addView(Ui.text(context, if (item.count > 99) "99+" else "${item.count}", 11f, Ui.ON_ACCENT).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            minWidth = Ui.dp(context, 18)
            setPadding(Ui.dp(context, 4), 0, Ui.dp(context, 4), 0)
            background = Ui.round(context, Ui.ACCENT, 9)
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, Ui.dp(context, 18), Gravity.TOP or Gravity.END))
        contentDescription = "${found?.label ?: item.pack}, powiadomienia: ${item.count}"
        if (found != null) setOnClickListener { leave { app.apps.open(found) } }
    }

    // Odblokowanie

    private val spring = Spring(::place) {}

    /** Treść odjeżdża w górę za palcem i blednie. */
    private fun place(value: Float) {
        panel.translationY = -value * panel.height * 0.35f
        panel.alpha = (1 - value * 1.3f).coerceIn(0f, 1f)
    }

    /** [then]: co zrobić po odblokowaniu. */
    private fun leave(then: (() -> Unit)? = null) {
        if (leaving) return
        leaving = true
        after = then
        spring.go(1f, 24f)
        val guard = getSystemService(KeyguardManager::class.java)
        if (!guard.isKeyguardLocked) {
            close()
            return
        }
        guard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = close()
            override fun onDismissCancelled() = stay()
            override fun onDismissError() = stay()
        })
    }

    private fun close() {
        after?.let { runCatching(it).onFailure { error -> AppLog.add("Blokada: $error") } }
        after = null
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    private fun stay() {
        leaving = false
        after = null
        spring.go(0f, 20f)
    }

    /** Przesunięcie w górę z dowolnego miejsca, także z karty muzyki. */
    private inner class Swipe(context: Context) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downY = 0f
        private var pulling = false
        private var tracker: VelocityTracker? = null

        private fun claim(event: MotionEvent): Boolean {
            if (leaving || downY - event.y <= slop) return false
            pulling = true
            downY = event.y
            return true
        }

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                downY = event.y
                pulling = false
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
                scene.play()
            }
            tracker?.addMovement(event)
            return event.actionMasked == MotionEvent.ACTION_MOVE && claim(event)
        }

        @Suppress("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            tracker?.addMovement(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (!pulling) claim(event)
                    if (pulling) spring.go(((downY - event.y) / (height * 0.45f)).coerceIn(0f, 1f), 36f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (pulling) {
                    pulling = false
                    tracker?.computeCurrentVelocity(1000)
                    val fast = (tracker?.yVelocity ?: 0f) < -ViewConfiguration.get(context).scaledMinimumFlingVelocity * 6
                    if (event.actionMasked == MotionEvent.ACTION_UP && (fast || spring.target > 0.35f)) leave() else stay()
                }
            }
            return true
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    companion object {
        private const val WATCH = "blokada"
        private const val ICONS = 7

        fun intent(context: Context): Intent = Intent(context, LockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}
