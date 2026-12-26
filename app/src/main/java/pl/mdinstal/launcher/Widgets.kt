package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.ceil

/** Widżety innych aplikacji: zgoda systemu, konfiguracja i widoki. */
class Widgets(private val activity: Activity, private val place: (Item) -> Boolean) {
    private val manager = AppWidgetManager.getInstance(activity)
    private val host = AppWidgetHost(activity.applicationContext, HOST)
    private val views = HashMap<Int, AppWidgetHostView>()

    /** Widżet w trakcie dodawania; 0: żaden. */
    var pending = 0

    /** Rozmiar jednego pola siatki w pikselach. */
    var cell: Pair<Int, Int> = 0 to 0

    // Niektóre widżety rzucają tu wyjątkiem; pulpit ma działać bez nich
    fun start() {
        runCatching { host.startListening() }.onFailure { AppLog.add("Widżety: ${it.message}") }
    }

    fun stop() {
        runCatching { host.stopListening() }
    }

    fun providers(): List<AppWidgetProviderInfo> = manager.installedProviders
        .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }

    fun request(info: AppWidgetProviderInfo) {
        val id = host.allocateAppWidgetId()
        pending = id
        if (manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)) {
            configure(id)
            return
        }
        @Suppress("DEPRECATION")
        activity.startActivityForResult(
            Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile),
            REQUEST_BIND,
        )
    }

    fun onResult(request: Int, ok: Boolean) {
        val id = pending
        when {
            id == 0 -> Unit
            !ok -> discard(id)
            request == REQUEST_BIND -> configure(id)
            else -> finish(id)
        }
    }

    private fun configure(id: Int) {
        if (manager.getAppWidgetInfo(id)?.configure == null) {
            finish(id)
            return
        }
        try {
            host.startAppWidgetConfigureActivityForResult(activity, id, 0, REQUEST_CONFIGURE, null)
        } catch (error: Exception) {
            AppLog.add("Widżet: ${error.message}")
            finish(id)
        }
    }

    private fun finish(id: Int) {
        val info = manager.getAppWidgetInfo(id)
        val size = info?.let(::span)
        val placed = size != null && place(Item(0, Type.WIDGET, key = "$id", w = size.first, h = size.second))
        if (placed) pending = 0 else discard(id)
    }

    /** Rozmiar widżetu w polach siatki. */
    fun span(info: AppWidgetProviderInfo): Pair<Int, Int> {
        fun cells(size: Int, one: Int, max: Int) =
            if (one <= 0) 2 else ceil(size / one.toDouble()).toInt().coerceIn(1, max)
        return cells(info.minWidth, cell.first, Board.COLS) to cells(info.minHeight, cell.second, Board.ROWS)
    }

    fun discard(id: Int) {
        if (pending == id) pending = 0
        views.remove(id)
        runCatching { host.deleteAppWidgetId(id) }
    }

    /** null, gdy aplikacji widżetu już nie ma. */
    fun view(id: Int): View? {
        val info = manager.getAppWidgetInfo(id) ?: return null
        val view = views.getOrPut(id) { host.createView(activity.applicationContext, id, info) }
        (view.parent as? ViewGroup)?.removeView(view)
        return view
    }

    fun resized(id: Int, widthPx: Int, heightPx: Int) {
        val density = activity.resources.displayMetrics.density
        val w = (widthPx / density).toInt()
        val h = (heightPx / density).toInt()
        manager.updateAppWidgetOptions(id, Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h)
        })
    }

    companion object {
        private const val HOST = 1024
        const val REQUEST_BIND = 11
        const val REQUEST_CONFIGURE = 12
    }
}

/** Ramka widżetu: przytrzymanie działa, choć widżet sam obsługuje dotyk. */
@SuppressLint("ViewConstructor")
class HoldFrame(context: Context, private val onHold: (View) -> Unit) : FrameLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var held = false
    private val hold = Runnable {
        held = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onHold(this)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = false
                downX = event.x
                downY = event.y
                removeCallbacks(hold)
                postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE ->
                if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) removeCallbacks(hold)
            else -> removeCallbacks(hold)
        }
        return super.dispatchTouchEvent(event)
    }

    // Po przytrzymaniu widżet nie może dostać zwykłego dotknięcia
    override fun onInterceptTouchEvent(event: MotionEvent) = held

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent) = true

    override fun onDetachedFromWindow() {
        removeCallbacks(hold)
        super.onDetachedFromWindow()
    }
}
