package pl.mdinstal.launcher

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.StateListAnimator
import android.animation.TimeInterpolator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Wspólne kolory i klocki interfejsu. */
object Ui {
    var ACCENT = Color.parseColor("#F7941D")
    var ON_ACCENT = Color.parseColor("#14100A")
    var TEXT = Color.parseColor("#F4F7FB")
    var MUTED = Color.parseColor("#A9B6C8")
    var CARD = Color.parseColor("#B3182436")
    var SHEET = Color.parseColor("#F20E1726")

    /** Styl telefonów Pixel, patrz [Prefs.pixel]. */
    var pixel = false

    /** Tło i znak ikon aplikacji w barwach tapety. */
    var ICON_BACK = Color.parseColor("#23324D")
    var ICON_INK = Color.parseColor("#D6E3FF")

    /** Jasny motyw: ciemne ikony paska stanu nad jasnym tłem. */
    var light = false

    /** Tło pól i zwykłych przycisków, czytelne na każdym motywie. */
    val FIELD: Int get() = Themes.alpha(TEXT, 0x22)

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()

    fun round(context: Context, color: Int, radius: Int = 18) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(context, radius).toFloat()
    }

    fun pressable(context: Context, color: Int, radius: Int = 18) = RippleDrawable(
        ColorStateList.valueOf(Themes.alpha(TEXT, 0x33)), round(context, color, radius), null
    )

    fun text(context: Context, value: String, size: Float = 15f, color: Int = TEXT) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
        }

    /** Przycisk o polu dotyku co najmniej 48 dp. */
    fun button(context: Context, label: String, accent: Boolean = false, onClick: () -> Unit) =
        text(context, label, 16f, if (accent) ON_ACCENT else TEXT).apply {
            gravity = Gravity.CENTER
            minHeight = dp(context, 48)
            minWidth = dp(context, 48)
            setPadding(dp(context, 18), 0, dp(context, 18), 0)
            background = pressable(context, if (accent) ACCENT else FIELD, 24)
            setOnClickListener { onClick() }
        }

    /** Okrągły przycisk z ikoną, 48 dp. */
    fun iconButton(context: Context, icon: Int, label: String, accent: Boolean = false, onClick: () -> Unit) =
        ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(if (accent) ON_ACCENT else TEXT)
            val inner = dp(context, 12)
            setPadding(inner, inner, inner, inner)
            background = pressable(context, if (accent) ACCENT else FIELD, 24)
            contentDescription = label
            layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)).apply { marginStart = dp(context, 6) }
            press(this)
            setOnClickListener { onClick() }
        }

    /** Najwyższe odświeżanie ekranu; bez tego telefon może trzymać aplikację na 60 Hz. */
    @Suppress("DEPRECATION")
    fun fast(window: Window) {
        val display = window.windowManager.defaultDisplay
        val now = display.mode
        val best = display.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }

    /** [ready] tuż przed pierwszym narysowaniem, gdy rozmiary są już znane; [start] po nim, z czystą klatką. */
    fun onFirstDraw(view: View, ready: () -> Unit, start: () -> Unit) {
        view.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                view.viewTreeObserver.removeOnPreDrawListener(this)
                ready()
                view.post(start)
                return true
            }
        })
    }

    /** Pojawienie się z lekkim odbiciem. */
    fun pop(view: View, from: Float = 0.7f) {
        view.scaleX = from
        view.scaleY = from
        view.animate().scaleX(1f).scaleY(1f).setDuration(360).setInterpolator(OvershootInterpolator(2.2f)).start()
    }

    /** Lekkie wciśnięcie pod palcem. */
    fun press(view: View) {
        fun scale(to: Float, time: Long, curve: TimeInterpolator) = AnimatorSet().apply {
            playTogether(ObjectAnimator.ofFloat(view, View.SCALE_X, to), ObjectAnimator.ofFloat(view, View.SCALE_Y, to))
            duration = time
            interpolator = curve
        }
        view.stateListAnimator = StateListAnimator().apply {
            addState(intArrayOf(android.R.attr.state_pressed), scale(0.92f, 110, DecelerateInterpolator()))
            addState(intArrayOf(), scale(1f, 320, OvershootInterpolator(3.5f)))
        }
    }

    fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun row(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun wide(context: Context, top: Int = 0, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
            .apply { topMargin = dp(context, top) }

    fun stretch() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    /** Ikona aplikacji z podpisem; w doku bez podpisu. Na tapecie podpis jest zawsze biały. */
    fun appIcon(context: Context, label: Boolean, wallpaper: Boolean = false): LinearLayout = column(context).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, dp(context, 8), 0, dp(context, 8))
        addView(ImageView(context).apply { id = R.id.app_icon }, dp(context, 54), dp(context, 54))
        addView(text(context, "", 12f).apply {
            id = R.id.app_label
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            if (wallpaper) {
                setTextColor(Color.WHITE)
                setShadowLayer(6f, 0f, 1f, Color.BLACK)
            }
            visibility = if (label) View.VISIBLE else View.GONE
        }, wide(context, 4))
    }

    fun bind(view: View, app: AppItem) {
        view.findViewById<ImageView>(R.id.app_icon).setImageDrawable(app.icon)
        view.findViewById<TextView>(R.id.app_label).text = app.label
        view.contentDescription = app.label
    }
}
