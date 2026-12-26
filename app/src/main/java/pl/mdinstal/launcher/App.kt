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

    lateinit var history: History
        private set
    lateinit var weather: Weather
        private set
    lateinit var assistant: Assistant
        private set
    lateinit var music: Music
        private set
    lateinit var art: Art
        private set
    lateinit var sky: Sky
        private set
    lateinit var board: Board
        private set

    fun saveBoard() {
        prefs.board = board.serialize()
        prefs.mainPage = board.main
        watchDesktop()
    }

    /** Encje z kafelków i przypisane do gestów. */
    fun watchDesktop() = entities.watch(
        "pulpit", board.entityIds() + Gesture.entries.mapNotNull { GestureAction.entity(prefs.gesture(it)) }
    )

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        installCrashLogger()
        Themes.apply(this, prefs)
        ha = HaClient()
        entities = Entities(ha)
        history = History(ha)
        weather = Weather(ha)
        assistant = Assistant(ha)
        music = Music(ha, entities, prefs)
        art = Art(prefs)
        sky = Sky(prefs)
        ha.addListener {
            if (it != HaClient.Status.ONLINE) {
                history.reset()
                weather.reset()
                assistant.lost()
            }
        }
        apps = Apps(this, prefs)
        board = Board.parse(prefs.board, prefs.mainPage)
        apps.onRemoved = { name, profile ->
            board.removePackage(name, profile)
            // Pusty zapis oznacza pierwsze uruchomienie, więc go nie zastępujemy
            if (prefs.board.isNotEmpty()) saveBoard()
        }
        apps.start()
        entities.addListener { sky.update(weatherId()?.let { entities[it] }) }
        LockScreen.register(this)
        thread(name = "cleanup") { Updater.cleanUp(this) }
    }

    /** Pogoda wybrana przy zegarze na pulpicie. */
    fun weatherId(): String? = board.items.firstOrNull { it.type == Type.CLOCK && it.key.startsWith("weather.") }?.key

    /** Bez wyboru w ustawieniach: pierwsze czujniki z pulpitu. */
    fun lockEntities(): List<String> = prefs.lockEntities ?: board.items
        .filter { it.type == Type.TILE && it.key.substringBefore('.') in setOf("sensor", "climate", "water_heater", "binary_sensor") }
        .map { it.key }.distinct().take(4)

    /** Po zmianie tapety albo trybu nocnego; ikony też mają barwy z tapety. */
    fun refreshColors() {
        if (!Themes.outdated(this, prefs)) return
        Themes.apply(this, prefs)
        if (prefs.pixel) apps.reload()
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
