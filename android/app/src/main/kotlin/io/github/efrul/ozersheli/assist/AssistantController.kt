package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.InputSource
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.Suggestion
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort
import io.github.efrul.ozersheli.tts.SpeakerPort
import io.github.efrul.ozersheli.tts.SpokenText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDateTime

enum class AssistantPhase { IDLE, TYPING, LISTENING, THINKING, RESULT }

/** What the command bar and the result card show. The input level is a separate flow, so it does not recompose all. */
data class AssistantUiState(
    val phase: AssistantPhase = AssistantPhase.IDLE,
    /** Typed text, the live transcript, or the request being handled. */
    val text: String = "",
    val result: ResultUi? = null,
    /** The request the result answers, shown above it (the design review, D21), and whether it was spoken. */
    val heard: String? = null,
    val heardByVoice: Boolean = false,
    /** The menu that "+" opens is shown ([AssistantController.onPlus]). */
    val createOpen: Boolean = false,
)

/**
 * One request flow (docs/design/screens.md §2–3): typing or listening → thinking → a result card. Shared by the
 * assistant window, the assistant activity and the dashboard. Talks to the core only through [AssistantEngine].
 *
 * Answers are read aloud by [speaker] while the conversation is spoken (docs/platform/speech.md §8): from a request
 * that came by voice until the user starts typing or the flow is reset, so a chip or "אישור" tapped in the middle
 * keeps the voice on.
 */
