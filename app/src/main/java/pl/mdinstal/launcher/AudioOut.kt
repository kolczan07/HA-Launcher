package pl.mdinstal.launcher

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.LinkedBlockingDeque
import kotlin.concurrent.thread
import kotlin.math.abs

/** Odtwarza próbki PCM o wyznaczonych chwilach, więc telefon gra równo z innymi głośnikami. */
class AudioOut(private val rate: Int, private val channels: Int, private val clock: ClockSync) {
    private class Chunk(val at: Long, val data: ByteArray)

    private val frame = channels * 2
    private val queue = LinkedBlockingDeque<Chunk>()

    @Volatile
    private var running = true

    @Volatile
    private var clearing = false

    private val track = AudioTrack.Builder()
        .setAudioAttributes(ATTRIBUTES)
        .setAudioFormat(
            AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                .setChannelMask(if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO)
                .build()
        )
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setBufferSizeInBytes(
            maxOf(
                rate / 5 * frame,
                AudioTrack.getMinBufferSize(
                    rate, if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ),
            )
        )
        .build()

    private val worker = thread(name = "audio") {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        runCatching { play() }.onFailure { AppLog.add("Dźwięk: $it") }
        runCatching { track.release() }
    }

    fun add(at: Long, data: ByteArray) {
        if (running) queue.add(Chunk(at, data))
    }

    /** Przewinięcie albo inny utwór: to, co czeka, jest już nieaktualne. */
    fun clear() {
        queue.clear()
        clearing = true
    }

    fun mute(on: Boolean) {
        runCatching { track.setVolume(if (on) 0f else 1f) }
    }

    fun stop() {
        running = false
        queue.clear()
        // Odblokowuje zapis, na którym mógł czekać wątek
        runCatching {
            track.pause()
            track.flush()
        }
    }

    private fun play() {
        val silence = ByteArray(rate / 100 * frame)
        val stamp = AudioTimestamp()
        var written = 0L
        var began = Sendspin.now()
        var synced = false
        var drift = 0.0
        fun write(data: ByteArray, from: Int, size: Int) {
            var done = 0
            while (done < size && running && !clearing) {
                val count = track.write(data, from + done, size - done)
                if (count < 0) error("AudioTrack $count")
                if (count == 0) Thread.sleep(2)
                done += count
            }
            written += done / frame
        }

        /** Kiedy będzie słychać następną zapisaną próbkę; null: głośnik jeszcze się rozpędza. */
        fun next(): Long? = when {
            track.getTimestamp(stamp) && stamp.framePosition > 0 ->
                stamp.nanoTime / 1000 + (written - stamp.framePosition) * 1_000_000 / rate
            // Niektóre wyjścia nie podają dokładnego czasu
            Sendspin.now() - began > 700_000 ->
                Sendspin.now() + (written - (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)) * 1_000_000 / rate
            else -> null
        }
        track.play()
        while (running) {
            if (clearing) {
                clearing = false
                track.pause()
                track.flush()
                track.play()
                written = 0
                began = Sendspin.now()
                synced = false
            }
            val chunk = queue.peek()
            val offset = clock.offset
            val at = next()
            if (chunk == null || offset == null || at == null) {
                write(silence, 0, silence.size)
                if (chunk == null) synced = false
                continue
            }
            val late = at - (chunk.at - offset)
            drift = if (synced) drift * 0.97 + late * 0.03 else late.toDouble()
            if (synced && abs(late) > 60_000) synced = false
            val whole = chunk.data.size / frame
            if (synced) {
                queue.remove(chunk)
                // Zegary lekko się rozjeżdżają: pojedyncza próbka mniej albo więcej jest niesłyszalna
                val skip = if (drift > 2500) 1 else 0
                write(chunk.data, skip * frame, (whole - skip) * frame)
                if (drift < -2500) write(chunk.data, (whole - 1) * frame, frame)
            } else if (late < -1000) {
                val wait = (-late * rate / 1_000_000).coerceAtMost((silence.size / frame).toLong()).toInt()
                write(silence, 0, wait * frame)
            } else {
                queue.remove(chunk)
                val skip = (late.coerceAtLeast(0) * rate / 1_000_000)
                if (skip < whole) {
                    write(chunk.data, skip.toInt() * frame, (whole - skip.toInt()) * frame)
                    synced = true
                    drift = 0.0
                }
            }
        }
    }

    companion object {
        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }
}
