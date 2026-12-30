package de.optibooth.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaActionSound
import android.media.SoundPool
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

interface SoundFeedback {
    fun playCountdownBeep(isAccent: Boolean)
    fun playShutterBeep()
    fun release()
}

/**
 * Countdown ticks and a real shutter, both at the media volume: that is the one an operator turns up,
 * and a muted ringer must not silence the booth.
 */
class AndroidSoundFeedbackPlayer : SoundFeedback {
    private var voices: Voices? = null

    @Synchronized
    private fun voices(): Voices? = voices ?: runCatching { Voices() }.getOrNull()?.also { voices = it }

    override fun playCountdownBeep(isAccent: Boolean) {
        runCatching { voices()?.tick(isAccent) }
    }

    override fun playShutterBeep() {
        runCatching { voices()?.shutter() }
    }

    /** The next sound builds them again: the player outlives the screen. */
    @Synchronized
    override fun release() {
        runCatching { voices?.release() }
        voices = null
    }

    private class Voices {
        private val media = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        private val tick = track(CountdownTone.samples(CountdownTone.TICK_HZ))
        private val last = track(CountdownTone.samples(CountdownTone.LAST_HZ))
        private val pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(media).build()

        @Volatile
        private var click = 0

        /** The click every Android camera app uses; if its file is not where it usually is, the system plays it. */
        private val system by lazy { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) } }

        init {
            pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) click = id }
            SHUTTER_FILES.firstOrNull { File(it).canRead() }?.let { pool.load(it, 1) }
        }

        private fun track(samples: ShortArray): AudioTrack = AudioTrack.Builder()
            .setAudioAttributes(media)
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(CountdownTone.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
            .apply { write(samples, 0, samples.size) }

        fun tick(isLast: Boolean) = with(if (isLast) last else tick) {
            stop()
            reloadStaticData()
            play()
        }

        fun shutter() {
            if (click != 0) pool.play(click, 1f, 1f, 1, 0, 1f) else system.play(MediaActionSound.SHUTTER_CLICK)
        }

        fun release() {
            tick.release()
            last.release()
            pool.release()
        }
    }

    private companion object {
        val SHUTTER_FILES = listOf("/product/media/audio/ui/camera_click.ogg", "/system/media/audio/ui/camera_click.ogg")
    }
}

/** A struck bar of wood: a short sine that dies away, with a softer overtone. Unit-tested. */
internal object CountdownTone {
    const val RATE = 44_100
    const val TICK_HZ = 880.0
    /** The last second sounds higher: now. */
    const val LAST_HZ = 1_318.5
    private const val SECONDS = 0.22
    private const val ATTACK_SECONDS = 0.003
    private const val DECAY = 22.0
    private const val VOLUME = 0.6

    fun samples(hz: Double): ShortArray {
        val n = (RATE * SECONDS).toInt()
        return ShortArray(n) { i ->
            val t = i / RATE.toDouble()
            val wave = 0.8 * sin(2 * PI * hz * t) + 0.2 * exp(-40.0 * t) * sin(2 * PI * hz * 2.76 * t)
            // Starts and ends at zero: anything else clicks.
            val envelope = min(1.0, t / ATTACK_SECONDS) * exp(-DECAY * t) * min(1.0, (n - 1 - i) / (RATE * 0.01))
            (wave * envelope * VOLUME * Short.MAX_VALUE).toInt().toShort()
        }
    }
}
