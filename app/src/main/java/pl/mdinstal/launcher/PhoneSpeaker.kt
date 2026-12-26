package pl.mdinstal.launcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import org.json.JSONObject
import java.net.Inet6Address
import java.util.UUID
import kotlin.math.roundToInt

/** Telefon jako głośnik Music Assistant. Działa w tle, więc muzyka gra też przy zgaszonym ekranie. */
class PhoneSpeaker : Service(), Sendspin.Listener {
    enum class Status { OFF, CONNECTING, READY }

    private val app get() = application as App
    private val main = Handler(Looper.getMainLooper())
    private lateinit var client: Sendspin
    private lateinit var audio: AudioManager
    private lateinit var session: MediaSession
    private lateinit var wake: PowerManager.WakeLock
    private lateinit var wifi: WifiManager.WifiLock
    private lateinit var focus: AudioFocusRequest

    @Volatile
    private var out: AudioOut? = null
    private var url = ""
    private var failures = 0
    private var muted = false
    private var playing = false
    private var resume = false
    private var volume = -1
    private var commands: Set<String> = emptySet()
    private var title = ""
    private var artist = ""
    private var album = ""
    private var picture: String? = null
    private var cover: Bitmap? = null
    private var progress = 0L
    private var length = 0L
    private var discovery: NsdManager.DiscoveryListener? = null

