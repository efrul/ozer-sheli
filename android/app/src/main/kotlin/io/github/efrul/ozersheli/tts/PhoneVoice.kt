package io.github.efrul.ozersheli.tts

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import io.github.efrul.ozersheli.platform.AndroidDeviceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Says a text aloud for a step of an automation, one text after the other. */
fun interface Voice {
    suspend fun say(text: String): Said

    enum class Said {
        SPOKEN,

        /** The phone is on silent or vibrates, and there are no headphones: nobody else should hear it. */
        SILENT,

        /** The phone has no Hebrew voice ([HebrewVoice]). */
        NO_VOICE,
    }
}

/**
 * [Voice] on the phone: its own engine, apart from the assistant's answers, which starts for the first text. Music is
 * lowered while it speaks.
 */
class PhoneVoice(
    private val context: Context,
    private val speaker: SpeakerPort = AndroidSpeaker(context),
    private val check: suspend () -> HebrewVoice = { HebrewVoice.check(context) },
) : Voice {
    private val turn = Mutex()

    override suspend fun say(text: String): Voice.Said = turn.withLock {
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio != null && isQuiet(audio)) return@withLock Voice.Said.SILENT
        if (check() != HebrewVoice.READY) return@withLock Voice.Said.NO_VOICE
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AssistantAudio.SPEECH)
            .build()
        audio?.requestAudioFocus(focus)
        try {
            withContext(Dispatchers.Main) {
                withTimeoutOrNull(LONGEST_MS) {
                    suspendCancellableCoroutine { waiting ->
                        waiting.invokeOnCancellation { speaker.stop() }
                        speaker.speak(SpokenText.of(text)) { if (waiting.isActive) waiting.resume(Unit) }
                    }
                }
            }
        } finally {
            audio?.abandonAudioFocusRequest(focus)
        }
        Voice.Said.SPOKEN
    }

    private fun isQuiet(audio: AudioManager): Boolean = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL &&
        !AndroidDeviceState(context).headphonesConnected(audio)

    private companion object {
        /** A long message is cut here, so that the steps after it run. */
        const val LONGEST_MS = 60_000L
    }
}
