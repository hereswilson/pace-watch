package dev.wilson.pacewatch.platform

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler

/** All calls run on the recorder owner. A replaced utterance cannot release its successor. */
internal class CueAudioFocus(
    private val audio: AudioManager,
    private val handler: Handler,
    private val stopSpeech: () -> Unit,
) {
    val attributes: AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    private var sequence = 0L
    internal var active: String? = null
        private set

    private val timeout = Runnable {
        stopSpeech()
        close()
    }
    private val request =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener(
                { change ->
                    if (change < 0) {
                        stopSpeech()
                        close()
                    }
                },
                handler,
            )
            .build()

    fun begin(): String? {
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            stopSpeech()
            close()
            return null
        }
        val id = "pace-cue-${++sequence}"
        active = id
        handler.removeCallbacks(timeout)
        handler.postDelayed(
            timeout,
            15000,
        ) // Bound ducking even if a TTS engine loses its completion callback.
        return id
    }

    fun finish(id: String?) {
        if (id != null && id == active) close()
    }

    fun close() {
        handler.removeCallbacks(timeout)
        active = null
        audio.abandonAudioFocusRequest(request)
    }
}
