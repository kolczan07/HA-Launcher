package pl.mdinstal.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import java.time.ZonedDateTime

/** Tempo ruchu krajobrazu: gra chwilę po pokazaniu, potem łagodnie staje, żeby nie zużywać baterii. */
class Pace {
    var time = 60f
        private set
    private var started = 0L
    private var last = 0L

    fun play() {
        started = SystemClock.uptimeMillis()
        last = started
    }

    /** Przesuwa czas o jedną klatkę; false: ruch się skończył. */
    fun step(): Boolean {
        val now = SystemClock.uptimeMillis()
        val power = if (!ValueAnimator.areAnimatorsEnabled()) 0f
        else ((PLAY + SLOW - (now - started)).toFloat() / SLOW).coerceIn(0f, 1f)
        time += (now - last).coerceIn(0, 64) / 1000f * power
        last = now
        return power > 0f
    }

    private companion object {
        const val PLAY = 25_000L
        const val SLOW = 3_000L
    }
}

/** [Landscape] jako tło ekranu. */
class LandscapeView(context: Context) : View(context) {
    private val scene = Landscape(Ui.dp(context, 1).toFloat())
    private val pace = Pace()

    fun set(condition: String) {
        scene.set(condition, ZonedDateTime.now())
        invalidate()
    }

    fun play() {
        pace.play()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = scene.size(w, h)

    override fun onDraw(canvas: Canvas) {
        val moving = pace.step()
        scene.draw(canvas, pace.time)
        if (moving) postInvalidateOnAnimation()
    }
}
