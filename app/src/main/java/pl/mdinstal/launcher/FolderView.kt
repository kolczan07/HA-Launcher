package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView

/** Otwarty folder nad pulpitem. Dotknięcie obok zamyka. */
@SuppressLint("ViewConstructor")
class FolderView(
    context: Context,
    private val apps: Apps,
    private val open: (AppItem, View?) -> Unit,
    private val hold: (View, Item, String) -> Unit,
    private val rename: (Item, String) -> Unit,
) : FrameLayout(context) {
    private var item: Item? = null
    private var title: EditText? = null

    val isOpen: Boolean get() = visibility == View.VISIBLE

    init {
        visibility = View.GONE
        setBackgroundColor(Color.parseColor("#99000000"))
        setOnClickListener { hide() }
    }

    fun show(folder: Item) {
        item = folder
        removeAllViews()
        val card = Ui.column(context).apply {
            background = Ui.round(context, Ui.SHEET, 28)
            val side = Ui.dp(context, 16)
            setPadding(side, side, side, side)
            isClickable = true
        }
        title = EditText(context).apply {
            setText(folder.name)
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Ui.TEXT)
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        card.addView(title, Ui.wide(context))
        val grid = Ui.column(context)
        folder.apps.mapNotNull { key -> apps[key]?.let { key to it } }.chunked(4).forEach { line ->
            val row = Ui.row(context)
            line.forEach { (key, app) -> row.addView(icon(folder, key, app), Ui.stretch()) }
            repeat(4 - line.size) { row.addView(View(context), Ui.stretch()) }
            grid.addView(row, Ui.wide(context))
        }
        card.addView(ScrollView(context).apply { addView(grid) }, Ui.wide(context, 8))
        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        visibility = View.VISIBLE
        alpha = 0f
        animate().alpha(1f).setDuration(140).start()
        card.scaleX = 0.85f
        card.scaleY = 0.85f
        card.animate().scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun icon(folder: Item, key: String, app: AppItem): View =
        Ui.appIcon(context, label = true).also { view ->
            Ui.bind(view, app)
            view.setOnClickListener { open(app, view) }
            view.setOnLongClickListener {
                hold(view, folder, key)
                true
            }
        }

    fun hide() {
        if (!isOpen) return
        // Widoki zostają do następnego otwarcia, bo jeden z nich może być właśnie przeciągany
        visibility = View.GONE
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        val name = title?.text.toString().trim()
        item?.let { if (name.isNotEmpty() && name != it.name) rename(it, name) }
    }
}
