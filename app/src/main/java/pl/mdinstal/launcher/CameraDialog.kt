package pl.mdinstal.launcher

import android.app.Activity
import android.graphics.BitmapFactory
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Podgląd kamery: kolejne zdjęcia z Home Assistanta, dopóki okno jest otwarte. */
object CameraDialog {
    fun show(activity: Activity, app: App, entity: Entity): Sheet {
        val image = ImageView(activity).apply {
            adjustViewBounds = true
            minimumHeight = Ui.dp(activity, 200)
        }
        val dialog = Sheet(activity, entity.name, image)
        val url = "${app.prefs.haUrl}/api/camera_proxy/${entity.id}"
        val token = app.prefs.token
        dialog.show()
        thread(name = "camera") {
            while (dialog.isShowing) {
                runCatching {
                    val connection = URL(url).openConnection() as HttpURLConnection
                    try {
                        connection.connectTimeout = 5_000
                        connection.readTimeout = 10_000
                        // Token nie może pójść dalej za przekierowaniem
                        connection.instanceFollowRedirects = false
                        connection.setRequestProperty("Authorization", "Bearer $token")
                        if (connection.responseCode != 200) error("HTTP ${connection.responseCode}")
                        connection.inputStream.use { BitmapFactory.decodeStream(it) }
                    } finally {
                        connection.disconnect()
                    }
                }.onSuccess { bitmap ->
                    if (bitmap != null) activity.runOnUiThread { image.setImageBitmap(bitmap) }
                }.onFailure { problem ->
                    AppLog.add("Kamera: ${problem.message}")
                    activity.runOnUiThread { dialog.rename("${entity.name}: brak obrazu") }
                }
                Thread.sleep(1000)
            }
        }
        return dialog
    }
}
