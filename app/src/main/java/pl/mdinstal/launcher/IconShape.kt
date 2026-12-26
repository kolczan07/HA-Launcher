package pl.mdinstal.launcher

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build

/** Wspólny kształt ikon aplikacji. [corner]: promień rogu jako część rozmiaru, [filled]: patrz [solidBox]. */
enum class IconShape(val key: String, val title: String, private val corner: Float, val filled: Float) {
    CIRCLE("circle", "Koła", 0.5f, 0.74f),
    ROUNDED("rounded", "Zaokrąglone", 0.28f, 0.81f),
    SYSTEM("system", "Jak w telefonie", 0f, 1f);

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
            val full = tile(icon, size)
            if (full != null) {
                // Xiaomi oddaje ikony już przycięte: rozciągamy je na cały kształt
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                // Powiększona kopia pod spodem wypełnia rogi, gdy ikona jest okrąglejsza od naszego kształtu
                val extra = size / 5
                canvas.drawBitmap(full.first, full.second, Rect(-extra, -extra, size + extra, size + extra), paint)
                canvas.drawBitmap(full.first, full.second, Rect(0, 0, size, size), paint)
            } else {
                // Ikona o dowolnym kształcie trafia na jasną podkładkę
                canvas.drawColor(Color.WHITE)
                val gap = size * 17 / 100
                icon.setBounds(gap, gap, size - gap, size - gap)
                icon.draw(canvas)
            }
        }
        // Do pamięci grafiki od razu, a nie przy pierwszym pokazaniu
        bitmap.prepareToDraw()
        return BitmapDrawable(resources, bitmap)
    }

    /** Okrągła ikona w barwach tapety: z wersji jednobarwnej od autora aplikacji albo przerobiona z kolorowej. */
    fun tonal(resources: Resources, icon: Drawable, size: Int): Drawable {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val radius = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = Ui.ICON_BACK }
        canvas.drawCircle(radius, radius, radius, paint)
        val own = if (Build.VERSION.SDK_INT >= 33) (icon as? AdaptiveIconDrawable)?.monochrome else null
        if (own != null) {
            canvas.clipPath(Path().apply { addCircle(radius, radius, radius, Path.Direction.CW) })
            val extra = size / 4
            own.mutate().setTint(Ui.ICON_INK)
            own.setBounds(-extra, -extra, size + extra, size + extra)
            own.draw(canvas)
        } else {
            val round = (CIRCLE.apply(resources, icon, size) as BitmapDrawable).bitmap
            val pixels = IntArray(size * size)
            round.getPixels(pixels, 0, size, 0, 0, size, size)
            val toned = Duotone.convert(pixels, size, Ui.ICON_BACK, Ui.ICON_INK)
            // Znak odsunięty od krawędzi; brzeg i tak ma już barwę tła
            val gap = size * 7 / 100
            canvas.drawBitmap(
                Bitmap.createBitmap(toned, size, size, Bitmap.Config.ARGB_8888), null,
                Rect(gap, gap, size - gap, size - gap), paint,
            )
        }
        bitmap.prepareToDraw()
        return BitmapDrawable(resources, bitmap)
    }

    /** Obraz ikony i jej wypełniony obszar, o ile ikona sama jest już kafelkiem. */
    private fun tile(icon: Drawable, size: Int): Pair<Bitmap, Rect>? {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, size, size)
        icon.draw(Canvas(bitmap))
        val pixels = IntArray(size * size)
        bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
        val box = solidBox(pixels, size, filled) ?: return null
        // Odrobina zapasu obcina cienką obwódkę na krawędzi
        val trim = (box[2] - box[0]) / 40 + 1
        return bitmap to Rect(box[0] + trim, box[1] + trim, box[2] - trim, box[3] - trim)
    }

    companion object {
        /**
         * Granice nieprzezroczystego obszaru [lewa, góra, prawa, dół], jeśli jest prawie kwadratowy,
         * zajmuje większość ikony i jest wypełniony co najmniej w części [filled].
         */
        fun solidBox(pixels: IntArray, size: Int, filled: Float): IntArray? {
            var left = size
            var top = size
            var right = 0
            var bottom = 0
            var count = 0
            for (y in 0 until size) for (x in 0 until size) {
                if (pixels[y * size + x] ushr 24 < 200) continue
                count++
                left = minOf(left, x)
                right = maxOf(right, x + 1)
                top = minOf(top, y)
                bottom = maxOf(bottom, y + 1)
            }
            val width = right - left
            val height = bottom - top
            if (count == 0 || minOf(width, height) < size * 0.6f) return null
            if (minOf(width, height) < maxOf(width, height) * 0.94f) return null
            return if (count >= width * height * filled) intArrayOf(left, top, right, bottom) else null
        }

        fun of(prefs: Prefs) = if (prefs.pixel) CIRCLE else entries.firstOrNull { it.key == prefs.iconShape } ?: CIRCLE
    }
}
