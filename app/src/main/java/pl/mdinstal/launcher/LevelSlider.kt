package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.roundToInt

/** Szeroki suwak z ikoną i wartością w środku. Wartość wysyła dopiero po puszczeniu palca. */
@SuppressLint("ViewConstructor")
class LevelSlider(
    context: Context,
    icon: Int,
    private val title: String,
    private val low: Int,
    private val high: Int,
    private val unit: String = "%",
    private val step: Int = 1,
    private val gradient: IntArray? = null,
    private val done: (Int) -> Unit,
) : View(context) {
    private val picture = context.getDrawable(icon)?.mutate()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = Ui.dp(context, 16).toFloat() }
    private val clip = Path()
    private var value = low
    private var dragging = false
    private var downX = 0f
    private var startValue = low

    init {
        isFocusable = true
        contentDescription = title
    }

    /** Stan z HA; w trakcie przesuwania czeka, żeby suwak nie uciekał spod palca. */
    fun set(next: Int) {
        if (dragging || next.coerceIn(low, high) == value) return
        value = next.coerceIn(low, high)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        clip.rewind()
        val radius = Ui.dp(context, 20).toFloat()
        clip.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), radius, radius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        val part = (value - low).toFloat() / (high - low)
        val end = width * part
        canvas.save()
        canvas.clipPath(clip)
        val ink = if (gradient != null) {
            paint.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, gradient, null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = null
            // Znacznik zamiast wypełnienia: cały pasek pokazuje dostępne barwy
            val half = Ui.dp(context, 3).toFloat()
            val at = end.coerceIn(half * 2, width - half * 2)
            paint.color = Ui.ON_ACCENT
            canvas.drawRect(at - half, 0f, at + half, height.toFloat(), paint)
            Ui.ON_ACCENT
        } else {
            canvas.drawColor(Ui.FIELD)
            paint.color = Ui.ACCENT
            canvas.drawRect(0f, 0f, end, height.toFloat(), paint)
            Ui.ON_ACCENT
        }
        val size = Ui.dp(context, 24)
        val left = Ui.dp(context, 16)
        val top = (height - size) / 2
        // Napis poza wypełnieniem musi być w kolorze tekstu
        picture?.setTint(if (gradient != null || end > left + size) ink else Ui.TEXT)
        picture?.setBounds(left, top, left + size, top + size)
        picture?.draw(canvas)
        val text = "$value$unit"
        val x = width - left - label.measureText(text)
        label.color = if (gradient != null || end > width - left) ink else Ui.TEXT
        if (gradient == null && end > x && end <= width - left) label.color = Ui.TEXT
        canvas.drawText(text, x, height / 2f - (label.ascent() + label.descent()) / 2, label)
        canvas.restore()
    }

    private fun move(x: Float) {
        val raw = startValue + (x - downX) / width * (high - low)
        value = ((raw / step).roundToInt() * step).coerceIn(low, high)
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                startValue = value
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(event.x - downX) > slop) {
                    dragging = true
                    downX = event.x
                    parent.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) move(event.x)
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) {
                    // Zwykłe dotknięcie ustawia wartość w tym miejscu
                    downX = 0f
                    startValue = low
                    move(event.x)
                }
                dragging = false
                done(value)
            }
            MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                value = startValue
                invalidate()
            }
        }
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.text = "$value$unit"
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val way = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> 1
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -1
            else -> return super.performAccessibilityAction(action, arguments)
        }
        value = (value + way * (high - low) / 10).coerceIn(low, high)
        invalidate()
        done(value)
        return true
    }
}
