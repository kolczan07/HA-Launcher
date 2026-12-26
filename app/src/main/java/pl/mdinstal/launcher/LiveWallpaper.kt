package pl.mdinstal.launcher

import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import java.time.ZonedDateTime

/** Żywa tapeta: krajobraz według pory dnia i pogody z Home Assistant, na pulpit i na blokadę. */
class LiveWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = Scene()

    private inner class Scene : Engine() {
        private val app get() = application as App
        private val main = Handler(Looper.getMainLooper())
        private val scene = Landscape(resources.displayMetrics.density)
        private val pace = Pace()
        private var holding = false
        private val frame = Runnable { draw() }

        /** Słońce przesuwa się powoli, więc po zatrzymaniu ruchu wystarczy odświeżenie co minutę. */
        private val minute = object : Runnable {
            override fun run() {
                refresh()
                draw()
                main.postDelayed(this, 60_000)
            }
        }
        private val release = Runnable { let() }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            setTouchEventsEnabled(true)
            refresh()
        }

        private fun refresh() = scene.set(app.sky.condition, ZonedDateTime.now())

        override fun onVisibilityChanged(visible: Boolean) {
            main.removeCallbacks(frame)
            main.removeCallbacks(minute)
            if (!visible) {
                let()
                return
            }
            pace.play()
            main.post(minute)
            // Krótkie połączenie z domem tylko wtedy, gdy pogoda jest już nieaktualna
            if (!isPreview && app.sky.old && app.prefs.configured && !holding) {
                holding = true
                app.hold()
                main.postDelayed(release, 15_000)
            }
        }

        private fun let() {
            main.removeCallbacks(release)
            if (!holding) return
            holding = false
            app.release()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            scene.size(width, height)
            draw()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) = draw()

        override fun onTouchEvent(event: MotionEvent) {
            if (event.actionMasked != MotionEvent.ACTION_DOWN) return
            pace.play()
            main.removeCallbacks(frame)
            main.post(frame)
        }

        private fun draw() {
            main.removeCallbacks(frame)
            val moving = pace.step()
            val canvas = runCatching { surfaceHolder.lockHardwareCanvas() }.getOrNull() ?: return
            try {
                scene.draw(canvas, pace.time)
            } finally {
                runCatching { surfaceHolder.unlockCanvasAndPost(canvas) }
            }
            // 30 klatek na sekundę w zupełności wystarcza spokojnemu tłu
            if (moving && isVisible) main.postDelayed(frame, 33)
        }

        override fun onDestroy() {
            main.removeCallbacksAndMessages(null)
            let()
            super.onDestroy()
        }
    }
}
