package pl.mdinstal.launcher

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable

/** Wspólny kształt ikon aplikacji. [corner]: promień rogu jako część rozmiaru. */
enum class IconShape(val key: String, val title: String, private val corner: Float) {
    CIRCLE("circle", "Koła", 0.5f),
    ROUNDED("rounded", "Zaokrąglone", 0.28f),
    SYSTEM("system", "Jak w telefonie", 0f);

    fun apply(resources: Resources, icon: Drawable, size: Int): Drawable {
        if (this == SYSTEM) return icon
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val path = Path().apply {
            addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * corner, size * corner, Path.Direction.CW)
        }
        canvas.clipPath(path)
        if (icon is AdaptiveIconDrawable) {
            // Warstwy mają 108 dp, z czego widać środkowe 72
            val extra = size / 4
            listOf(icon.background, icon.foreground).forEach {
                it?.setBounds(-extra, -extra, size + extra, size + extra)
                it?.draw(canvas)
            }
        } else {
            // Starsza ikona o dowolnym kształcie trafia na jasną podkładkę
            canvas.drawColor(Color.WHITE)
            val gap = size * 17 / 100
            icon.setBounds(gap, gap, size - gap, size - gap)
            icon.draw(canvas)
        }
        return BitmapDrawable(resources, bitmap)
    }

    companion object {
        fun of(prefs: Prefs) = entries.firstOrNull { it.key == prefs.iconShape } ?: CIRCLE
    }
}
