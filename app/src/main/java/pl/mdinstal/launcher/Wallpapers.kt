package pl.mdinstal.launcher

import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Point
import android.graphics.Rect
import android.net.Uri
import java.io.File
import java.util.stream.IntStream
import kotlin.math.ceil

/** Tapeta z launchera albo własne zdjęcie. Tworzenie obrazów jest wolne: tylko poza wątkiem głównym. */
sealed interface Wallpaper {
    val title: String

    class Drawn(val scene: Scenery) : Wallpaper {
        override val title get() = scene.title
    }

    class Photo(val file: File) : Wallpaper {
        override val title get() = "Moje zdjęcie"
    }
}

object Wallpapers {
    private fun folder(context: Context) = File(context.filesDir, "wallpapers")

    fun all(context: Context): List<Wallpaper> =
        folder(context).listFiles().orEmpty().sortedByDescending { it.name }.map { Wallpaper.Photo(it) } +
            Scenery.entries.map { Wallpaper.Drawn(it) }

    @Suppress("DEPRECATION")
    fun screen(activity: Activity): Point = Point().also { activity.windowManager.defaultDisplay.getRealSize(it) }

    fun render(wallpaper: Wallpaper, width: Int, height: Int): Bitmap = when (wallpaper) {
        is Wallpaper.Drawn -> {
            val pixels = IntArray(width * height)
            // Wiersze są niezależne, więc liczą je wszystkie rdzenie
            IntStream.range(0, height).parallel().forEach { wallpaper.scene.row(it, width, height, pixels) }
            Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }
        is Wallpaper.Photo -> {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(wallpaper.file.path, bounds)
            val options = BitmapFactory.Options()
            options.inSampleSize = (bounds.outWidth / width).coerceAtLeast(1)
            BitmapFactory.decodeFile(wallpaper.file.path, options) ?: error("Nie można odczytać zdjęcia")
        }
    }

    /** Kopia zdjęcia przycięta do ekranu; zostaje na liście, nawet gdy oryginał zniknie z galerii. */
    fun import(context: Context, uri: Uri, screen: Point, number: Int) {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            val scale = maxOf(screen.x.toFloat() / size.width, screen.y.toFloat() / size.height)
            val width = ceil(size.width * scale).toInt().coerceAtLeast(screen.x)
            val height = ceil(size.height * scale).toInt().coerceAtLeast(screen.y)
            decoder.setTargetSize(width, height)
            val left = (width - screen.x) / 2
            val top = (height - screen.y) / 2
            decoder.crop = Rect(left, top, left + screen.x, top + screen.y)
        }
        val folder = folder(context).apply { mkdirs() }
        File(folder, "${System.currentTimeMillis()}-$number.jpg").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)
        }
    }

    /** [where]: FLAG_SYSTEM, FLAG_LOCK albo oba. */
    fun set(context: Context, wallpaper: Wallpaper, screen: Point, where: Int) {
        val bitmap = render(wallpaper, screen.x, screen.y)
        WallpaperManager.getInstance(context).setBitmap(bitmap, null, true, where)
    }
}
