package io.github.efrul.ozersheli.ui.common

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.assist.speechInput
import io.github.efrul.ozersheli.designsystem.component.CommandBar
import io.github.efrul.ozersheli.designsystem.component.CommandBarState
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort

/**
 * The add pill at the bottom of the automations, where one is said in words (docs/design/screens.md §7): what it shows,
 * and a speech error to tell once.
 */
@Immutable
data class AddBarUi(
    val bar: CommandBarState = CommandBarState.IDLE,
    val text: String = "",
    @StringRes val error: Int? = null,
)

sealed interface AddBarEvent {
    data class TextChange(val text: String) : AddBarEvent

    data object Submit : AddBarEvent

    /** A tap on the field or on "+": the keyboard opens. */
    data object Field : AddBarEvent

    data object Mic : AddBarEvent

    data object ErrorShown : AddBarEvent
}

/**
 * The add pill's flow: the field opens for typing and Enter or send adds what was typed; the microphone listens and
 * adds what was said, while the pill shows the live transcript. [onTyped] and [onSpoken] get the text and add it.
 * A speech error is kept in [ui] until the screen has shown it.
 */
class AddBarController(
    private val speech: SpeechPort?,
    private val onTyped: (String) -> Unit,
    private val onSpoken: (String) -> Unit,
    focus: Boolean = false,
) {
    var ui by mutableStateOf(AddBarUi(bar = if (focus) CommandBarState.TYPING else CommandBarState.IDLE))
        private set

    /** The microphone's input level while listening, 0..1. */
    var level by mutableFloatStateOf(0f)
        private set

    fun on(event: AddBarEvent) {
        when (event) {
            is AddBarEvent.TextChange -> ui = ui.copy(text = event.text)
            AddBarEvent.Submit -> submit()
            AddBarEvent.Field -> if (ui.bar == CommandBarState.IDLE) ui = ui.copy(bar = CommandBarState.TYPING)
            AddBarEvent.Mic -> if (ui.bar == CommandBarState.LISTENING) speech?.stop() else listen()
            AddBarEvent.ErrorShown -> ui = ui.copy(error = null)
        }
    }

    private fun submit() {
        val text = ui.text
        if (text.isBlank()) return
        onTyped(text)
        ui = ui.copy(text = "")
    }

    /** Listens for what to add; the host has made sure of the microphone permission. */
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

                SpeechEvent.Ready, SpeechEvent.Speaking, SpeechEvent.Ended, is SpeechEvent.Piece -> Unit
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

/** The [AddBarController] of a screen, and what its pill does: the microphone asks for its permission first. */
class AddBarHost(val controller: AddBarController, val onEvent: (AddBarEvent) -> Unit)

/** An add pill that listens through [graph]'s speech input; [focus] opens its keyboard at once. */
@Composable
fun rememberAddBar(
    graph: AppGraph,
    onTyped: (String) -> Unit,
    onSpoken: (String) -> Unit = onTyped,
    focus: Boolean = false,
): AddBarHost {
    val context = LocalContext.current
    val typed by rememberUpdatedState(onTyped)
    val spoken by rememberUpdatedState(onSpoken)
    val controller = remember {
        AddBarController(graph.speechInput(context), onTyped = { typed(it) }, onSpoken = { spoken(it) }, focus = focus)
    }
    DisposableEffect(controller) { onDispose { controller.release() } }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) controller.listen() else controller.micDenied()
    }
    return remember(controller) {
        AddBarHost(controller) { event ->
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (event == AddBarEvent.Mic && controller.ui.bar != CommandBarState.LISTENING && !granted) {
                mic.launch(Manifest.permission.RECORD_AUDIO)
            } else {
                controller.on(event)
            }
        }
    }
}

/**
 * The add pill itself: the command bar of the assistant, as a field for what this screen holds. A tap opens the
 * keyboard, the microphone adds what is said, and the live transcript shows while listening. "+" does the same as a
 * tap, or [onPlus] where a full editor opens.
 */
@Composable
fun AddBar(
    add: AddBarUi,
    placeholder: String,
    plusLabel: String,
    onEvent: (AddBarEvent) -> Unit,
    modifier: Modifier = Modifier,
    level: () -> Float = { 0f },
    onPlus: (() -> Unit)? = null,
) {
    CommandBar(
        state = add.bar,
        text = add.text,
        onTextChange = { onEvent(AddBarEvent.TextChange(it)) },
        onSubmit = { onEvent(AddBarEvent.Submit) },
        onFieldClick = { onEvent(AddBarEvent.Field) },
        onPlusClick = {
            when {
                add.text.isNotBlank() -> onEvent(AddBarEvent.Submit)
                onPlus != null -> onPlus()
                else -> onEvent(AddBarEvent.Field)
            }
        },
        onMicClick = { onEvent(AddBarEvent.Mic) },
        placeholder = placeholder,
        plusLabel = plusLabel,
        level = level,
        modifier = modifier
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}