    private val retry = Runnable { connect() }
    private val idle = Runnable { stopSelf() }
    private val volumes = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = report(force = false)
    }

    /** Wyjęte słuchawki: muzyka nie może nagle zagrać na głos. */
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = pause()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "halauncher:music")
        wake.setReferenceCounted(false)
        @Suppress("DEPRECATION")
        wifi = applicationContext.getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "halauncher:music")
        wifi.setReferenceCounted(false)
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(AudioOut.ATTRIBUTES)
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> pause()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                        // Rozmowa albo nawigacja: potem wracamy do grania
                        val before = playing
                        pause()
                        resume = before
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> if (resume) {
                        resume = false
                        client.command("play")
                    }
                }
            }, main).build()
        session = MediaSession(this, "HA Launcher").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = client.command("play")
                override fun onPause() = pause()
                override fun onStop() = client.command("stop")
                override fun onSkipToNext() = client.command("next")
                override fun onSkipToPrevious() = client.command("previous")
            }, main)
            isActive = true
        }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Muzyka", NotificationManager.IMPORTANCE_LOW))
        val note = notification()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(NOTE, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTE, note)
        }
        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumes)
        registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        client = Sendspin(id(app.prefs), name(this), version, this)
        // Dodatek Music Assistant działa zwykle na tym samym komputerze co Home Assistant
        val host = Uri.parse(app.prefs.haUrl).host.orEmpty()
        url = app.prefs.musicServer.ifEmpty { "ws://$host:${Sendspin.PORT}/sendspin" }
        connect()
        main.postDelayed(idle, IDLE)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            PLAY -> client.command("play")
            PAUSE -> pause()
            NEXT -> client.command("next")
            PREVIOUS -> client.command("previous")
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        stopDiscovery()
        client.close()
        silence()
        contentResolver.unregisterContentObserver(volumes)
        unregisterReceiver(noisy)
        session.release()
        status = Status.OFF
        super.onDestroy()
    }

    private fun connect() {
        status = Status.CONNECTING
        runCatching { client.connect(url) }.onFailure {
            AppLog.add("Głośnik: błędny adres $url")
            discover()
        }
    }

    private fun pause() {
        resume = false
        // Radia na żywo nie da się wstrzymać
        client.command(if ("pause" in commands || commands.isEmpty()) "pause" else "stop")
    }

    // Zdarzenia z serwera

    override fun onOpen() {
        AppLog.add("Głośnik: połączono z $url")
        failures = 0
        stopDiscovery()
        app.prefs.musicServer = url
        status = Status.READY
        report(force = true)
    }

    override fun onClosed(why: String) {
        AppLog.add("Głośnik: $why ($url)")
        silence()
        playing = false
        show()
        status = Status.CONNECTING
        failures++
        if (failures == 2) discover()
        main.removeCallbacks(retry)
        main.postDelayed(retry, (failures * 2000L).coerceAtMost(30_000))
    }

    override fun onStream(rate: Int, channels: Int) {
        out?.stop()
        out = runCatching { AudioOut(rate, channels, client.clock) }
            .onFailure { AppLog.add("Dźwięk: $it") }.getOrNull()
        out?.mute(muted)
        @Suppress("WakelockTimeout")
        wake.acquire()
        wifi.acquire()
        main.removeCallbacks(idle)
        audio.requestAudioFocus(focus)
    }

    override fun onAudio(at: Long, data: ByteArray) {
        out?.add(at, data)
    }

    override fun onClear() {
        out?.clear()
    }

    override fun onEnd() {
        silence()
        if (!resume) audio.abandonAudioFocusRequest(focus)
        main.removeCallbacks(idle)
        main.postDelayed(idle, IDLE)
    }

    private fun silence() {
        out?.stop()
        out = null
        wake.release()
        wifi.release()
    }

    override fun onVolume(percent: Int) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (percent * max / 100f).roundToInt(), 0) }
        report(force = true)
    }

    override fun onMute(on: Boolean) {
        muted = on
        out?.mute(on)
        report(force = true)
    }

    /** Głośność telefonu i głośnika w Music Assistant to ta sama głośność, także z przycisków. */
    private fun report(force: Boolean) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val now = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max).roundToInt()
        if (now == volume && !force) return
        volume = now
        client.state(now, muted)
    }

    override fun onPlaying(on: Boolean) {
        playing = on
        show()
    }

    override fun onCommands(names: Set<String>) {
        if (names == commands) return
        commands = names
        show()
    }

    override fun onMetadata(metadata: JSONObject) {
        // Pominięte pole nie zmienia się, a puste znika
        fun read(key: String, old: String) =
            if (!metadata.has(key)) old else if (metadata.isNull(key)) "" else metadata.optString(key)
        title = read("title", title)
        artist = read("artist", artist)
        album = read("album", album)
        if (metadata.has("progress")) {
            val part = metadata.optJSONObject("progress")
            progress = part?.optLong("track_progress") ?: 0
            length = part?.optLong("track_duration") ?: 0
        }
        val next = read("artwork_url", picture.orEmpty()).ifEmpty { null }
        if (next != picture) {
            picture = next
            cover = null
            if (next != null) app.art.load(next, 512) {
                if (picture == next && status != Status.OFF) {
                    cover = it
                    show()
                }
            }
        }
        show()
    }

    // Powiadomienie i ekran blokady

    private fun show() {
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title.ifEmpty { "Music Assistant" })
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (length > 0) length else -1)
                .apply { cover?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
                .build()
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS
                )
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, progress,
                    if (playing) 1f else 0f,
                )
                .build()
        )
        getSystemService(NotificationManager::class.java).notify(NOTE, notification())
    }

    private fun notification(): Notification {
        fun action(icon: Int, label: String, name: String) = Notification.Action.Builder(
            Icon.createWithResource(this, icon), label,
            PendingIntent.getService(
                this, name.hashCode(), Intent(this, PhoneSpeaker::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE,
            ),
        ).build()
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_music)
            .setContentTitle(title.ifEmpty { "Telefon jest głośnikiem Music Assistant" })
            .setContentText(artist)
            .setLargeIcon(cover)
            .setContentIntent(
                PendingIntent.getActivity(this, 0, Intent(this, MusicActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(playing)
            .setShowWhen(false)
            .addAction(action(R.drawable.ic_previous, "Poprzedni", PREVIOUS))
            .addAction(
                if (playing) action(R.drawable.ic_pause, "Pauza", PAUSE) else action(R.drawable.ic_play, "Odtwarzaj", PLAY)
            )
            .addAction(action(R.drawable.ic_next, "Następny", NEXT))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    // Serwer pod innym adresem niż Home Assistant

    @Suppress("DEPRECATION")
    private fun discover() {
        if (discovery != null) return
        val manager = getSystemService(NsdManager::class.java)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) = Unit
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onServiceFound(info: NsdServiceInfo) = manager.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, code: Int) = Unit
                override fun onServiceResolved(info: NsdServiceInfo) {
                    val address = info.host ?: return
                    if (address.isLoopbackAddress || address.isAnyLocalAddress) return
                    val host = address.hostAddress.orEmpty().substringBefore('%')
                    val path = info.attributes["path"]?.let { String(it) }?.takeIf { it.startsWith("/") } ?: "/sendspin"
                    val found = "ws://${if (address is Inet6Address) "[$host]" else host}:${info.port}$path"
                    main.post {
                        if (status != Status.CONNECTING || found == url) return@post
                        AppLog.add("Głośnik: znaleziono $found")
                        url = found
                        main.removeCallbacks(retry)
                        connect()
                    }
                }
            })
        }
        discovery = listener
        runCatching { manager.discoverServices("_sendspin-server._tcp.", NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { discovery = null }
    }

    private fun stopDiscovery() {
        val listener = discovery ?: return
        discovery = null
        runCatching { getSystemService(NsdManager::class.java).stopServiceDiscovery(listener) }
    }

    companion object {
        private const val CHANNEL = "music"
        private const val NOTE = 7
        private const val PLAY = "play"
        private const val PAUSE = "pause"
        private const val NEXT = "next"
        private const val PREVIOUS = "previous"

        /** Po tylu milisekundach bez muzyki usługa znika, żeby nie zużywać baterii. */
        private const val IDLE = 15 * 60_000L

        @Volatile
        var status = Status.OFF
            private set

        fun start(context: Context) {
            context.startForegroundService(Intent(context, PhoneSpeaker::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PhoneSpeaker::class.java))
        }

        /** Stały identyfikator, po którym Music Assistant rozpoznaje telefon. */
        fun id(prefs: Prefs): String = prefs.phoneId.ifEmpty {
            "ha-launcher-${UUID.randomUUID().toString().take(8)}".also { prefs.phoneId = it }
        }

        /** Nazwa telefonu z jego ustawień. */
        fun name(context: Context): String =
            runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
                ?.trim()?.ifEmpty { null } ?: Build.MODEL
    }
}
