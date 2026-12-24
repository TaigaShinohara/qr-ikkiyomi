package app.qrikkiyomi.ui

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember

/**
 * v0.16.0: the audible counterpart of the vibration, for a phone that lies
 * on the desk. Off unless the user turns it on. It plays on the media
 * stream: that is what the volume keys change while the app is open.
 */
class ReadSounds {
    private var tones: ToneGenerator? = null

    /** One short high beep: a code was read. */
    fun read() = play(ToneGenerator.TONE_PROP_BEEP)

    /** Two low beeps, like the two pulses: it was already read. */
    fun duplicate() = play(ToneGenerator.TONE_PROP_NACK)

    fun release() {
        tones?.release()
        tones = null
    }

    private fun play(tone: Int) {
        try {
            val generator = tones ?: ToneGenerator(AudioManager.STREAM_MUSIC, VOLUME).also { tones = it }
            generator.startTone(tone, MAX_MS)
        } catch (e: RuntimeException) {
            // No audio to be had right now. A sound is a hint only; never
            // let it break scanning.
        }
    }

    private companion object {
        const val VOLUME = 100
        const val MAX_MS = 200
    }
}

@Composable
fun rememberReadSounds(): ReadSounds {
    val sounds = remember { ReadSounds() }
    DisposableEffect(sounds) { onDispose { sounds.release() } }
    return sounds
}
