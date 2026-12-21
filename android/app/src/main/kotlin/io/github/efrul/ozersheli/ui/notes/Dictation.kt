package io.github.efrul.ozersheli.ui.notes

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort

/**
 * Dictating into a note (docs/design/screens.md §4): the words heard so far show in [heard] as they come, and the final
 * words go to [onText], which adds them to the body or as a checklist row. A speech error is kept in [error] until the
 * screen has shown it.
 */
class Dictation(private val speech: SpeechPort?, private val onText: (String) -> Unit) {
    var listening by mutableStateOf(false)
        private set

    /** What was heard so far, while listening. */
    var heard by mutableStateOf("")
        private set

    @get:StringRes
    var error by mutableStateOf<Int?>(null)
        private set

    val available: Boolean get() = speech != null

    /** The microphone button: listens, or stops and keeps what was heard. */
    fun toggle() {
        if (listening) speech?.stop() else listen()
    }

    /** Listens; the host has made sure of the microphone permission. */
    fun listen() {
        val speech = speech ?: return
        listening = true
        heard = ""
        error = null
        speech.start(emptyList()) { event ->
            when (event) {
                is SpeechEvent.Partial -> heard = event.text

                is SpeechEvent.Final -> {
                    listening = false
                    heard = ""
                    val best = event.hypotheses.firstOrNull { it.isNotBlank() }
                    if (best != null) onText(best.trim()) else error = SpeechError.NO_MATCH.message
                }

                is SpeechEvent.Error -> {
                    listening = false
                    heard = ""
                    error = event.error.message
                }

                SpeechEvent.Ready, SpeechEvent.Speaking, SpeechEvent.Ended, is SpeechEvent.Level -> Unit
            }
        }
    }

    fun denied() {
        error = SpeechError.PERMISSION.message
    }

    fun errorShown() {
        error = null
    }

    fun release() {
        speech?.release()
    }
}
