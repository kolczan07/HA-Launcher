package pl.mdinstal.launcher

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow

/** Małe, półprzezroczyste menu przy przytrzymanym elemencie. */
object Bubble {
    /** [near]: element w oknie widoku [root]; menu staje pod nim, a gdy brak miejsca, nad nim. */
    fun show(root: View, near: Rect, actions: List<Sheet.Action>): PopupWindow {
        val context = root.context
        val box = Ui.column(context).apply {
            background = Ui.round(context, Themes.alpha(Ui.SHEET, 0xE6), 22).apply {
                setStroke(Ui.dp(context, 1), Themes.alpha(Ui.TEXT, 0x1A))
            }
            val edge = Ui.dp(context, 6)
            setPadding(edge, edge, edge, edge)
            minimumWidth = Ui.dp(context, 184)
        }
        val window = PopupWindow(box, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, true)
        window.isOutsideTouchable = true
        window.animationStyle = 0
        actions.forEach { action ->
            box.addView(row(context, action) {
                window.dismiss()
                action.run()
            }, Ui.wide(context))
        }
        box.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.AT_MOST),
        )
        val width = box.measuredWidth
        val height = box.measuredHeight
        val margin = Ui.dp(context, 12)
        val gap = Ui.dp(context, 4)
        val left = (near.centerX() - width / 2).coerceIn(margin, (root.width - width - margin).coerceAtLeast(margin))
        val below = near.bottom + gap + height <= root.height - Ui.dp(context, 48)
        val top = (if (below) near.bottom + gap else near.top - gap - height)
            .coerceIn(margin * 3, (root.height - height - margin * 4).coerceAtLeast(margin * 3))
        window.showAtLocation(root, Gravity.NO_GRAVITY, left, top)
        // Menu wyrasta z miejsca pod palcem
        box.pivotX = (near.centerX() - left).toFloat().coerceIn(0f, width.toFloat())
        box.pivotY = if (below) 0f else height.toFloat()
        box.scaleX = 0.86f
        box.scaleY = 0.86f
        box.alpha = 0f
        box.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(180).setInterpolator(DecelerateInterpolator(2f)).start()
        return window
    }

    private fun row(context: Context, action: Sheet.Action, click: () -> Unit): View = Ui.row(context).apply {
        minimumHeight = Ui.dp(context, 46)
        background = Ui.pressable(context, 0, 16)
        setPadding(Ui.dp(context, 14), 0, Ui.dp(context, 20), 0)
        val size = Ui.dp(context, 20)
        addView(ImageView(context).apply {
            setImageResource(action.icon)
            imageTintList = ColorStateList.valueOf(Ui.MUTED)
        }, LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(context, 14) })
        addView(Ui.text(context, action.label, 15f))
        setOnClickListener { click() }
    }
}
