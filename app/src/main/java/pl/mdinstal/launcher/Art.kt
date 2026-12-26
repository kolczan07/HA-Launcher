package pl.mdinstal.launcher

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Okładki z sieci, z pamięcią podręczną. */
class Art(private val prefs: Prefs) {
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(4)
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 10).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** [size]: potrzebny bok w pikselach; bez okładki zostaje ikona [icon] (0: nic). */
    fun into(view: ImageView, url: String?, size: Int, icon: Int) {
        val key = if (url == null) "$icon" else "$url#$size"
        if (view.tag == key) return
        view.tag = key
        val ready = url?.let { cache.get(key) }
        if (ready != null) {
            show(view, ready)
            return
        }
        blank(view, icon)
        if (url == null) return
        pool.execute {
            // Przewinięty dalej wiersz pokazuje już co innego
            if (view.tag != key) return@execute
            val bitmap = runCatching { fetch(url, size) }.onFailure { AppLog.add("Okładka: ${it.message}") }.getOrNull()
            main.post {
                if (bitmap != null) cache.put(key, bitmap)
                if (view.tag != key) return@post
                if (bitmap == null) {
                    // Kolejne pokazanie może spróbować jeszcze raz
                    view.tag = null
                    return@post
                }
                show(view, bitmap)
                view.alpha = 0f
                view.animate().alpha(1f).setDuration(220).start()
            }
        }
    }

    /** Sama okładka, np. do powiadomienia; przy błędzie [done] się nie odezwie. */
    fun load(url: String, size: Int, done: (Bitmap) -> Unit) {
        val key = "$url#$size"
        cache.get(key)?.let {
            done(it)
            return
        }
        pool.execute {
            val bitmap = runCatching { fetch(url, size) }.getOrNull() ?: return@execute
            main.post {
                cache.put(key, bitmap)
                done(bitmap)
            }
        }
    }

    private fun show(view: ImageView, bitmap: Bitmap) {
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.imageTintList = null
        view.setImageBitmap(bitmap)
    }

    private fun blank(view: ImageView, icon: Int) {
        view.scaleType = ImageView.ScaleType.CENTER
        view.imageTintList = ColorStateList.valueOf(Ui.MUTED)
        view.setImageResource(icon)
    }

    private fun fetch(url: String, size: Int): Bitmap? {
        // Ścieżka bez adresu to obraz pośredniczony przez Home Assistant
        val own = url.startsWith("/")
        val connection = URL(if (own) prefs.haUrl + url else url).openConnection() as HttpURLConnection
        val bytes = try {
            connection.connectTimeout = 5_000
            connection.readTimeout = 15_000
            if (own) {
                // Token nie może pójść dalej za przekierowaniem
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Authorization", "Bearer ${prefs.token}")
            }
            if (connection.responseCode != 200) error("HTTP ${connection.responseCode}")
            connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        var sample = 1
        while (minOf(options.outWidth, options.outHeight) / (sample * 2) >= size) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also { it.prepareToDraw() }
    }

    companion object {
        /** Zaokrąglone rogi obrazu; [radius] w dp. */
        fun round(view: View, radius: Int) {
            val corner = Ui.dp(view.context, radius).toFloat()
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, corner)
            }
            view.clipToOutline = true
        }
    }
}
