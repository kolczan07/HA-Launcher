package pl.mdinstal.launcher

import android.animation.ValueAnimator
import android.view.Choreographer
import kotlin.math.abs
import kotlin.math.exp

/** Ruch jak na sprężynie bez odbicia. Zmiana celu w trakcie nie zrywa prędkości, więc nie widać szarpnięcia. */
class Motion {
    var value = 0f
    var speed = 0f
    var target = 0f

    /** Im więcej, tym szybciej dochodzi do celu. */
    var pull = 20f

    val resting: Boolean get() = abs(value - target) < 0.001f && abs(speed) < 0.02f

    fun advance(seconds: Float) {
        val away = value - target
        val push = speed + pull * away
        val fade = exp(-pull * seconds)
        value = target + (away + push * seconds) * fade
        speed = (push - pull * (away + push * seconds)) * fade
        if (resting) {
            value = target
            speed = 0f
        }
    }
}

/** [Motion] napędzany klatkami ekranu. */
class Spring(private val moved: (Float) -> Unit, private val rested: () -> Unit) {
    private val motion = Motion()
    private var running = false
    private var last = 0L
    private val frame = Choreographer.FrameCallback { now -> step(now) }

    val value: Float get() = motion.value
    val target: Float get() = motion.target

    private fun step(now: Long) {
        if (!running) return
        // Zgubiona klatka spowalnia ruch, zamiast robić przeskok
        val passed = if (last == 0L) FIRST else ((now - last) / 1e9f).coerceIn(0f, LONGEST)
        last = now
        motion.advance(passed)
        moved(motion.value)
        if (!running) return
        if (motion.resting) {
            running = false
            rested()
        } else {
            Choreographer.getInstance().postFrameCallback(frame)
        }
    }

    fun go(target: Float, pull: Float, speed: Float = motion.speed) {
        motion.target = target
        motion.pull = pull
        motion.speed = speed
        if (!ValueAnimator.areAnimatorsEnabled()) {
            jump(target)
            rested()
            return
        }
        if (running) return
        running = true
        last = 0L
        Choreographer.getInstance().postFrameCallback(frame)
    }

    /** Od razu na miejsce, bez animacji. */
    fun jump(value: Float) {
        running = false
        Choreographer.getInstance().removeFrameCallback(frame)
        motion.value = value
        motion.target = value
        motion.speed = 0f
        moved(value)
    }

    private companion object {
        const val FIRST = 0.008f
        const val LONGEST = 0.032f
    }
}
