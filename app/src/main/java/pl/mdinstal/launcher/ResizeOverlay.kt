package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt

/** Ramka z uchwytami do zmiany rozmiaru. Dotknięcie poza uchwytem kończy. */
@SuppressLint("ViewConstructor")
class ResizeOverlay(
    context: Context,
    private val cells: () -> CellLayout?,
    private val item: () -> Item?,
    private val resize: (x: Int, y: Int, w: Int, h: Int) -> Unit,
    private val done: () -> Unit,
) : View(context) {
    private enum class Side { LEFT, RIGHT, TOP, BOTTOM }

    private val reach = Ui.dp(context, 30)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.ACCENT }
    private var side: Side? = null

    /** Położenie elementu we współrzędnych tego widoku. */
    private fun frame(): Rect? {
        val layout = cells() ?: return null
        val now = item() ?: return null
        val theirs = IntArray(2).also { layout.getLocationInWindow(it) }
        val mine = IntArray(2).also { getLocationInWindow(it) }
        return layout.cell(now.x, now.y, now.w, now.h).apply { offset(theirs[0] - mine[0], theirs[1] - mine[1]) }
    }

    override fun onDraw(canvas: Canvas) {
        val rect = frame() ?: return
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = Ui.dp(context, 2).toFloat()
        val radius = Ui.dp(context, 18).toFloat()
        canvas.drawRoundRect(
            rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), radius, radius, paint
        )
        paint.style = Paint.Style.FILL
        val dot = Ui.dp(context, 9).toFloat()
        canvas.drawCircle(rect.left.toFloat(), rect.exactCenterY(), dot, paint)
        canvas.drawCircle(rect.right.toFloat(), rect.exactCenterY(), dot, paint)
        canvas.drawCircle(rect.exactCenterX(), rect.top.toFloat(), dot, paint)
        canvas.drawCircle(rect.exactCenterX(), rect.bottom.toFloat(), dot, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val rect = frame()
        val now = item()
        val one = cells()?.cell(0, 0, 1, 1)
        if (rect == null || now == null || one == null || one.isEmpty) {
            done()
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fun near(x: Int, y: Int) = abs(event.x - x) < reach && abs(event.y - y) < reach
                side = when {
                    near(rect.right, rect.centerY()) -> Side.RIGHT
                    near(rect.centerX(), rect.bottom) -> Side.BOTTOM
                    near(rect.left, rect.centerY()) -> Side.LEFT
                    near(rect.centerX(), rect.top) -> Side.TOP
                    else -> null
                }
                if (side == null) done()
            }
            MotionEvent.ACTION_MOVE -> {
                val column = now.x + ((event.x - rect.left) / one.width()).roundToInt()
                val row = now.y + ((event.y - rect.top) / one.height()).roundToInt()
                when (side) {
                    Side.RIGHT -> resize(now.x, now.y, column - now.x, now.h)
                    Side.BOTTOM -> resize(now.x, now.y, now.w, row - now.y)
                    Side.LEFT -> resize(column, now.y, now.x + now.w - column, now.h)
                    Side.TOP -> resize(now.x, row, now.w, now.y + now.h - row)
                    null -> Unit
                }
                invalidate()
            }
        }
        return true
    }
}
