package pl.mdinstal.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.abs

/** Kropki stron; bieżąca jest wydłużona i przechodzi w sąsiednią razem z palcem. */
class PageDots(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        setShadowLayer(Ui.dp(context, 2).toFloat(), 0f, 1f, 0x99000000.toInt())
    }
    private var count = 0
    private var position = 0f

    fun set(count: Int, position: Float) {
        if (count == this.count && position == this.position) return
        this.count = count
        this.position = position
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (count < 2) return
        val size = Ui.dp(context, 6).toFloat()
        val gap = Ui.dp(context, 7).toFloat()
        val extra = Ui.dp(context, 12).toFloat()
        var x = (width - count * size - (count - 1) * gap - extra) / 2
        val y = (height - size) / 2
        for (index in 0 until count) {
            val near = (1 - abs(position - index)).coerceIn(0f, 1f)
            val length = size + extra * near
            paint.alpha = (120 + 135 * near).toInt()
            canvas.drawRoundRect(x, y, x + length, y + size, size / 2, size / 2, paint)
            x += length + gap
        }
    }
}
