package pl.mdinstal.launcher

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build

/** Motywy i kolor akcentu. Kolory trafiają do [Ui], a ekrany odtwarzają się po zmianie. */
object Themes {
    enum class Base(val key: String, val title: String) {
        NAVY("navy", "Granat"), AMOLED("amoled", "AMOLED"), LIGHT("light", "Jasny"), WALLPAPER("wallpaper", "Z tapety")
    }

    enum class Accent(val key: String, val title: String, val color: Int) {
        ORANGE("orange", "Pomarańczowy", 0xFFF7941D.toInt()),
        BLUE("blue", "Niebieski", 0xFF5AA9F5.toInt()),
        GREEN("green", "Zielony", 0xFF6CC04A.toInt()),
        TEAL("teal", "Morski", 0xFF35C2A5.toInt()),
        PURPLE("purple", "Fioletowy", 0xFFA99BF5.toInt()),
        RED("red", "Czerwony", 0xFFF0746C.toInt()),
    }

    /** Rośnie po każdej zmianie wyglądu; ekran główny porównuje ją przy powrocie. */
    var version = 0
        private set

    val bases: List<Base> get() = Base.entries.filter { it != Base.WALLPAPER || Build.VERSION.SDK_INT >= 31 }

    fun base(prefs: Prefs) = bases.firstOrNull { it.key == prefs.theme } ?: Base.NAVY

    fun accent(prefs: Prefs) = Accent.entries.firstOrNull { it.key == prefs.accent } ?: Accent.ORANGE

    /** Kolory motywu; podgląd w ustawieniach pokazuje je bez włączania. */
    class Palette(val text: Int, val muted: Int, val card: Int, val sheet: Int, val light: Boolean = false)

    fun palette(context: Context, base: Base): Palette = when {
        base == Base.AMOLED -> palette("#F4F4F4", "#A8A8A8", "#EE161616", "#FF000000")
        base == Base.LIGHT -> palette("#17202C", "#566273", "#F5FFFFFF", "#FFEDF1F6", light = true)
        base == Base.WALLPAPER && Build.VERSION.SDK_INT >= 31 -> Palette(
            context.getColor(android.R.color.system_neutral1_50),
            context.getColor(android.R.color.system_neutral2_200),
            alpha(context.getColor(android.R.color.system_neutral1_800), 0xEB),
            context.getColor(android.R.color.system_neutral1_900),
        )
        else -> palette("#F4F7FB", "#A9B6C8", "#EB1D2632", "#FF10151D")
    }

    private fun palette(text: String, muted: String, card: String, sheet: String, light: Boolean = false) =
        Palette(Color.parseColor(text), Color.parseColor(muted), Color.parseColor(card), Color.parseColor(sheet), light)

    private var signature: List<Int> = emptyList()

    /** Kolory systemowe zależą od tapety i trybu nocnego; porównanie wykrywa ich zmianę. */
    private fun signature(context: Context, prefs: Prefs): List<Int> = when {
        Build.VERSION.SDK_INT < 31 -> emptyList()
        prefs.pixel || base(prefs) == Base.WALLPAPER -> listOf(
            if (night(context)) 1 else 0, context.getColor(android.R.color.system_accent1_200),
            context.getColor(android.R.color.system_accent2_200), context.getColor(android.R.color.system_neutral1_900),
        )
        else -> emptyList()
    }

    private fun night(context: Context) =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** Zmieniła się tapeta albo tryb nocny, więc kolory trzeba nałożyć od nowa. */
    fun outdated(context: Context, prefs: Prefs) = signature(context, prefs) != signature

    /** Kolory z tapety, jasne albo ciemne razem z telefonem; false: Android ich jeszcze nie ma. */
    private fun pixel(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return false
        fun color(id: Int) = context.getColor(id)
        val night = night(context)
        Ui.light = !night
        if (night) {
            Ui.TEXT = color(android.R.color.system_neutral1_50)
            Ui.MUTED = color(android.R.color.system_neutral2_200)
            Ui.CARD = alpha(color(android.R.color.system_neutral1_800), 0xF2)
            Ui.SHEET = color(android.R.color.system_neutral1_900)
            Ui.ACCENT = color(android.R.color.system_accent1_200)
            Ui.ON_ACCENT = color(android.R.color.system_accent1_900)
            Ui.ICON_BACK = color(android.R.color.system_accent2_800)
            Ui.ICON_INK = color(android.R.color.system_accent1_100)
        } else {
            Ui.TEXT = color(android.R.color.system_neutral1_900)
            Ui.MUTED = color(android.R.color.system_neutral2_700)
            Ui.CARD = alpha(color(android.R.color.system_neutral1_50), 0xF7)
            Ui.SHEET = color(android.R.color.system_neutral1_100)
            Ui.ACCENT = color(android.R.color.system_accent1_600)
            Ui.ON_ACCENT = color(android.R.color.system_accent1_0)
            Ui.ICON_BACK = color(android.R.color.system_accent1_100)
            Ui.ICON_INK = color(android.R.color.system_accent1_700)
        }
        return true
    }

    fun apply(context: Context, prefs: Prefs) {
        version++
        signature = signature(context, prefs)
        Ui.pixel = prefs.pixel
        if (prefs.pixel && pixel(context)) return
        val base = base(prefs)
        val colors = palette(context, base)
        Ui.TEXT = colors.text
        Ui.MUTED = colors.muted
        Ui.CARD = colors.card
        Ui.SHEET = colors.sheet
        Ui.light = colors.light
        if (base == Base.WALLPAPER && Build.VERSION.SDK_INT >= 31) {
            Ui.ACCENT = context.getColor(android.R.color.system_accent1_200)
            Ui.ON_ACCENT = context.getColor(android.R.color.system_accent1_900)
        } else {
            Ui.ACCENT = accent(prefs).color
            Ui.ON_ACCENT = Color.parseColor("#14100A")
        }
    }

    fun alpha(color: Int, alpha: Int) = (color and 0xFFFFFF) or (alpha shl 24)

    /** Wywołać przed super.onCreate. */
    fun style(activity: Activity, home: Boolean) {
        activity.setTheme(
            when {
                home && Ui.light -> R.style.Theme_App_Home_Light
                home -> R.style.Theme_App_Home
                Ui.light -> R.style.Theme_App_Light
                else -> R.style.Theme_App
            }
        )
        Ui.fast(activity.window)
    }
}
