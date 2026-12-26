package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/** Pasek zakładek, przewijany w bok. */
@SuppressLint("ViewConstructor")
class Tabs(context: Context, names: List<String>, private val tapped: (Int) -> Unit) : HorizontalScrollView(context) {
    private val row = Ui.row(context)
    private var chosen = -1

    init {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(Ui.dp(context, 28))
        addView(row)
        names.forEachIndexed { index, name ->
            row.addView(Ui.button(context, name) { tapped(index) }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = Ui.dp(context, 8) })
        }
    }

    fun mark(index: Int) {
        if (index == chosen) return
        chosen = index
        for (i in 0 until row.childCount) paint(row.getChildAt(i) as TextView, i == index)
        row.getChildAt(index)?.let { smoothScrollTo(it.left - (width - it.width) / 2, 0) }
    }

    companion object {
        fun paint(chip: TextView, active: Boolean) {
            if (chip.isSelected == active) return
            chip.isSelected = active
            chip.setTextColor(if (active) Ui.ON_ACCENT else Ui.TEXT)
            chip.background = Ui.pressable(chip.context, if (active) Ui.ACCENT else Ui.FIELD, 24)
        }
    }
}
