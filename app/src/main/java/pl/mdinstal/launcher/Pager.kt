package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.roundToInt

/** Strony obok siebie, przesuwane palcem w bok. Wszystkie są gotowe wcześniej, więc ruch niczego nie buduje. */
class Pager(context: Context) : ViewGroup(context) {
    /** Zmiana strony palcem, w chwili puszczenia. */
    var onPage: (Int) -> Unit = {}
    var page = 0
        private set

    private val config = ViewConfiguration.get(context)
    private val slop = config.scaledTouchSlop
    private val spring = Spring({ scroll() }, {})
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var start = 0f
    private var dragging = false
    private val last: Int get() = (childCount - 1).coerceAtLeast(0)

    private fun scroll() {
        scrollTo((spring.value.coerceIn(0f, last.toFloat()) * width).roundToInt(), 0)
    }

    fun show(target: Int, animate: Boolean = true) {
        page = target.coerceIn(0, last)
        if (animate && width > 0) spring.go(page.toFloat(), PULL) else spring.jump(page.toFloat())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        for (i in 0 until childCount) getChildAt(i).layout(i * width, 0, (i + 1) * width, b - t)
        scroll()
    }

    private fun claim(event: MotionEvent): Boolean {
        val dx = event.x - downX
        if (last == 0 || abs(dx) <= slop || abs(dx) <= abs(event.y - downY) * 1.2f) return false
        dragging = true
        // Od tego miejsca, żeby strona nie zaczynała skokiem
        downX = event.x
        start = spring.value
        spring.jump(start)
        parent.requestDisallowInterceptTouchEvent(true)
        return true
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = event.x
            downY = event.y
            dragging = false
            tracker?.recycle()
            tracker = VelocityTracker.obtain()
        }
        tracker?.addMovement(event)
        return event.actionMasked == MotionEvent.ACTION_MOVE && claim(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        tracker?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) claim(event)
                if (dragging && width > 0) {
                    spring.jump((start + (downX - event.x) / width).coerceIn(0f, last.toFloat()))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging && width > 0) release()
                dragging = false
                tracker?.recycle()
                tracker = null
            }
        }
        return true
    }

    private fun release() {
        tracker?.computeCurrentVelocity(1000)
        val speed = -(tracker?.xVelocity ?: 0f)
        val fling = config.scaledMinimumFlingVelocity * 6
        val moved = spring.value - start
        page = when {
            speed > fling && moved > 0 -> start.roundToInt() + 1
            speed < -fling && moved < 0 -> start.roundToInt() - 1
            else -> spring.value.roundToInt()
        }.coerceIn(0, last)
        // Prędkość palca przechodzi w dojazd
        spring.go(page.toFloat(), PULL, speed / width)
        onPage(page)
    }

    private companion object {
        const val PULL = 20f
    }
}
