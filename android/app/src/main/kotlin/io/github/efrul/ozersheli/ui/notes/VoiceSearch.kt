package io.github.efrul.ozersheli.ui.notes

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort

/**
 * Searching notes by voice (the design review, D30): the words heard so far go into the search field as they come,
 * and the final words stay there. A speech error is kept in [error] until the screen has shown it.
 */
class VoiceSearch(private val speech: SpeechPort?, private val onText: (String) -> Unit) {
    var listening by mutableStateOf(false)
        private set

    @get:StringRes
    var error by mutableStateOf<Int?>(null)
        private set

    /** The microphone button: listens, or stops listening and keeps what was heard. */
    fun toggle() {
        if (listening) speech?.stop() else listen()
    }

    /** "Back" while it listens: as if it never did, and the search is empty. */
    fun cancel() {
        if (!listening) return
        speech?.cancel()
        listening = false
        onText("")
    }

    /** Listens for a search; the host has made sure of the microphone permission. */
    fun listen() {
        val speech = speech ?: return
        listening = true
        error = null
        speech.start(emptyList()) { event ->
            when (event) {
                is SpeechEvent.Partial -> onText(event.text)

                is SpeechEvent.Final -> {
                    listening = false
                    val best = event.hypotheses.firstOrNull { it.isNotBlank() }
                    if (best != null) onText(best) else error = SpeechError.NO_MATCH.message
                }

                is SpeechEvent.Error -> {
                    listening = false
                    error = event.error.message
                }

                SpeechEvent.Ready,
                SpeechEvent.Speaking,
                SpeechEvent.Ended,
                is SpeechEvent.Level,
                is SpeechEvent.Piece,
                -> Unit
            }
        }
    }

    /** The microphone permission was refused. */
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
