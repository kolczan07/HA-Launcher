package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout

/** Miejsce upuszczenia: przygaszona ikona, która rozjaśnia się i podpisuje pod przeciąganym elementem. */
@SuppressLint("ViewConstructor")
class DropIcon(context: Context, icon: Int, label: String, private val mark: Int) : LinearLayout(context) {
    private val image = ImageView(context)
    private val caption = Ui.text(context, label, 12f, Color.WHITE)
    private var hot = true

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val side = Ui.dp(context, 22)
        setPadding(side, Ui.dp(context, 8), side, Ui.dp(context, 8))
        val size = Ui.dp(context, 54)
        val inner = Ui.dp(context, 15)
        image.setPadding(inner, inner, inner, inner)
        addView(image, LayoutParams(size, size))
        caption.setShadowLayer(8f, 0f, 1f, Color.BLACK)
        addView(caption, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(context, 6)
        })
        set(icon, label)
        light(false)
    }

    fun set(icon: Int, label: String) {
        image.setImageResource(icon)
        caption.text = label
        contentDescription = label
    }

    fun light(on: Boolean) {
        if (on == hot) return
        hot = on
        image.background = Ui.round(context, if (on) 0xF2FFFFFF.toInt() else 0x4D000000, 27)
        image.imageTintList = ColorStateList.valueOf(if (on) mark else 0xCCFFFFFF.toInt())
        val scale = if (on) 1.16f else 1f
        image.animate().scaleX(scale).scaleY(scale).setDuration(160).setInterpolator(DecelerateInterpolator()).start()
        caption.animate().alpha(if (on) 1f else 0f).setDuration(120).start()
    }
}
