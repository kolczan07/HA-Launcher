package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

/** Panel wysuwany od dołu. Zamyka go dotknięcie obok, Wstecz albo pociągnięcie nagłówka w dół. */
class Sheet(
    context: Context,
    title: String?,
    private val content: View,
    private val footer: View? = null,
) : Dialog(context, android.R.style.Theme_Translucent_NoTitleBar) {
    /** [picture] to kolorowa ikona zamiast [icon]; [large]: podgląd widżetu, doczytywany w tle przez [load]. */
    class Action(
        val icon: Int,
        val label: String,
        val picture: Drawable? = null,
        val note: String = "",
        val load: (() -> Drawable?)? = null,
        val run: () -> Unit,
    )

    private val screen = FrameLayout(context)
    private val shade = View(context)
    private val panel = Ui.column(context)
    private val heading: TextView = Ui.text(context, title ?: "", 20f)
    private var closing = false

    /** Rozmowa trzyma się końca także po wysunięciu klawiatury. */
    var stickToEnd = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shade.setBackgroundColor(Color.parseColor("#99000000"))
        shade.setOnClickListener { dismiss() }
        screen.addView(shade)

        val radius = Ui.dp(context, 28).toFloat()
        panel.background = Ui.round(context, Themes.alpha(Ui.SHEET, 0xFF)).apply {
            cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        }
        panel.isClickable = true
        panel.addView(header(), Ui.wide(context))
        (content.parent as? ViewGroup)?.removeView(content)
        panel.addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
            if (stickToEnd) {
                val down = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                    if (bottom - top != oldBottom - oldTop) post { scrollTo(0, content.height) }
                }
                addOnLayoutChangeListener(down)
                content.addOnLayoutChangeListener(down)
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            // Waga oddaje miejsce stopce, a wysokość i tak wynika z treści
            height = LinearLayout.LayoutParams.WRAP_CONTENT
        })
        footer?.let { panel.addView(it, Ui.wide(context, 14)) }
        screen.addView(panel, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        ))
        pad(0, 0)
        setContentView(screen)
        window?.apply {
            isNavigationBarContrastEnforced = false
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if (Build.VERSION.SDK_INT >= 30) {
                addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                @Suppress("DEPRECATION")
                statusBarColor = Color.TRANSPARENT
                @Suppress("DEPRECATION")
                navigationBarColor = Color.TRANSPARENT
                setDecorFitsSystemWindows(false)
                val mask = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                insetsController?.setSystemBarsAppearance(if (Ui.light) mask else 0, mask)
                screen.setOnApplyWindowInsetsListener { _, insets ->
                    val bars = insets.getInsets(
                        WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()
                    )
                    pad(bars.top, bars.bottom)
                    insets
                }
            }
        }
        shade.alpha = 0f
        shade.animate().alpha(1f).setDuration(200).start()
        panel.translationY = Ui.dp(context, 320).toFloat()
        panel.animate().translationY(0f).setDuration(380).setInterpolator(DecelerateInterpolator(2.2f)).start()
        // Wiersze wjeżdżają jeden po drugim; dalsze i tak są poza ekranem
        (content as? LinearLayout)?.let { list ->
            for (index in 0 until minOf(list.childCount, 12)) {
                list.getChildAt(index).apply {
                    alpha = 0f
                    translationY = Ui.dp(context, 26).toFloat()
                    animate().alpha(1f).translationY(0f).setStartDelay(60L + index * 28L).setDuration(300)
                        .setInterpolator(DecelerateInterpolator(1.8f)).start()
                }
            }
        }
    }

    private fun pad(top: Int, bottom: Int) {
        val side = Ui.dp(context, 18)
        panel.setPadding(side, 0, side, bottom + side)
        (panel.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.topMargin = top + Ui.dp(context, 40)
            panel.layoutParams = it
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun header(): View = Ui.column(context).apply {
        val bar = View(context).apply { background = Ui.round(context, Themes.alpha(Ui.MUTED, 0x80), 2) }
        addView(bar, LinearLayout.LayoutParams(Ui.dp(context, 40), Ui.dp(context, 4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = Ui.dp(context, 12)
            bottomMargin = Ui.dp(context, 14)
        })
        addView(heading, Ui.wide(context).apply { bottomMargin = Ui.dp(context, 12) })
        heading.visibility = if (heading.text.isEmpty()) View.GONE else View.VISIBLE
        var start = 0f
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> start = event.rawY
                MotionEvent.ACTION_MOVE -> panel.translationY = (event.rawY - start).coerceAtLeast(0f)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    if (panel.translationY > Ui.dp(context, 70)) dismiss()
                    else panel.animate().translationY(0f).setDuration(150).start()
            }
            true
        }
    }

    fun rename(title: String) {
        heading.text = title
        heading.visibility = View.VISIBLE
    }

    override fun dismiss() {
        if (closing) return
        closing = true
        if (!panel.isAttachedToWindow) {
            closeNow()
            return
        }
        shade.animate().alpha(0f).setDuration(160).start()
        panel.animate().translationY(panel.height.toFloat()).setDuration(240).withEndAction { closeNow() }.start()
    }

    /** Bez animacji, gdy ekran właśnie znika. */
    fun closeNow() {
        closing = true
        // Ekran pod spodem mógł już zostać zamknięty
        runCatching { super.dismiss() }
    }

    companion object {
        private fun line(
            context: Context, label: String, icon: Int?, picture: Drawable? = null, click: (View) -> Unit,
        ): LinearLayout =
            Ui.row(context).apply {
                minimumHeight = Ui.dp(context, 56)
                background = Ui.pressable(context, 0, 16)
                val image = ImageView(context).apply {
                    id = R.id.app_icon
                    icon?.let(::setImageResource)
                    imageTintList = ColorStateList.valueOf(Ui.ACCENT)
                }
                if (picture != null) {
                    val side = Ui.dp(context, 38)
                    addView(ImageView(context).apply { setImageDrawable(picture) }, LinearLayout.LayoutParams(side, side).apply {
                        marginEnd = Ui.dp(context, 14)
                    })
                    addView(Ui.text(context, label, 16f), Ui.stretch())
                }
                val size = Ui.dp(context, 24)
                // Przy kolorowej ikonie znak zaznaczenia przechodzi na koniec wiersza
                addView(image, LinearLayout.LayoutParams(size, size).apply {
                    marginStart = Ui.dp(context, 4)
                    marginEnd = Ui.dp(context, 18)
                })
                if (picture == null) addView(Ui.text(context, label, 16f), Ui.stretch())
                setOnClickListener(click)
            }

        fun menu(context: Context, title: String?, actions: List<Action>): Sheet {
            val column = Ui.column(context)
            val sheet = Sheet(context, title, column)
            actions.forEach { action ->
                val row = line(context, action.label, action.icon.takeIf { action.picture == null }, action.picture) {
                    sheet.dismiss()
                    action.run()
                }
                if (action.load != null) column.addView(preview(context, action, row, sheet), Ui.wide(context, 10))
                else column.addView(row, Ui.wide(context))
            }
            sheet.show()
            return sheet
        }

        /** Karta z podglądem, który wczytuje się w tle. */
        private fun preview(context: Context, action: Action, row: View, sheet: Sheet): View = Ui.column(context).apply {
            background = Ui.pressable(context, Ui.FIELD, 22)
            val side = Ui.dp(context, 14)
            setPadding(side, side, side, side)
            val image = ImageView(context).apply {
                adjustViewBounds = true
                maxHeight = Ui.dp(context, 150)
                visibility = View.GONE
            }
            addView(image, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(Ui.text(context, action.label, 16f), Ui.wide(context, 8))
            if (action.note.isNotEmpty()) addView(Ui.text(context, action.note, 13f, Ui.MUTED))
            setOnClickListener { row.performClick() }
            thread(name = "preview") {
                val drawable = runCatching { action.load?.invoke() }.getOrNull() ?: return@thread
                post {
                    if (!sheet.isShowing) return@post
                    image.setImageDrawable(drawable)
                    image.visibility = View.VISIBLE
                    image.alpha = 0f
                    image.animate().alpha(1f).setDuration(220).start()
                }
            }
        }

        fun choice(
            context: Context, title: String, names: List<String>, current: Int,
            pictures: List<Drawable> = emptyList(), done: (Int) -> Unit,
        ) {
            val column = Ui.column(context)
            val sheet = Sheet(context, title, column)
            names.forEachIndexed { index, name ->
                val icon = if (index == current) R.drawable.ic_check else null
                column.addView(line(context, name, icon, pictures.getOrNull(index)) {
                    sheet.dismiss()
                    done(index)
                }.apply { isSelected = index == current }, Ui.wide(context))
            }
            sheet.show()
        }

        /** Zaznaczenia trafiają wprost do [on]; [done] tylko po „Zapisz”. */
        fun multi(
            context: Context, title: String, names: List<String>, on: BooleanArray,
            pictures: List<Drawable> = emptyList(), done: () -> Unit,
        ) {
            val column = Ui.column(context)
            lateinit var sheet: Sheet
            val save = Ui.button(context, "Zapisz", accent = true) {
                sheet.dismiss()
                done()
            }
            sheet = Sheet(context, title, column, save)
            names.forEachIndexed { index, name ->
                column.addView(line(context, name, null, pictures.getOrNull(index)) { view ->
                    on[index] = !on[index]
                    mark(view, on[index])
                }.also { mark(it, on[index]) }, Ui.wide(context))
            }
            sheet.show()
        }

        private fun mark(view: View, on: Boolean) {
            view.findViewById<ImageView>(R.id.app_icon).setImageResource(if (on) R.drawable.ic_check else 0)
            view.isSelected = on
        }

        fun ask(context: Context, title: String, value: String, done: (String) -> Unit) {
            val field = EditText(context).apply {
                setText(value)
                isSingleLine = true
                textSize = 17f
                setTextColor(Ui.TEXT)
                setSelection(text.length)
                background = Ui.round(context, Ui.FIELD, 16)
                val side = Ui.dp(context, 16)
                setPadding(side, side, side, side)
            }
            lateinit var sheet: Sheet
            val save = Ui.button(context, "Zapisz", accent = true) {
                sheet.dismiss()
                done(field.text.toString().trim())
            }
            sheet = Sheet(context, title, field, save)
            sheet.show()
            field.requestFocus()
            sheet.window?.setSoftInputMode(
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
            )
        }

        fun message(context: Context, title: String, text: String?, yes: String, done: () -> Unit) {
            lateinit var sheet: Sheet
            val buttons = Ui.row(context).apply {
                addView(Ui.button(context, "Anuluj") { sheet.dismiss() }, Ui.stretch())
                addView(Ui.button(context, yes, accent = true) {
                    sheet.dismiss()
                    done()
                }, Ui.stretch().apply { marginStart = Ui.dp(context, 10) })
            }
            val body = Ui.text(context, text ?: "", 15f, Ui.MUTED).apply {
                setTextIsSelectable(true)
                visibility = if (text == null) View.GONE else View.VISIBLE
            }
            sheet = Sheet(context, title, body, buttons)
            sheet.show()
        }
    }
}
