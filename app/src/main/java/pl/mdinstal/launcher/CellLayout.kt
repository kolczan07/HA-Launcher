package pl.mdinstal.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup

/** Jedna strona pulpitu albo dok: rozkłada elementy na siatce. */
class CellLayout(context: Context, val page: Int) : ViewGroup(context) {
    private val rows = Board.rows(page)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55F7941D }
    private var mark: Rect? = null

    private class Params(val item: Item) : LayoutParams(0, 0)

    init {
        setWillNotDraw(false)
    }

    fun add(view: View, item: Item) = addView(view, Params(item))

    fun cell(x: Int, y: Int, w: Int, h: Int) = Rect(
        width * x / Board.COLS, height * y / rows, width * (x + w) / Board.COLS, height * (y + h) / rows
    )

    /** Podświetlenie miejsca upuszczenia; null je gasi. */
    fun highlight(rect: Rect?) {
        if (mark == rect) return
        mark = rect
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        for (i in 0 until childCount) {
            val item = (getChildAt(i).layoutParams as Params).item
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(width * item.w / Board.COLS, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height * item.h / rows, MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val item = (getChildAt(i).layoutParams as Params).item
            val rect = cell(item.x, item.y, item.w, item.h)
            getChildAt(i).layout(rect.left, rect.top, rect.right, rect.bottom)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val rect = mark ?: return
        val radius = Ui.dp(context, 18).toFloat()
        canvas.drawRoundRect(
            rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), radius, radius, paint
        )
    }
}
