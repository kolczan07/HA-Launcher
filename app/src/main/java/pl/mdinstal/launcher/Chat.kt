package pl.mdinstal.launcher

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Czat z asystentem: widżet na pulpicie i panel z rozmową. */
object Chat {
    private const val HINT = "Napisz do asystenta"

    /** Kolumna o pełnej wysokości treści: przy dosunięciu do dołu ucinany jest początek, a nie koniec. */
    private class Tail(context: Context) : LinearLayout(context) {
        init {
            orientation = VERTICAL
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    }

    /** Odświeżany widok na pulpicie. */
    class Card(val view: View, val update: () -> Unit)

    fun card(context: Context, item: Item, assistant: Assistant): Card {
        if (item.w == 1) return icon(context, item)
        val talk = Tail(context)
        val input = Ui.row(context).apply {
            background = Ui.round(context, Ui.FIELD, 22)
            setPadding(Ui.dp(context, 14), 0, Ui.dp(context, 14), 0)
            val size = Ui.dp(context, 20)
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_chat)
                imageTintList = ColorStateList.valueOf(Ui.ACCENT)
            }, LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(context, 10) })
            addView(Ui.text(context, HINT, 15f, Ui.MUTED).apply { maxLines = 1 }, Ui.stretch())
        }
        val card = Ui.column(context).apply {
            val side = Ui.dp(context, 12)
            setPadding(side, side, side, side)
            background = Ui.round(context, Ui.CARD, 24)
            // Najnowsze wiadomości są na dole, a nadmiar chowa się u góry
            if (item.h > 1) {
                addView(FrameLayout(context).apply {
                    addView(talk, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
                    ))
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    bottomMargin = Ui.dp(context, 8)
                })
                addView(input, Ui.wide(context, 0, Ui.dp(context, 44)))
            } else {
                addView(input, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT
                ))
            }
        }
        val frame = FrameLayout(context).apply {
            val gap = Ui.dp(context, 5)
            setPadding(gap, gap, gap, gap)
            addView(card)
            contentDescription = "Czat z asystentem"
        }
        var count = lines(assistant).size
        return Card(frame) {
            if (item.h > 1) {
                talk.removeAllViews()
                val shown = lines(assistant)
                if (shown.isEmpty()) talk.addView(Ui.text(context, "O co zapytać dom?", 15f, Ui.MUTED))
                // Na widżecie mieszczą się tylko ostatnie wiadomości
                shown.takeLast(item.h).forEach { talk.addView(bubble(context, it, short = true), side(context, it)) }
                if (shown.size > count) arrive(talk)
                count = shown.size
                if (assistant.pending == "") wait(talk)
            }
        }
    }

    private fun icon(context: Context, item: Item): Card {
        val view = Ui.appIcon(context, label = item.page != Board.DOCK, wallpaper = true)
        view.findViewById<ImageView>(R.id.app_icon).apply {
            val inner = Ui.dp(context, 13)
            setPadding(inner, inner, inner, inner)
            setImageResource(R.drawable.ic_chat)
            background = Ui.round(context, Ui.ACCENT, 27)
            imageTintList = ColorStateList.valueOf(Ui.ON_ACCENT)
        }
        view.findViewById<TextView>(R.id.app_label).text = "Asystent"
        view.contentDescription = "Czat z asystentem"
        return Card(view) {}
    }

    /** Nowa wiadomość wyskakuje od swojej strony. */
    private fun arrive(talk: LinearLayout) {
        val last = talk.getChildAt(talk.childCount - 1) ?: return
        last.alpha = 0f
        last.translationY = Ui.dp(talk.context, 18).toFloat()
        last.animate().alpha(1f).translationY(0f).setDuration(260).start()
        Ui.pop(last, 0.85f)
    }

    /** Dymek czekający na odpowiedź łagodnie pulsuje. */
    private fun wait(talk: LinearLayout) {
        val last = talk.getChildAt(talk.childCount - 1) ?: return
        // Nie startAnimation: element usunięty w trakcie takiej animacji jest rysowany aż do jej końca,
        // więc przy nieskończonej zostawałby na zawsze pod odpowiedzią
        val pulse = ObjectAnimator.ofFloat(last, View.ALPHA, 1f, 0.35f).apply {
            duration = 650
            // Dopiero po wejściu dymka, które też zmienia przezroczystość
            startDelay = 280
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
        }
        last.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) = pulse.cancel()
        })
        pulse.start()
    }

    private fun lines(assistant: Assistant): List<Assistant.Message> = assistant.messages +
        listOfNotNull(assistant.pending?.let { Assistant.Message(Assistant.From.HOME, it.ifBlank { "…" }) })

    private fun bubble(context: Context, message: Assistant.Message, short: Boolean): TextView {
        val mine = message.from == Assistant.From.ME
        return Ui.text(context, message.text, if (short) 14f else 16f, if (mine) Ui.ON_ACCENT else Ui.TEXT).apply {
            val color = when (message.from) {
                Assistant.From.ME -> Ui.ACCENT
                Assistant.From.HOME -> Ui.FIELD
                Assistant.From.ERROR -> Look.ALERT.background
            }
            background = Ui.round(context, color, 18)
            val side = Ui.dp(context, 14)
            val edge = Ui.dp(context, if (short) 6 else 9)
            setPadding(side, edge, side, edge)
            if (short) {
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
            } else {
                setTextIsSelectable(true)
                maxWidth = context.resources.displayMetrics.widthPixels * 8 / 10
            }
        }
    }

    private fun side(context: Context, message: Assistant.Message) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply {
        gravity = if (message.from == Assistant.From.ME) Gravity.END else Gravity.START
        topMargin = Ui.dp(context, 6)
    }

    /** Panel z rozmową i klawiaturą; druga wartość odświeża wiadomości. */
    fun open(context: Context, assistant: Assistant, pipeline: () -> String): Pair<Sheet, () -> Unit> {
        val talk = Ui.column(context)
        val field = EditText(context).apply {
            hint = HINT
            textSize = 16f
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.MUTED)
            background = Ui.round(context, Ui.FIELD, 24)
            val side = Ui.dp(context, 18)
            setPadding(side, Ui.dp(context, 12), side, Ui.dp(context, 12))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            imeOptions = EditorInfo.IME_ACTION_SEND
        }
        fun send() {
            if (assistant.pending != null || field.text.isBlank()) return
            val text = field.text.toString()
            field.setText("")
            assistant.send(text, pipeline())
        }
        field.setOnEditorActionListener { _, _, _ ->
            send()
            true
        }
        val bar = Ui.row(context).apply {
            addView(field, Ui.stretch())
            addView(Ui.iconButton(context, R.drawable.ic_send, "Wyślij", accent = true) { send() })
        }
        val sheet = Sheet(context, "Asystent", talk, bar)
        sheet.stickToEnd = true
        var count = lines(assistant).size
        val update = {
            talk.removeAllViews()
            val shown = lines(assistant)
            if (shown.isEmpty()) {
                talk.addView(Ui.text(context, "Zapytaj o dom albo poproś o włączenie czegoś.", 15f, Ui.MUTED))
            }
            shown.forEach { talk.addView(bubble(context, it, short = false), side(context, it)) }
            if (shown.size > count) arrive(talk)
            count = shown.size
            if (assistant.pending == "") wait(talk)
        }
        update()
        sheet.show()
        field.requestFocus()
        @Suppress("DEPRECATION")
        sheet.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        )
        return sheet to update
    }
}
