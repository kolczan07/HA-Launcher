package pl.mdinstal.launcher

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Pulpit i panel domu obok siebie. Przesunięcie w lewo pokazuje panel, w prawo wraca,
 * a przesunięcie w górę na pulpicie otwiera listę aplikacji.
 */
class Pages(context: Context, private val home: View, private val panel: View) : FrameLayout(context) {
    var onSwipeUp: () -> Unit = {}
    var onPage: (Int) -> Unit = {}
    var page = 0
        private set

    private val config = ViewConfiguration.get(context)
    // Suwak jasności ma pierwszeństwo, bo reaguje na krótszy ruch
    private val slop = config.scaledTouchSlop * 2
    private var downX = 0f
    private var downY = 0f
    private var startOffset = 0f
    private var horizontal = false
    private var swiped = false
    private var tracker: VelocityTracker? = null
    private var offset = 0f

    init {
        addView(home, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        place(page.toFloat())
    }

    private fun place(value: Float) {
        offset = value.coerceIn(0f, 1f)
        home.translationX = -offset * width
        panel.translationX = (1 - offset) * width
        // Niewidoczna strona nie może łapać czytnika ekranu ani dotyku
        home.visibility = if (offset < 1f) View.VISIBLE else View.INVISIBLE
        panel.visibility = if (offset > 0f) View.VISIBLE else View.INVISIBLE
    }

    fun show(target: Int, animate: Boolean = true) {
        slide?.cancel()
        val changed = page != target
        page = target
        if (!animate || width == 0) {
            place(target.toFloat())
        } else {
            slide = android.animation.ValueAnimator.ofFloat(offset, target.toFloat()).apply {
                duration = 220
                addUpdateListener { place(it.animatedValue as Float) }
                start()
            }
        }
        if (changed) onPage(target)
    }

    private var slide: android.animation.ValueAnimator? = null

    private fun begin(event: MotionEvent) {
        downX = event.x
        downY = event.y
        startOffset = offset
        horizontal = false
        swiped = false
        tracker?.recycle()
        tracker = VelocityTracker.obtain()
    }

    /** true, gdy gest należy do nas. */
    private fun claim(event: MotionEvent): Boolean {
        val dx = event.x - downX
        val dy = event.y - downY
        if (abs(dx) > slop && abs(dx) > abs(dy) * 1.5f) {
            slide?.cancel()
            horizontal = true
            return true
        }
        if (page == 0 && dy < -slop && abs(dy) > abs(dx) * 1.5f) {
            swiped = true
            onSwipeUp()
            return true
        }
        return false
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) begin(event)
        tracker?.addMovement(event)
        return event.actionMasked == MotionEvent.ACTION_MOVE && claim(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        tracker?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!horizontal && !swiped) claim(event)
                if (horizontal && width > 0) place(startOffset - (event.x - downX) / width)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (horizontal) {
                    tracker?.computeCurrentVelocity(1000)
                    val speed = tracker?.xVelocity ?: 0f
                    val fling = config.scaledMinimumFlingVelocity * 6
                    show(
                        when {
                            speed < -fling -> 1
                            speed > fling -> 0
                            else -> if (offset > 0.5f) 1 else 0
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
