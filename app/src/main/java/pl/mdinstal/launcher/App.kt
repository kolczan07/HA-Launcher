package pl.mdinstal.launcher

import android.app.Application
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread

class App : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var ha: HaClient
        private set
    lateinit var entities: Entities
        private set
    lateinit var apps: Apps
        private set

    lateinit var board: Board
        private set

    fun saveBoard() {
        prefs.board = board.serialize()
        entities.watch("pulpit", board.entityIds())
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        installCrashLogger()
        ha = HaClient()
        entities = Entities(ha)
        apps = Apps(this)
        board = Board.parse(prefs.board)
        apps.onRemoved = { name, profile ->
            board.removePackage(name, profile)
            // Pusty zapis oznacza pierwsze uruchomienie, więc go nie zastępujemy
            if (prefs.board.isNotEmpty()) saveBoard()
        }
        apps.start()
        thread(name = "cleanup") { Updater.cleanUp(this) }
    }

    private val main = Handler(Looper.getMainLooper())
    private var holders = 0
    private val disconnect = Runnable { ha.stop() }

    /** Połączenie z HA działa tylko przy widocznym ekranie aplikacji, żeby nie zużywać baterii. */
    fun hold() {
        holders++
        main.removeCallbacks(disconnect)
        if (ha.status == HaClient.Status.OFF || ha.status == HaClient.Status.OFFLINE) connect()
    }

    /** Chwila zapasu: szybki powrót nie wymaga ponownego łączenia. */
    fun release() {
        holders--
        if (holders == 0) main.postDelayed(disconnect, 15_000)
    }

    fun connect() {
        if (prefs.configured) ha.start(prefs.haUrl, prefs.token) else ha.stop()
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                prefs.lastCrash = error.stackTraceToString().take(4000)
                val now = System.currentTimeMillis()
                val recent = prefs.crashTimes.filter { now - it < 120_000 } + now
                prefs.crashTimes = recent
                // Trzy awarie w dwie minuty: oddajemy ekran główny fabrycznemu launcherowi
                if (recent.size >= 3) HomeRole.setEnabled(this, false)
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
