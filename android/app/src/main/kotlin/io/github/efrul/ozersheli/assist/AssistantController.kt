package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.InputSource
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.Suggestion
import io.github.efrul.ozersheli.nlu.HeardFix
import io.github.efrul.ozersheli.nlu.HeardWords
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
    /** The answer is being read aloud. */
    val speaking: Boolean = false,
    /** The card a row was tapped on, which [ResultAction.BACK] brings back (docs/design/screens.md §18). */
    val back: AssistantUiState? = null,
) {
    /**
     * Whether [result] is on screen: an answer, or what was asked while its answer is listened to. The question of a
     * missing value also stays while it is typed and handled; a card with buttons goes then, so none is pressed twice.
     */
    val showsResult: Boolean
        get() = result != null &&
            (phase == AssistantPhase.RESULT || phase == AssistantPhase.LISTENING || result.awaitingAnswer)

    /** A request made while an answer was on screen is being handled: that answer stays, dimmed, until its own is there. */
    val waits: Boolean get() = phase == AssistantPhase.THINKING && result != null && !showsResult
}

/** A card on screen and the request it answers: what the assistant window hands to the app it opens ([AnswerHandoff]). */
class ShownAnswer(val state: AssistantUiState, val request: Request?)

/**
 * One request flow (docs/design/screens.md §2–3): typing or listening → thinking → a result card. Shared by the
 * assistant window, the assistant activity and the dashboard. Talks to the core only through [AssistantEngine].
 *
 * Answers are read aloud by [speaker] as "תשובה בקול" says ([speakReplies], docs/platform/speech.md §8), which asks
 * whether the conversation is spoken: from a request that came by voice until the user starts typing or the flow is
 * reset, so a chip or "אישור" tapped in the middle keeps the voice on. After a question in such a conversation the microphone opens for its answer, once the question was
 * said ([listenAfterQuestion], "הקשבה אחרי שאלה"); hearing nothing closes it and leaves the question as it was.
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
    private val speakReplies: suspend (spoken: Boolean) -> Boolean = { it },
    private val listenAfterQuestion: suspend () -> Boolean = { true },
    /**
     * A personal action whose name is the request (U17), run in its place: its answer, or null to understand the
     * request as usual.
     */
    private val byName: suspend (Request) -> Response? = { null },
    /** The personal hearing fixes, which put right what was said and never what was typed (docs/platform/speech.md §5.2). */
    private val hearing: suspend () -> List<HeardFix> = { emptyList() },
) {
    private val mutableState = MutableStateFlow(AssistantUiState())
    val state: StateFlow<AssistantUiState> = mutableState.asStateFlow()

    private val mutableLevel = MutableStateFlow(0f)
    val level: StateFlow<Float> = mutableLevel.asStateFlow()

    private var job: Job? = null
    private var lastRequest: Request? = null

    /** What [lastRequest] answers, the first request first: "תנגן את זהו זה" and then "תיקייה". Empty when it asks anew. */
    private var before: List<Request> = emptyList()

    /** The action the card on screen answers, when it was one ([runPlan]): "נסו שוב" runs it again, not its name. */
    private var lastPlan: Pair<Plan, String>? = null
    private var handsFree = false

    /**
     * The one tool the conversation listens for (`ActionDoes.Listen`, ADR-0019): what is said, and the answer to its
     * question, go to it only ([Request.tool]). Set by [startListening], kept while the tool asks, cleared by any other
     * answer and by [reset].
     */
    private var listenFor: String? = null

    /** The [hearing] fixes, read again each time that the microphone opens. */
    private var fixes: List<HeardFix> = emptyList()

    /** The last request that was spoken, until another one is asked: what is typed next may put a word of it right. */
    private var spoken: Request? = null

    /** The request the card on screen answers, for a host that runs it again elsewhere ([AccessHandoff]). */
    val lastAsked: Request? get() = lastRequest

    /** What the answer on the sheet waits to be confirmed with ([Response.NeedsConfirmation.token]). */
    val waitingToken: String? get() = state.value.result?.token

    /**
     * Whether the card can be seen, for a host that goes on living behind another screen or app: the microphone does
     * not open by itself after a question there.
     */
    var inSight: Boolean = true

    fun startTyping(prefill: String? = null) {
        speech?.cancel()
        hush()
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

    /** Opens the microphone; with [tool], for that tool only. Listening again keeps the tool of the conversation. */
    fun startListening(tool: String? = listenFor) {
        listenFor = tool
        val mic = speech
        if (mic == null) {
            showSpeechError(SpeechError.NO_ENGINE)
            return
        }
        job?.cancel()
        hush()
        mutableLevel.value = 0f
        mutableState.update { s ->
            s.copy(
                phase = AssistantPhase.LISTENING,
                text = "",
                result = s.result?.takeIf { it.asks },
                createOpen = false,
            )
        }
        scope.launch {
            fixes = orElse(fixes) { hearing() }
            val words = orElse(emptyList()) { biasing() }
            if (state.value.phase == AssistantPhase.LISTENING) mic.start(words, ::onSpeech)
        }
    }

    /**
     * The microphone opens for the answer to [asked], now that it was said, if it is still on screen and the
     * conversation still spoken.
     */
    private fun listenForAnswer(asked: ResultUi) {
        if (speech == null || !asked.asks || !handsFree) return
        scope.launch {
            if (!orElse(false) { listenAfterQuestion() }) return@launch
            val s = state.value
            val waiting = inSight && s.phase == AssistantPhase.RESULT && s.result == asked && !s.createOpen
            if (handsFree && waiting) startListening()
        }
    }

    fun showSpeechError(error: SpeechError) {
        mutableLevel.value = 0f
        mutableState.value = AssistantUiState(phase = AssistantPhase.RESULT, result = error.toResultUi())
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

    /** The answer on screen is being read: it does not close by itself any more. */
    fun keepOpen() {
        mutableState.update { it.copy(result = it.result?.copy(autoClose = false)) }
    }

    /** The answer on screen, to [show] in the app that opens in place of this window; null when there is none. */
    fun shownAnswer(): ShownAnswer? {
        val s = state.value
        // A speech error answers no request.
        if (!s.showsResult || s.heard == null) return null
        val card = s.result?.copy(autoClose = false)
        return ShownAnswer(
            AssistantUiState(AssistantPhase.RESULT, result = card, heard = s.heard, heardByVoice = s.heardByVoice),
            lastRequest,
        )
    }

    /** Goes on from an [answer] that was on screen elsewhere: its buttons and chips work as they did there. */
    fun show(answer: ShownAnswer) {
        reset()
        lastRequest = answer.request
        before = emptyList()
        lastPlan = null
        mutableState.value = answer.state
    }

    /** Back to the start: nothing typed, no result, not listening. */
    fun reset() {
        speech?.cancel()
        hush()
        handsFree = false
        listenFor = null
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

            // Into a row, in the same sheet: the card it was on is kept for "חזרה".
            chip.key.startsWith(ChipKeys.ROW) -> {
                val text = chip.key.removePrefix(ChipKeys.ROW).trim()
                val from = state.value.takeIf { it.showsResult }?.copy(speaking = false)
                if (text.isNotBlank()) submit(request(text, InputSource.TYPED), back = from)
            }

            chip.key.startsWith(ChipKeys.TYPE) -> startTyping(chip.key.removePrefix(ChipKeys.TYPE))

            chip.key == ChipKeys.OTHER -> startTyping("")

            else -> submitText(chip.label)
        }
    }

    /**
     * An option of "התכוונתם ל…": the words of the request, with the tool that was picked ([Request.tool]). Its label is
     * not sent: "נסו שוב", "עריכה" and history would read it as a new request (U54).
     */
    fun onOption(option: Suggestion) = submit(request(option.text, InputSource.TYPED).copy(tool = option.toolId))

    /** "להריץ שוב" from history: [text] as it was said, as [toolId] when it ran as that tool. */
    fun runAgain(text: String, toolId: String? = null) {
        if (text.isNotBlank()) submit(request(text.trim(), InputSource.TYPED).copy(tool = toolId))
    }

    /**
     * Runs [request] (by default the last one) again, as if it were made now: after a permission it needed was granted
     * ([ResultAction.permission]), or the phone was unlocked for it ([ResultAction.UNLOCK]).
     */
    fun rerun(request: Request? = lastRequest) {
        val again = request ?: return
        val answered = if (again === lastRequest) before else emptyList()
        afterPart {
            val now = LocalDateTime.now(clock)
            if (answered.isEmpty()) submit(again.copy(now = now)) else answerAgain(answered, again.copy(now = now))
        }
    }

    /** Asks [answered] again as of now, and answers the last question with [last]: alone it would be another request. */
    private fun answerAgain(answered: List<Request>, last: Request) {
        lastRequest = last
        lastPlan = null
        before = answered
        runEngine(last) {
            var response: Response? = null
            for (request in answered + last) {
                // One that needs no more answers did what was asked.
                if (response != null && response !is Response.NeedsInput) break
                response = engine.handle(request.copy(now = last.now))
            }
            checkNotNull(response)
        }
    }

    /**
     * [again], once what was done before the rest failed is taken back, so that it is not done twice. When it cannot be,
     * the request opens in the keyboard, to leave it out.
     */
    private fun afterPart(again: () -> Unit) {
        val result = state.value.result
        when {
            result?.partly != true -> again()

            ResultAction.UNDO !in result.actions -> edit()

            else -> {
                job?.cancel()
                job = scope.launch {
                    undoQuietly()
                    again()
                }
            }
        }
    }

    /**
     * Card buttons that stay in the flow. Returns false for the ones the host handles: open, settings, and the ones that
     * ask for a permission or to unlock the phone, which only an activity can.
     */
    fun onAction(action: ResultAction): Boolean {
        when (action) {
            ResultAction.UNDO -> runEngine(lastRequest) { engine.undo() }

            ResultAction.CONFIRM, ResultAction.SEND, ResultAction.DELETE -> {
                val token = state.value.result?.token ?: return true
                runEngine(lastRequest) { engine.confirm(token) }
            }

            ResultAction.CANCEL -> reset()

            ResultAction.BACK -> {
                val back = state.value.back ?: return true
                job?.cancel()
                hush()
                mutableState.value = back
            }

            // As if it were asked now, and once: a tap while it runs is not another request.
            ResultAction.RETRY -> {
                val again = lastRequest
                val plan = lastPlan
                when {
                    again == null -> startListening()
                    state.value.phase == AssistantPhase.THINKING -> Unit
                    plan != null -> afterPart { runPlan(plan.first, plan.second, again.source) }
                    else -> rerun(again)
                }
            }

            ResultAction.TYPE_INSTEAD -> startTyping("")

            ResultAction.LISTEN_AGAIN -> startListening()

            ResultAction.HELP -> submitText(HELP_REQUEST)

            ResultAction.EDIT -> edit()

            ResultAction.OPEN,
            ResultAction.EDIT_AUTOMATION,
            ResultAction.SPEECH_SETTINGS,
            ResultAction.PLACES,
            ResultAction.GRANT_MIC,
            ResultAction.GRANT_CONTACTS,
            ResultAction.GRANT_CALENDAR,
            ResultAction.GRANT_CALL_LOG,
            ResultAction.GRANT_LOCATION,
            ResultAction.GRANT_PHONE,
            ResultAction.GRANT_END_CALL,
            ResultAction.GRANT_BLUETOOTH,
            ResultAction.GRANT_MUSIC,
            ResultAction.GRANT_PHOTOS,
            ResultAction.GRANT_VIDEOS,
            ResultAction.GRANT_BACKGROUND_LOCATION,
            ResultAction.GRANT_PHONE_STATE,
            ResultAction.NOTIFICATION_ACCESS,
            ResultAction.USAGE_ACCESS,
            ResultAction.UNLOCK,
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
            if (undo) undoQuietly()
            startTyping(text)
        }
    }

    /** Takes back what was done, and goes on also when it did not work. */
    private suspend fun undoQuietly() {
        try {
            engine.undo()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The request still opens, or runs again.
        }
    }

    /** Stops reading aloud. */
    private fun hush() {
        speaker?.stop()
        mutableState.update { it.copy(speaking = false) }
    }

    private fun onSpeech(event: SpeechEvent) {
        when (event) {
            SpeechEvent.Ready, SpeechEvent.Speaking, SpeechEvent.Ended, is SpeechEvent.Piece -> Unit

            is SpeechEvent.Level -> mutableLevel.value = event.value

            is SpeechEvent.Partial -> mutableState.update { it.copy(text = event.text) }

            is SpeechEvent.Final -> {
                mutableLevel.value = 0f
                // What was heard as it is stays the last guess, for a word that was meant this time.
                val said = (event.hypotheses.map { HeardWords.fix(it, fixes) } + event.hypotheses.first()).distinct()
                submit(request(said.first(), InputSource.VOICE).copy(alternatives = said.drop(1)))
            }

            is SpeechEvent.Error -> if (event.error == SpeechError.NO_MATCH && state.value.result != null) {
                // No answer to the question on screen: it stays, with its chips, and nothing went wrong.
                mutableLevel.value = 0f
                mutableState.update { it.copy(phase = AssistantPhase.RESULT, text = "") }
            } else {
                showSpeechError(event.error)
            }
        }
    }

    private fun request(text: String, source: InputSource) =
        Request(text = text, source = source, now = LocalDateTime.now(clock), tool = listenFor)

    private fun submit(request: Request, back: AssistantUiState? = null) {
        val answers = lastRequest.takeIf { mutableState.value.result?.awaitingAnswer == true }
        before = if (answers == null) emptyList() else before + answers
        lastRequest = request
        lastPlan = null
        if (request.source == InputSource.VOICE) handsFree = true
        // The answer to a question is that question's, and what is said to one tool ("הכתבה") is that tool's, also when
        // it is the name of an action or a command of the user's own.
        val asked = mutableState.value.result?.awaitingAnswer == true || listenFor != null
        val fix = learned(request)
        runEngine(request, back = back, learned = fix) {
            (if (asked) null else byName(request)) ?: engine.handle(request)
        }
    }

    /** What [request] says that the one spoken right before it was heard wrong in, when it is typed ([HeardWords]). */
    private fun learned(request: Request): HeardFix? {
        val before = spoken
        spoken = request.takeIf { it.source == InputSource.VOICE }
        if (before == null || request.source != InputSource.TYPED) return null
        val said = before.now?.plusMinutes(LEARN_MINUTES) ?: return null
        return if (request.now?.isAfter(said) == true) null else HeardWords.difference(before.text, request.text)
    }

    /**
     * Runs [plan], an action's (ADR-0019), on the path of a request: [label] stands for the request on the card and in
     * history. A [quiet] run that is done shows nothing, since a switch shows its state on its own tile; one that asks
     * first or fails shows its card as any request. [after] runs once the engine answered. A plan that was made to
     * ask first says what it is about to do, and not only its [label].
     */
    fun runPlan(
        plan: Plan,
        label: String,
        source: InputSource = InputSource.TYPED,
        quiet: Boolean = false,
        after: () -> Unit = {},
    ) {
        val request = request(label, source)
        // "אישור" on a card that asks first shows the action's name as what was asked.
        lastRequest = request
        before = emptyList()
        lastPlan = plan to label
        runEngine(request, quiet, after) { engine.run(plan, ActionPlans.about(plan) ?: label) }
    }

    private fun runEngine(
        request: Request?,
        quiet: Boolean = false,
        after: () -> Unit = {},
        back: AssistantUiState? = null,
        learned: HeardFix? = null,
        call: suspend () -> Response,
    ) {
        job?.cancel()
        speech?.cancel()
        mutableLevel.value = 0f
        if (!quiet) {
            mutableState.update {
                it.copy(phase = AssistantPhase.THINKING, text = request?.text ?: it.text, createOpen = false)
            }
        }
        job = scope.launch {
            val response = try {
                call()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Response.Failed(failedSay(), e.message)
            }
            after()
            // The tool listened for keeps the conversation only while it asks for what it needs.
            if (response !is Response.NeedsInput) listenFor = null
            if (quiet && response is Response.Done) {
                if (request != null) scope.launch { orElse(Unit) { onHandled(request, response) } }
                return@launch
            }
            val answer = response.toResultUi(otherLabel).offering(learned?.takeIf { response.isUnderstood() })
            // An answer to a tapped row can go back to the card it was on, one card at a time.
            val shown = if (back == null) answer else answer.copy(actions = listOf(ResultAction.BACK) + answer.actions)
            mutableState.value = AssistantUiState(
                phase = AssistantPhase.RESULT,
                text = "",
                result = shown,
                heard = request?.text?.takeIf { it.isNotBlank() },
                heardByVoice = request?.source == InputSource.VOICE,
                back = back,
            )
            // On its own, so that whatever comes next does not cut it off.
            if (request != null) scope.launch { orElse(Unit) { onHandled(request, response) } }
            // With the voice off the question is only read, so its answer is listened to at once.
            if (!speak(response) { listenForAnswer(shown) }) listenForAnswer(shown)
        }
    }

    /** Whether the request was understood, so that a word that was put right in it is the right one. */
    private fun Response.isUnderstood(): Boolean = this is Response.Done || this is Response.NeedsConfirmation

    /** With a last chip that keeps [fix]: the request that does it, "אמרתי נועם, לא נועה". */
    private fun ResultUi.offering(fix: HeardFix?): ResultUi {
        if (fix == null) return this
        val words = "אמרתי ${fix.meant}, לא ${fix.heard}"
        return copy(chips = chips + ChipItem(words, OzerIcons.Mic, ChipKeys.say(words)))
    }

    /** Reads [response] aloud when "תשובה בקול" says so, and [then] goes on. False when there is nothing to say. */
    private suspend fun speak(response: Response, then: () -> Unit): Boolean {
        val speaker = speaker ?: return false
        if (!orElse(false) { speakReplies(handsFree) }) return false
        val text = SpokenText.of(response.sayText()).ifEmpty { return false }
        mutableState.update { it.copy(speaking = true) }
        speaker.speak(text) { cutOff ->
            mutableState.update { it.copy(speaking = false) }
            // What another app says now would be heard as the answer.
            if (!cutOff) then()
        }
        return true
    }

    /** What [read] gives, or [fallback] when it fails: a setting or a word list that cannot be read stops nothing. */
    private suspend fun <T> orElse(fallback: T, read: suspend () -> T): T = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        fallback
    }

    companion object {
        const val HELP_REQUEST = "עזרה"

        /** How long after a request was spoken what is typed may put it right. */
        private const val LEARN_MINUTES = 2L
    }
}
