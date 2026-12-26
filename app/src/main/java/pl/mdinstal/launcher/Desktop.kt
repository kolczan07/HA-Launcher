package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs

/** Cały pulpit. Gesty w górę i w dół działają też na kropkach, pasku szukania i w doku, tak jak na stronach. */
@SuppressLint("ViewConstructor")
class Desktop(context: Context, private val workspace: Workspace) : LinearLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var claimed = false
    private var pulling = false

    init {
        orientation = VERTICAL
    }

    private fun begin(event: MotionEvent) {
        downX = event.x
        downY = event.y
        claimed = false
        pulling = false
        tracker?.recycle()
        tracker = VelocityTracker.obtain()
    }

    private fun claim(event: MotionEvent): Boolean {
        // Strony pulpitu obsługują gesty same
        if (downY < workspace.bottom) return false
        val dy = event.y - downY
        if (abs(dy) <= slop || abs(dy) <= abs(event.x - downX) * 1.2f) return false
        claimed = true
        when {
            dy > 0 -> workspace.onSwipeDown()
            workspace.onPullStart() -> {
                pulling = true
                // Od tego miejsca, żeby lista nie zaczynała skokiem
                downY = event.y
            }
            else -> workspace.onSwipeUp()
        }
        return true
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
                if (!claimed) claim(event)
                if (pulling) workspace.onPull(downY - event.y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pulling) {
                    pulling = false
                    tracker?.computeCurrentVelocity(1000)
                    workspace.onPullEnd(tracker?.yVelocity ?: 0f)
                }
                tracker?.recycle()
                tracker = null
            }
        }
        return true
    }
}
