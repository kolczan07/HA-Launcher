package pl.mdinstal.launcher

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlin.math.abs

/**
 * Własne gesty nawigacji. HyperOS wyłącza systemowe przy obcym launcherze, więc paski
 * przy krawędziach same wywołują Wstecz, Ekran główny i Ostatnie. Usługa nie czyta ekranu.
 */
class NavigationService : AccessibilityService() {
    private val views = ArrayList<View>()
    private val prefs get() = (application as App).prefs

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        rebuild()
        Navigation.sync(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        rebuild()
    }

    override fun onDestroy() {
        instance = null
        clear()
        // Bez usługi nie byłoby czym nawigować, więc wracają przyciski
        Navigation.sync(this)
        super.onDestroy()
    }

    private fun clear() {
        val windows = getSystemService(WindowManager::class.java)
        views.forEach { runCatching { windows.removeViewImmediate(it) } }
        views.clear()
    }

    fun rebuild() {
        clear()
        if (!prefs.ownGestures) return
        val height = resources.displayMetrics.heightPixels
        strip(WindowManager.LayoutParams.MATCH_PARENT, Ui.dp(this, 18), Gravity.BOTTOM, bottom = true)
        if (prefs.sideGestures) {
            // Górna część boków zostaje wolna dla menu aplikacji
            strip(Ui.dp(this, 16), height * 6 / 10, Gravity.START or Gravity.BOTTOM, bottom = false)
            strip(Ui.dp(this, 16), height * 6 / 10, Gravity.END or Gravity.BOTTOM, bottom = false)
        }
    }

    private fun strip(width: Int, height: Int, gravity: Int, bottom: Boolean) {
        val params = WindowManager.LayoutParams(
            width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        params.gravity = gravity
        if (!bottom) params.y = Ui.dp(this, 18)
        if (Build.VERSION.SDK_INT >= 30) params.fitInsetsTypes = 0
        val view = View(this)
        if (bottom) swipeUp(view) else swipeIn(view)
        runCatching { getSystemService(WindowManager::class.java).addView(view, params) }
            .onSuccess { views += view }
            .onFailure { AppLog.add("Gesty: $it") }
    }

    /** W górę: ekran główny. W górę z przytrzymaniem: ostatnie aplikacje. */
    @SuppressLint("ClickableViewAccessibility")
    private fun swipeUp(view: View) {
        val far = Ui.dp(this, 32)
        var startY = 0f
        var lastY = 0f
        var active = false
        var done = false
        val hold = Runnable {
            done = true
            performGlobalAction(GLOBAL_ACTION_RECENTS)
        }
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.rawY
                    lastY = event.rawY
                    active = false
                    done = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (startY - event.rawY > far) active = true
                    // Palec musi się zatrzymać, dlatego każdy większy ruch liczy czas od nowa
                    if (active && !done && (abs(event.rawY - lastY) > far / 6 || lastY == startY)) {
                        lastY = event.rawY
                        view.removeCallbacks(hold)
                        view.postDelayed(hold, 280)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    view.removeCallbacks(hold)
                    if (active && !done) performGlobalAction(GLOBAL_ACTION_HOME)
                }
                MotionEvent.ACTION_CANCEL -> view.removeCallbacks(hold)
            }
            true
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun swipeIn(view: View) {
        val far = Ui.dp(this, 28)
        var startX = 0f
        var startY = 0f
        var done = false
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    done = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = abs(event.rawX - startX)
                    if (!done && dx > far && dx > abs(event.rawY - startY)) {
                        done = true
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }
                }
            }
            true
        }
    }

    companion object {
        var instance: NavigationService? = null
            private set
    }
}

/** Ukrywanie systemowych przycisków na HyperOS. */
object Navigation {
    private const val SETTING = "force_fsg_nav_bar"
    const val COMMAND = "adb shell pm grant pl.mdinstal.launcher android.permission.WRITE_SECURE_SETTINGS"

    val isXiaomi: Boolean get() = Build.MANUFACTURER.equals("xiaomi", ignoreCase = true)

    fun allowed(context: Context) =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Przyciski znikają tylko wtedy, gdy działają nasze gesty; HyperOS lubi je też przywracać. */
    fun sync(context: Context) {
        val prefs = (context.applicationContext as App).prefs
        if (!prefs.navigationTouched || !allowed(context)) return
        val wanted = if (prefs.hideButtons && prefs.ownGestures && NavigationService.instance != null) 1 else 0
        runCatching {
            val resolver = context.contentResolver
            if (Settings.Global.getInt(resolver, SETTING, 0) != wanted) Settings.Global.putInt(resolver, SETTING, wanted)
        }.onFailure { AppLog.add("Nawigacja: $it") }
    }
}
