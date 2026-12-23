package de.optibooth.audio

import android.media.AudioManager
import android.media.ToneGenerator

interface SoundFeedback {
    fun playCountdownBeep(isAccent: Boolean)
    fun playShutterBeep()
    fun release()
}

class AndroidSoundFeedbackPlayer : SoundFeedback {
    private val toneGenerator: ToneGenerator? by lazy {
        runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 65) }.getOrNull()
    }

    override fun playCountdownBeep(isAccent: Boolean) {
        runCatching {
            val tone = if (isAccent) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP
            toneGenerator?.startTone(tone, if (isAccent) 160 else 90)
        }
    }

    override fun playShutterBeep() {
        runCatching {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_ACK, 120)
        }
    }

    override fun release() {
        runCatching { toneGenerator?.release() }
    }
}