class AssistantController(
    private val engine: AssistantEngine,
    private val scope: CoroutineScope,
    private val speech: SpeechPort?,
    private val clock: Clock,
    private val otherLabel: String,
    /** What a request that threw shows and says ("משהו השתבש. נסו שוב."), in the user's form of address. */
    private val failedSay: suspend () -> String,
    private val biasing: suspend () -> List<String> = { emptyList() },
    private val onHandled: suspend (Request, Response) -> Unit = { _, _ -> },
    private val speaker: SpeakerPort? = null,
    private val speakReplies: suspend () -> Boolean = { true },
) {
    private val mutableState = MutableStateFlow(AssistantUiState())
    val state: StateFlow<AssistantUiState> = mutableState.asStateFlow()

    private val mutableLevel = MutableStateFlow(0f)
    val level: StateFlow<Float> = mutableLevel.asStateFlow()

    private var job: Job? = null
    private var lastRequest: Request? = null
    private var handsFree = false

    /** The request the card on screen answers, for a host that runs it again elsewhere ([AccessHandoff]). */
    val lastAsked: Request? get() = lastRequest

    fun startTyping(prefill: String? = null) {
        speech?.cancel()
        speaker?.stop()
        handsFree = false
        mutableLevel.value = 0f
        mutableState.update { s ->
            s.copy(
                phase = AssistantPhase.TYPING,
                text = prefill ?: if (s.phase == AssistantPhase.TYPING) s.text else "",
                result = s.result?.takeIf { it.awaitingAnswer },
                createOpen = false,
            )
        }
    }

    fun onTextChange(text: String) {
        mutableState.update { s ->
            val phase = if (s.phase == AssistantPhase.IDLE ||
                s.phase == AssistantPhase.RESULT
            ) {
                AssistantPhase.TYPING
            } else {
                s.phase
            }
            s.copy(text = text, phase = phase)
        }
    }

    fun submitTyped() {
        val text = state.value.text.trim()
        if (text.isNotEmpty()) submit(request(text, InputSource.TYPED))
    }

    fun submitText(text: String, source: InputSource = InputSource.TYPED) {
        if (text.isNotBlank()) submit(request(text.trim(), source))
    }

    /** The mic button: start listening, stop listening, or send typed text. */
    fun onMic() {
        val s = state.value
        when {
            s.phase == AssistantPhase.LISTENING -> speech?.stop()
            s.phase == AssistantPhase.TYPING && s.text.isNotBlank() -> submitTyped()
            else -> startListening()
        }
    }

    fun startListening() {
        val mic = speech
        if (mic == null) {
            showSpeechError(SpeechError.NO_ENGINE)
            return
        }
        job?.cancel()
        speaker?.stop()
        mutableLevel.value = 0f
        mutableState.update { s ->
            s.copy(
                phase = AssistantPhase.LISTENING,
                text = "",
                result = s.result?.takeIf { it.awaitingAnswer },
                createOpen = false,
            )
        }
        scope.launch {
            val words = try {
                biasing()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (state.value.phase == AssistantPhase.LISTENING) mic.start(words, ::onSpeech)
        }
    }

    fun showSpeechError(error: SpeechError) {
        mutableLevel.value = 0f
        mutableState.update { it.copy(phase = AssistantPhase.RESULT, result = error.toResultUi(), createOpen = false) }
    }

    /**
     * "+" in the command bar: opens the menu of things to create (docs/design/screens.md §2), or closes it. An answer
     * on screen gives way to it, as to a new request; typed text stays.
     */
    fun onPlus() {
        if (state.value.createOpen) {
            closeCreate()
            return
        }
        if (state.value.result != null) reset()
        mutableState.update { it.copy(createOpen = true) }
    }

    /** Opens the "+" menu from the start (the create widget button, `WidgetIntents.MODE_CREATE`). */
    fun openCreate() {
        reset()
        mutableState.update { it.copy(createOpen = true) }
    }

    fun closeCreate() {
        mutableState.update { it.copy(createOpen = false) }
    }

    /** Back to the start: nothing typed, no result, not listening. */
    fun reset() {
        speech?.cancel()
        speaker?.stop()
        handsFree = false
        job?.cancel()
        mutableLevel.value = 0f
        mutableState.value = AssistantUiState()
    }

    fun release() {
        reset()
        speech?.release()
        speaker?.release()
    }

    fun onChip(chip: ChipItem) {
        when {
            chip.key.startsWith(ChipKeys.SAY) -> submitText(chip.key.removePrefix(ChipKeys.SAY))
            chip.key.startsWith(ChipKeys.TYPE) -> startTyping(chip.key.removePrefix(ChipKeys.TYPE))
            chip.key == ChipKeys.OTHER -> startTyping("")
            else -> submitText(chip.label)
        }
    }

    fun onOption(option: Suggestion) = submitText(option.text)

    /**
     * Runs [request] (by default the last one) again, as if it were made now: after a permission it needed was granted
     * ([ResultAction.permission]).
     */
    fun rerun(request: Request? = lastRequest) {
        val again = request ?: return
        submit(again.copy(now = LocalDateTime.now(clock)))
    }

    /**
     * Card buttons that stay in the flow. Returns false for the ones the host handles: open, settings, and the ones that
     * ask for a permission, which only an activity can.
     */
    fun onAction(action: ResultAction): Boolean {
        when (action) {
            ResultAction.UNDO -> runEngine(lastRequest) { engine.undo() }

            ResultAction.CONFIRM -> {
                val token = state.value.result?.token ?: return true
                runEngine(lastRequest) { engine.confirm(token) }
            }

            ResultAction.CANCEL -> reset()

            ResultAction.RETRY -> lastRequest?.let { submit(it) } ?: startListening()

            ResultAction.TYPE_INSTEAD -> startTyping("")

            ResultAction.LISTEN_AGAIN -> startListening()

            ResultAction.HELP -> submitText(HELP_REQUEST)

            ResultAction.EDIT -> edit()

            ResultAction.OPEN,
            ResultAction.SPEECH_SETTINGS,
            ResultAction.GRANT_MIC,
            ResultAction.GRANT_CONTACTS,
            ResultAction.GRANT_CALENDAR,
            ResultAction.GRANT_CALL_LOG,
            ResultAction.GRANT_LOCATION,
            ResultAction.GRANT_PHONE,
            ResultAction.GRANT_BLUETOOTH,
            ResultAction.GRANT_BACKGROUND_LOCATION,
            ResultAction.NOTIFICATION_ACCESS,
            -> return false
        }
        return true
    }

    /**
     * "עריכה", or a tap on the interpretation: what was done is undone, quietly, and the request opens in the keyboard
     * to be fixed and sent again.
     */
    private fun edit() {
        val text = state.value.heard ?: lastRequest?.text.orEmpty()
        val undo = state.value.result?.actions?.contains(ResultAction.UNDO) == true
        job?.cancel()
        job = scope.launch {
            if (undo) {
                try {
                    engine.undo()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The keyboard still opens with the request.
                }
            }
            startTyping(text)
        }
    }

    private fun onSpeech(event: SpeechEvent) {
        when (event) {
            SpeechEvent.Ready, SpeechEvent.Speaking -> Unit

            is SpeechEvent.Level -> mutableLevel.value = event.value

            is SpeechEvent.Partial -> mutableState.update { it.copy(text = event.text) }

            is SpeechEvent.Final -> {
                mutableLevel.value = 0f
                submit(
                    request(event.hypotheses.first(), InputSource.VOICE).copy(alternatives = event.hypotheses.drop(1)),
                )
            }

            is SpeechEvent.Error -> showSpeechError(event.error)
        }
    }

    private fun request(text: String, source: InputSource) =
        Request(text = text, source = source, now = LocalDateTime.now(clock))

    private fun submit(request: Request) {
        lastRequest = request
        if (request.source == InputSource.VOICE) handsFree = true
        runEngine(request) { engine.handle(request) }
    }

    private fun runEngine(request: Request?, call: suspend () -> Response) {
        job?.cancel()
        speech?.cancel()
        mutableLevel.value = 0f
        mutableState.update {
            it.copy(phase = AssistantPhase.THINKING, text = request?.text ?: it.text, createOpen = false)
        }
        job = scope.launch {
            val response = try {
                call()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Response.Failed(failedSay(), e.message)
            }
            mutableState.value = AssistantUiState(
                phase = AssistantPhase.RESULT,
                text = "",
                result = response.toResultUi(otherLabel),
                heard = request?.text?.takeIf { it.isNotBlank() },
                heardByVoice = request?.source == InputSource.VOICE,
            )
            speak(response)
            if (request != null) {
                try {
                    onHandled(request, response)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    private suspend fun speak(response: Response) {
        val speaker = speaker ?: return
        if (!handsFree) return
        val enabled = try {
            speakReplies()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (enabled) SpokenText.of(response.sayText()).takeIf { it.isNotEmpty() }?.let(speaker::speak)
    }

    companion object {
        const val HELP_REQUEST = "עזרה"
    }
}
