package pl.mdinstal.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.DecelerateInterpolator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Wykres liniowy; [small] to wersja na kafelek, bez opisów. */
class ChartView(context: Context, private val small: Boolean, private val unit: String = "") : View(context) {
    private var source: List<Point>? = null
    private var points: List<Point> = emptyList()
    private var color = Ui.ACCENT
    private val path = Path()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 2).toFloat()
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val grid = Paint().apply { color = Themes.alpha(Ui.MUTED, 0x40) }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.MUTED
        textSize = 12 * resources.displayMetrics.scaledDensity
    }

    fun set(values: List<Point>, color: Int = Ui.ACCENT) {
        if (values === source && color == this.color) return
        val first = points.size < 2
        source = values
        this.color = color
        points = History.thin(values, if (small) 48 else 160)
        if (!small && points.isNotEmpty()) {
            val low = values.minOf { it.value }
            val high = values.maxOf { it.value }
            contentDescription = "Wykres, od ${Format.value(low, unit)} do ${Format.value(high, unit)}"
        }
        if (first && points.size >= 2) {
            reveal?.cancel()
            reveal = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 800
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    shown = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
        invalidate()
    }

    private var reveal: ValueAnimator? = null
    private var shown = 1f

    override fun onDraw(canvas: Canvas) {
        if (points.size < 2) return
        val pad = Ui.dp(context, 3).toFloat()
        val row = if (small) 0f else label.textSize * 1.5f
        val top = pad + row
        val bottom = height - pad - row
        val low = points.minOf { it.value }
        val high = points.maxOf { it.value }
        // Stała wartość ma iść środkiem
        val span = (high - low).takeIf { it > 1e-9 }
        val from = points.first().time
        val time = (points.last().time - from).takeIf { it > 0 } ?: return
        if (!small) {
            canvas.drawRect(0f, top, width.toFloat(), top + 1, grid)
            canvas.drawRect(0f, bottom, width.toFloat(), bottom + 1, grid)
            canvas.drawText(Format.value(high, unit), 0f, top - label.textSize * 0.4f, label)
            canvas.drawText(Format.value(low, unit), 0f, bottom - label.textSize * 0.4f, label)
            val format = DateTimeFormatter.ofPattern(if (time > 100_000) "d.MM" else "HH:mm", Locale.ROOT)
                .withZone(ZoneId.systemDefault())
            val start = format.format(Instant.ofEpochSecond(from.toLong()))
            val end = format.format(Instant.ofEpochSecond(points.last().time.toLong()))
            canvas.drawText(start, 0f, height - pad, label)
            canvas.drawText(end, width - label.measureText(end), height - pad, label)
        }
        path.rewind()
        points.forEachIndexed { index, point ->
            val x = (pad + (point.time - from) / time * (width - 2 * pad)).toFloat()
            val y = if (span == null) (top + bottom) / 2 else (bottom - (point.value - low) / span * (bottom - top)).toFloat()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        line.color = color
        canvas.save()
        canvas.clipRect(0f, 0f, width * shown, height.toFloat())
        canvas.drawPath(path, line)
        canvas.restore()
    }
}
