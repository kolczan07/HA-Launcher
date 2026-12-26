package pl.mdinstal.launcher

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Wybór tapety: własne zdjęcia i tapety launchera. */
class WallpaperActivity : Activity() {
    private lateinit var list: LinearLayout
    private val painter = Executors.newSingleThreadExecutor()

    /** Podglądy zostają przy odświeżeniu listy. */
    private val previews = HashMap<String, Bitmap>()
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.style(this, home = false)
        super.onCreate(savedInstanceState)
        val column = Ui.column(this)
        column.addView(Ui.text(this, "Tapety", 30f), Ui.wide(this, 20))
        column.addView(Ui.row(this).apply {
            addView(Ui.button(context, "Dodaj zdjęcia", accent = true) { pickPhotos() }, Ui.stretch())
            addView(Ui.button(context, "Inne w telefonie") { others() }, Ui.stretch().apply {
                marginStart = Ui.dp(context, 10)
            })
        }, Ui.wide(this, 16))
        column.addView(Ui.button(this, "Żywa tapeta z pogodą") { live(this) }, Ui.wide(this, 10))
        list = Ui.column(this)
        column.addView(list, Ui.wide(this, 6))
        column.addView(View(this), Ui.wide(this, 24))
        setContentView(SettingsActivity.scroll(this, column))
        fill()
    }

    override fun onDestroy() {
        painter.shutdownNow()
        super.onDestroy()
    }

    private fun fill() {
        list.removeAllViews()
        val gap = Ui.dp(this, 12)
        val width = (resources.displayMetrics.widthPixels - Ui.dp(this, 32) - 2 * gap) / 3
        val screen = Wallpapers.screen(this)
        val height = width * screen.y / screen.x
        val (photos, drawn) = Wallpapers.all(this).partition { it is Wallpaper.Photo }
        listOf("Moje zdjęcia" to photos, "Z launchera" to drawn).forEach { (title, items) ->
            if (items.isEmpty()) return@forEach
            list.addView(Ui.text(this, title, 14f, Ui.MUTED), Ui.wide(this, 18))
            items.chunked(3).forEach { line ->
                list.addView(Ui.row(this).apply {
                    gravity = Gravity.TOP
                    line.forEachIndexed { index, item ->
                        addView(card(item, width, height), LinearLayout.LayoutParams(
                            width, LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { if (index > 0) marginStart = gap })
                    }
                }, Ui.wide(this, 10))
            }
        }
    }

    private fun card(item: Wallpaper, width: Int, height: Int): View = Ui.column(this).apply {
        val image = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Ui.FIELD)
            Art.round(this, 18)
        }
        addView(image, LinearLayout.LayoutParams(width, height))
        if (item is Wallpaper.Drawn) addView(Ui.text(context, item.title, 13f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
        }, Ui.wide(context, 6))
        contentDescription = "Tapeta: ${item.title}"
        Ui.press(this)
        setOnClickListener { choose(item) }
        val key = key(item)
        val ready = previews[key]
        if (ready != null) {
            image.setImageBitmap(ready)
            return@apply
        }
        painter.execute {
            val bitmap = runCatching { Wallpapers.render(item, width, height) }
                .onFailure { AppLog.add("Tapeta: $it") }.getOrNull() ?: return@execute
            runOnUiThread {
                previews[key] = bitmap
                image.setImageBitmap(bitmap)
                image.alpha = 0f
                image.animate().alpha(1f).setDuration(260).start()
            }
        }
    }

    private fun key(item: Wallpaper) = when (item) {
        is Wallpaper.Drawn -> item.scene.name
        is Wallpaper.Photo -> item.file.name
    }

    private fun choose(item: Wallpaper) {
        val home = WallpaperManager.FLAG_SYSTEM
        val lock = WallpaperManager.FLAG_LOCK
        val content = Ui.column(this)
        lateinit var sheet: Sheet
        previews[key(item)]?.let { bitmap ->
            val height = resources.displayMetrics.heightPixels * 4 / 10
            content.addView(ImageView(this).apply {
                setImageBitmap(bitmap)
                Art.round(this, 22)
            }, LinearLayout.LayoutParams(height * bitmap.width / bitmap.height, height).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = Ui.dp(this@WallpaperActivity, 14)
            })
        }
        fun option(label: String, accent: Boolean, run: () -> Unit) =
            content.addView(Ui.button(this, label, accent) {
                sheet.dismiss()
                run()
            }, Ui.wide(this, 8))
        option("Pulpit", true) { apply(item, home) }
        option("Ekran blokady", false) { apply(item, lock) }
        option("Pulpit i blokada", false) { apply(item, home or lock) }
        if (item is Wallpaper.Photo) option("Usuń z listy", false) {
            item.file.delete()
            fill()
        }
        sheet = Sheet(this, item.title, content)
        sheet.show()
    }

    private fun apply(item: Wallpaper, where: Int) {
        if (busy) return
        busy = true
        toast("Ustawiam tapetę…")
        val screen = Wallpapers.screen(this)
        val target = applicationContext
        thread(name = "wallpaper") {
            val result = runCatching { Wallpapers.set(target, item, screen, where) }
            result.exceptionOrNull()?.let { AppLog.add("Tapeta: $it") }
            runOnUiThread {
                busy = false
                toast(if (result.isSuccess) "Tapeta ustawiona" else "Nie udało się ustawić tapety")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun pickPhotos() = startActivityForResult(
        Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true),
        REQUEST_PHOTOS,
    )

    /** Tapety innych aplikacji, także animowane. */
    private fun others() {
        runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Zmień tapetę")) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != REQUEST_PHOTOS || resultCode != RESULT_OK || data == null) return
        val many = data.clipData
        val uris: List<Uri> = if (many != null) (0 until many.itemCount).mapNotNull { many.getItemAt(it).uri }
        else listOfNotNull(data.data)
        if (uris.isEmpty()) return
        val screen = Wallpapers.screen(this)
        toast(if (uris.size == 1) "Dodaję zdjęcie…" else "Dodaję zdjęcia…")
        thread(name = "photos") {
            val failed = uris.withIndex().count { (index, uri) ->
                runCatching { Wallpapers.import(this, uri, screen, index) }
                    .onFailure { AppLog.add("Zdjęcie: $it") }.isFailure
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                fill()
                if (failed > 0) toast("Nie udało się dodać: $failed")
            }
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQUEST_PHOTOS = 30

        /** Systemowy podgląd, w którym wybiera się pulpit albo blokadę. */
        fun live(activity: Activity) {
            val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(activity, LiveWallpaper::class.java),
            )
            runCatching { activity.startActivity(intent) }
                .recoverCatching { activity.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) }
                .onFailure { Toast.makeText(activity, "Telefon nie obsługuje żywych tapet", Toast.LENGTH_LONG).show() }
        }
    }
}
