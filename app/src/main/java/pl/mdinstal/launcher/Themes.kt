package pl.mdinstal.launcher

import android.app.Activity
import android.content.Context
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

    fun apply(context: Context, prefs: Prefs) {
        version++
        Ui.ACCENT = accent(prefs).color
        Ui.ON_ACCENT = Color.parseColor("#14100A")
        Ui.light = false
        when (base(prefs)) {
            Base.NAVY -> colors("#F4F7FB", "#A9B6C8", "#B3182436", "#F20E1726")
            Base.AMOLED -> colors("#F4F4F4", "#A8A8A8", "#CC101010", "#FF000000")
            Base.LIGHT -> {
                Ui.light = true
                colors("#17202C", "#566273", "#E6FFFFFF", "#FAF1F4F8")
            }
            Base.WALLPAPER -> if (Build.VERSION.SDK_INT >= 31) {
                Ui.TEXT = context.getColor(android.R.color.system_neutral1_50)
                Ui.MUTED = context.getColor(android.R.color.system_neutral2_200)
                Ui.CARD = alpha(context.getColor(android.R.color.system_neutral1_800), 0xB3)
                Ui.SHEET = alpha(context.getColor(android.R.color.system_neutral1_900), 0xF2)
                Ui.ACCENT = context.getColor(android.R.color.system_accent1_200)
                Ui.ON_ACCENT = context.getColor(android.R.color.system_accent1_900)
            }
        }
    }

    private fun colors(text: String, muted: String, card: String, sheet: String) {
        Ui.TEXT = Color.parseColor(text)
        Ui.MUTED = Color.parseColor(muted)
        Ui.CARD = Color.parseColor(card)
        Ui.SHEET = Color.parseColor(sheet)
    }

    fun alpha(color: Int, alpha: Int) = (color and 0xFFFFFF) or (alpha shl 24)

    /** Wywołać przed super.onCreate. */
    fun style(activity: Activity, home: Boolean) = activity.setTheme(
        when {
            home && Ui.light -> R.style.Theme_App_Home_Light
            home -> R.style.Theme_App_Home
            Ui.light -> R.style.Theme_App_Light
            else -> R.style.Theme_App
        }
    )
}
