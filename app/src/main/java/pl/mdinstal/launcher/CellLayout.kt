package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup

/** Jedna strona pulpitu albo dok: rozkłada elementy na siatce. */
class CellLayout(context: Context, page: Int) : ViewGroup(context) {
    /** Numer strony; rośnie, gdy po lewej przybywa ekran. */
    var page = page
        private set

    fun shift() {
        page++
    }

    private val cols = Board.cols(page)
    private val rows = Board.rows(page)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Themes.alpha(Ui.ACCENT, 0x55) }
    private var mark: Rect? = null

    private class Params(val item: Item) : LayoutParams(0, 0)

    /** Ostatnie dotknięcie; przy nim otwiera się menu pulpitu. */
    var touchX = 0f
        private set
    var touchY = 0f
        private set

    var onDoubleTap: () -> Unit = {}
    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(event: MotionEvent): Boolean {
            onDoubleTap()
            return true
        }
    }).apply { setIsLongpressEnabled(false) }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            touchX = event.x
            touchY = event.y
        }
        taps.onTouchEvent(event)
        return super.onTouchEvent(event)
    }

    init {
        setWillNotDraw(false)
    }

    fun add(view: View, item: Item) = addView(view, Params(item))

    fun cell(x: Int, y: Int, w: Int, h: Int) = Rect(
        width * x / cols, height * y / rows, width * (x + w) / cols, height * (y + h) / rows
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
                MeasureSpec.makeMeasureSpec(width * item.w / cols, MeasureSpec.EXACTLY),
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
