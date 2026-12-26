package pl.mdinstal.launcher

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.roundToInt

/** Strony pulpitu obok siebie: w bok zmienia stronę, w górę i w dół wywołuje gest. */
class Workspace(context: Context) : ViewGroup(context) {
    var onSwipeUp: () -> Unit = {}
    var onSwipeDown: () -> Unit = {}
    var onPage: () -> Unit = {}

    /** Gest w górę prowadzony palcem; false: zwykły gest [onSwipeUp]. */
    var onPullStart: () -> Boolean = { false }
    var onPull: (Float) -> Unit = {}
    var onPullEnd: (Float) -> Unit = {}
    private var pulling = false
    var page = 0
        private set

    private val config = ViewConfiguration.get(context)
    private val slop = config.scaledTouchSlop
    private var slide: ValueAnimator? = null
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var startScroll = 0
    private var horizontal = false
    private var vertical = false

    /** Położenie między stronami, np. 1.5 w połowie drogi z drugiej na trzecią. */
    var onScroll: (Float) -> Unit = {}

    /** Odsuwana strona cofa się i blednie. */
    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        depth()
    }

    private fun depth() {
        if (width == 0) return
        val position = scrollX.toFloat() / width
        for (i in 0 until childCount) {
            val far = abs(position - i).coerceAtMost(1f)
            getChildAt(i).apply {
                scaleX = 1 - 0.14f * far
                scaleY = 1 - 0.14f * far
                alpha = 1 - 0.7f * far
            }
        }
        onScroll(position)
    }

    /** Nowa strona przed pierwszą; widok zostaje na tej samej treści. */
    fun insertLeft(cells: CellLayout) {
        slide?.cancel()
        for (i in 0 until childCount) cells(i)?.shift()
        addView(cells, 0)
        page++
        scrollTo(scrollX + width, 0)
        onPage()
    }

    fun cells(index: Int): CellLayout? = getChildAt(index) as? CellLayout

    fun show(target: Int, animate: Boolean = true) {
        slide?.cancel()
        page = target.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val end = page * width
        if (animate && width > 0) {
            slide = ValueAnimator.ofInt(scrollX, end).apply {
                duration = 340
                interpolator = DecelerateInterpolator(1.8f)
                addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
                start()
            }
        } else {
            scrollTo(end, 0)
        }
        onPage()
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
        if (slide?.isRunning != true && !horizontal) scrollTo(page * width, 0)
        depth()
    }

    private fun begin(event: MotionEvent) {
        downX = event.x
        downY = event.y
        startScroll = scrollX
        horizontal = false
        vertical = false
        pulling = false
        tracker?.recycle()
        tracker = VelocityTracker.obtain()
    }

    /** true, gdy gest należy do nas, a nie do ikony lub widżetu. */
    private fun claim(event: MotionEvent): Boolean {
        val dx = event.x - downX
        val dy = event.y - downY
        if (abs(dx) > slop && abs(dx) > abs(dy)) {
            slide?.cancel()
            horizontal = true
            return true
        }
        if (abs(dy) > slop * 2 && abs(dy) > abs(dx) * 1.5f) {
            vertical = true
            if (dy > 0) {
                onSwipeDown()
            } else if (onPullStart()) {
                pulling = true
                // Od tego miejsca, żeby lista nie zaczynała skokiem
                downY = event.y
            } else {
                onSwipeUp()
            }
            return true
        }
        return false
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) begin(event)
        tracker?.addMovement(event)
        return event.actionMasked == MotionEvent.ACTION_MOVE && claim(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        tracker?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!horizontal && !vertical) claim(event)
                if (pulling) onPull(downY - event.y)
                if (horizontal) {
                    val last = ((childCount - 1) * width).coerceAtLeast(0)
                    scrollTo((startScroll + (downX - event.x).roundToInt()).coerceIn(0, last), 0)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pulling) {
                    pulling = false
                    tracker?.computeCurrentVelocity(1000)
                    onPullEnd(tracker?.yVelocity ?: 0f)
                }
                if (horizontal && width > 0) {
                    tracker?.computeCurrentVelocity(1000)
                    val speed = tracker?.xVelocity ?: 0f
                    val fling = config.scaledMinimumFlingVelocity * 6
                    val moved = event.x - downX
                    horizontal = false
                    show(
                        when {
                            speed < -fling && moved < 0 -> page + 1
                            speed > fling && moved > 0 -> page - 1
                            else -> (scrollX.toFloat() / width).roundToInt()
                        }
                    )
                }
                tracker?.recycle()
                tracker = null
            }
        }
        return true
    }
}
