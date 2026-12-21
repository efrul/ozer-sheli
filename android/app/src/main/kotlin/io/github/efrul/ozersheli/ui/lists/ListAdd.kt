package io.github.efrul.ozersheli.ui.lists

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.efrul.ozersheli.designsystem.component.CommandBarState
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort

/** The add pill at the bottom of a list (the design review, D27): what it shows, and a speech error to tell once. */
@Immutable
data class ListAddUi(
    val bar: CommandBarState = CommandBarState.IDLE,
    val text: String = "",
    @StringRes val error: Int? = null,
)

sealed interface ListAddEvent {
    data class TextChange(val text: String) : ListAddEvent

    data object Submit : ListAddEvent

    /** A tap on the field or on "+": the keyboard opens. */
    data object Field : ListAddEvent

    data object Mic : ListAddEvent

    data object ErrorShown : ListAddEvent
}

/**
 * The add pill's flow: the field opens for typing and Enter or send adds what was typed; the microphone listens and
 * adds what was said, while the pill shows the live transcript. [onTyped] and [onSpoken] split the text into items.
 * A speech error is kept in [ui] until the screen has shown it.
 */
class ListAddController(
    private val speech: SpeechPort?,
    private val onTyped: (String) -> Unit,
    private val onSpoken: (String) -> Unit,
    focus: Boolean = false,
) {
    var ui by mutableStateOf(ListAddUi(bar = if (focus) CommandBarState.TYPING else CommandBarState.IDLE))
        private set

    /** The microphone's input level while listening, 0..1. */
    var level by mutableFloatStateOf(0f)
        private set

    fun on(event: ListAddEvent) {
        when (event) {
            is ListAddEvent.TextChange -> ui = ui.copy(text = event.text)
            ListAddEvent.Submit -> submit()
            ListAddEvent.Field -> if (ui.bar == CommandBarState.IDLE) ui = ui.copy(bar = CommandBarState.TYPING)
            ListAddEvent.Mic -> if (ui.bar == CommandBarState.LISTENING) speech?.stop() else listen()
            ListAddEvent.ErrorShown -> ui = ui.copy(error = null)
        }
    }

    private fun submit() {
        val text = ui.text
        if (text.isBlank()) return
        onTyped(text)
        ui = ui.copy(text = "")
    }

    /** Listens for items; the host has made sure of the microphone permission. */
    fun listen() {
        val speech = speech ?: return
        ui = ui.copy(bar = CommandBarState.LISTENING, text = "", error = null)
        speech.start(emptyList()) { event ->
            when (event) {
                is SpeechEvent.Partial -> ui = ui.copy(text = event.text)

                is SpeechEvent.Level -> level = event.value

                is SpeechEvent.Final -> {
                    val best = event.hypotheses.firstOrNull { it.isNotBlank() }
                    ui = ui.copy(bar = CommandBarState.IDLE, text = "")
                    if (best != null) onSpoken(best) else ui = ui.copy(error = SpeechError.NO_MATCH.message)
                }

                is SpeechEvent.Error -> ui = ui.copy(bar = CommandBarState.IDLE, text = "", error = event.error.message)

                SpeechEvent.Ready, SpeechEvent.Speaking, SpeechEvent.Ended -> Unit
            }
        }
    }

    /** The microphone permission was refused: says why nothing listens. */
    fun micDenied() {
        ui = ui.copy(bar = CommandBarState.IDLE, error = SpeechError.PERMISSION.message)
    }

    fun release() {
        speech?.release()
    }
}
