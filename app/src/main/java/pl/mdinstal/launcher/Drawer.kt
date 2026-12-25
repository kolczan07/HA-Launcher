package pl.mdinstal.launcher

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.LinearLayout

/** Lista wszystkich aplikacji z wyszukiwarką. */
class Drawer(
    context: Context,
    private val apps: Apps,
    private val open: (AppItem) -> Unit,
    private val menu: (View, AppItem) -> Unit,
) : LinearLayout(context) {
    private var shown: List<AppItem> = emptyList()

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            (convertView ?: Ui.appIcon(context, label = true)).also { Ui.bind(it, shown[position]) }
    }

    private val search = EditText(context).apply {
        hint = "Szukaj aplikacji"
        textSize = 17f
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.MUTED)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        background = Ui.round(context, android.graphics.Color.parseColor("#26FFFFFF"), 26)
        setPadding(Ui.dp(context, 20), 0, Ui.dp(context, 20), 0)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refresh()
        })
        // Enter otwiera pierwszy wynik
        setOnEditorActionListener { _, _, _ ->
            shown.firstOrNull()?.takeIf { text.isNotBlank() }?.let(open)
            true
        }
    }

    private val grid = GridView(context).apply {
        numColumns = 4
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        setPadding(0, Ui.dp(context, 8), 0, Ui.dp(context, 24))
        setOnItemClickListener { _, _, position, _ -> open(shown[position]) }
        setOnItemLongClickListener { _, view, position, _ ->
            menu(view, shown[position])
            true
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.SHEET)
        isClickable = true
        visibility = View.GONE
        addView(search, Ui.wide(context, 12, Ui.dp(context, 52)))
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        grid.adapter = adapter
    }

    val isOpen: Boolean get() = visibility == View.VISIBLE

    fun refresh() {
        shown = apps.search(search.text.toString())
        adapter.notifyDataSetChanged()
    }

    fun show() {
        if (isOpen) return
        search.setText("")
        refresh()
        grid.setSelection(0)
        visibility = View.VISIBLE
        translationY = height * 0.15f
        alpha = 0f
        animate().translationY(0f).alpha(1f).setDuration(180).start()
    }

    fun hide() {
        if (!isOpen) return
        animate().cancel()
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        search.clearFocus()
        visibility = View.GONE
    }
}
