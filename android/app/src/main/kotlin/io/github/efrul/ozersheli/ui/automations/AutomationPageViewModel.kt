@file:OptIn(ExperimentalCoroutinesApi::class)

package io.github.efrul.ozersheli.ui.automations

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.actions.asks
import io.github.efrul.ozersheli.actions.stepsOf
import io.github.efrul.ozersheli.assist.sayText
import io.github.efrul.ozersheli.assist.words
import io.github.efrul.ozersheli.automations.AutomationManager
import io.github.efrul.ozersheli.automations.AutomationShortcuts
import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.model.AutomationOptions
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.model.options
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.engine.AutomationCheck
import io.github.efrul.ozersheli.engine.AutomationDraftParts
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.engine.ConditionNode
import io.github.efrul.ozersheli.engine.FireOutcome
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanKind
import io.github.efrul.ozersheli.engine.PlanOptions
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.engine.RepeatOption
import io.github.efrul.ozersheli.engine.parts
import io.github.efrul.ozersheli.engine.together
import io.github.efrul.ozersheli.platform.Access
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * What starts the automation on the page. [problem] says why it never would; when that is a place without a saved
 * position, [place] is which one.
 */
@Immutable
data class WhenRow(
    val call: PlanCall,
    val piece: Piece,
    val missing: Access? = null,
    val problem: String? = null,
    val place: SavedPlace? = null,
)

/** A condition of "רק אם": [holds] now, or null when that is not known. [opposite] says it the other way around. */
@Immutable
data class IfRow(
    val node: ConditionNode,
    val piece: Piece,
    val missing: Access? = null,
    val holds: Boolean? = null,
    val opposite: String = "",
)

/** A step of "מה לעשות". [opensPanel]: the phone lets no app switch this, and a panel opens instead. */
@Immutable
data class DoRow(val step: PlanStep, val piece: Piece, val missing: Access? = null, val opensPanel: Boolean = false)

/** "בסיום": when the trigger ends ("כשמנתקים אוזניות"), and the steps that would not be put back then. */
@Immutable
data class EndRow(val text: String, val stays: List<String> = emptyList(), val restore: Boolean = false)

/**
 * One automation on its page (docs/design/screens.md §7), saved or new: what it is made of, and how it did. A
 * [command] is one that runs when its words are said; as they are typed they are [AutomationPageViewModel.ways].
 */
@Immutable
data class AutomationPage(
    val loading: Boolean = true,
    /** It was deleted while the page was open. */
    val gone: Boolean = false,
    /** It exists already: it has a switch, runs, and a menu. */
    val saved: Boolean = false,
    /** Its name as it is saved; what is being typed is [AutomationPageViewModel.name]. */
    val name: String = "",
    val enabled: Boolean = true,
    val status: String = "",
    val trigger: WhenRow? = null,
    val command: Boolean = false,
    /** The ways to say the command, as they are saved. */
    val phrases: List<String> = emptyList(),
    /** What is worth knowing about the words that were typed: another command has them, or they are a request already. */
    val note: String? = null,
    /** It waited for a time or a place before it was made a command here, and can again. */
    val wasAutomation: Boolean = false,
    val conditions: List<IfRow> = emptyList(),
    val steps: List<DoRow> = emptyList(),
    /** What was said after the words of a new command, and was not understood as something to do. */
    val unclear: String? = null,
    /** It opens a screen, and Android would not let it: a notification will wait for a tap in its place. */
    val waitsForTap: Boolean = false,
    /** Null when the trigger has no end, or nothing here can be put back. */
    val end: EndRow? = null,
    /** A notification tells of every run of the automation, not only of one that failed. */
    val notify: Boolean = true,
    /** The command says what it is about to do, and waits for an approval. */
    val askFirst: Boolean = false,
    /** It is to ask first, and cannot: what the phone has to allow for the question to be seen. */
    val askMissing: Access? = null,
    val runs: List<RunRow> = emptyList(),
    /** Its parts are not as they were saved. */
    val changed: Boolean = false,
    val saving: Boolean = false,
    /** The triggers and conditions of the loaded packs, for the pickers. Null until the engine has started. */
    val tools: List<AutomationTool>? = null,
    /** The places a trigger can wait for. */
    val places: List<SavedPlace> = emptyList(),
    /** The personal actions whose steps it can do. */
    val mine: List<Action> = emptyList(),
    /** The condition or the step that was removed last, in its words, while it can still be put back. */
    val removed: String? = null,
) {
    /** It has a trigger and something to do. */
    val complete: Boolean get() = trigger != null && steps.isNotEmpty()
}

/**
 * The page of one automation, to see and to change (docs/design/screens.md §7): automation [id], or a new one, empty or
 * from a [sentence] that is understood as a request for an automation. With [command] it is a new command of the
 * user's own: empty, or from what was said after "כשאני אומר", as far as that is understood. With [action] a new one does
 * what that personal action does ("להפעיל לבד"), and only waits for its "מתי". With [waiting] it is the one that the
 * assistant asked whether to save ([io.github.efrul.ozersheli.engine.AssistantEngine.toEdit]). What is changed here is
 * kept in a draft until [save], which checks it as the engine checks such a request
 * ([io.github.efrul.ozersheli.engine.AssistantEngine.check]); only the switch, a run by hand and deleting take effect at
 * once.
 */
class AutomationPageViewModel(
    private val graph: AppGraph,
    private val id: String? = null,
    private val sentence: String? = null,
    private val command: String? = null,
    private val action: String? = null,
    private val waiting: String? = null,
) : ViewModel() {
    /** The parts as they are on the page now. */
    private data class Draft(
        val trigger: PlanCall? = null,
        val options: PlanOptions = PlanOptions(),
        val conditions: List<ConditionNode> = emptyList(),
        val steps: List<Step> = emptyList(),
        val how: AutomationOptions = AutomationOptions(),
    ) {
        val isCommand: Boolean get() = trigger?.call == SaidCommands.TOOL

        /** A step, and how the engine said it when it was understood. */
        data class Step(val step: PlanStep, val said: String? = null)
    }

    /** What was removed, by the [words] of its row, and the parts before that. */
    private data class Removed(val words: String, val conditions: List<ConditionNode>, val steps: List<Draft.Step>)

    /** The rows of a [Draft]. */
    private data class Rows(
        val trigger: WhenRow? = null,
        val conditions: List<IfRow> = emptyList(),
        val steps: List<DoRow> = emptyList(),
        val end: EndRow? = null,
        val waitsForTap: Boolean = false,
        val askMissing: Access? = null,
    )

    private val strings = automationStrings(graph.context)

    /** The saved places as they are now, for a step that goes to one of them. */
    @Volatile
    private var placesNow: List<SavedPlace> = emptyList()
    private val pieces = AutomationPieces(graph.context) { placesNow }
    private val draft = MutableStateFlow<Draft?>(null)
    private val kept = MutableStateFlow(Draft())
    private val tools = MutableStateFlow<List<AutomationTool>?>(null)
    private val saving = MutableStateFlow(false)
    private val removed = MutableStateFlow<Removed?>(null)

    /** What is on the page was saved and it closes: another tap, while it still fades out, must not save it again. */
    private var over = false
    private val unclear = MutableStateFlow<String?>(null)

    /** The automation as it is saved, for its words ([savedRows]), until the engine said its parts once. */
    @Volatile
    private var words: SavedAutomation? = null

    /** Counts the times to look again at what the phone allows and whether the conditions hold. */
    private val looks = MutableStateFlow(0)
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val _done = MutableSharedFlow<String>(replay = 1)

    /** What a run or a step tried by hand said ("הדלקתי את הפנס"), that it was saved, or why not. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** The page is over, with what to say where it goes back to. */
    val done: SharedFlow<String> = _done.asSharedFlow()

    /** The name as it is typed. */
    var name by mutableStateOf("")
        private set

    /**
     * The ways to say the command as they are typed, the first of them as its name, with an empty one at the end for
     * another; null while the automation waits for something else.
     */
    var ways by mutableStateOf<List<String>?>(null)
        private set

    /** [ways], for what is worked out about them. */
    private val typed = MutableStateFlow<List<String>?>(null)

    /** The words of a command that was made to wait for something else, for when it is a command again. */
    private var leftWays: List<String>? = null

    /** It was a command when the page opened: it has no other "when" to go back to. */
    @Volatile
    private var wasCommand = false

    private val automation: Flow<SavedAutomation?> = if (id == null) flowOf(null) else graph.automations.observe(id)

    private val rows: Flow<Pair<Draft, Rows>?> = combine(draft, looks) { draft, look -> draft to look }
        .distinctUntilChanged()
        .transformLatest { (draft, _) ->
            if (draft == null) {
                emit(null)
            } else {
                // The engine may still be starting, right after the app.
                words?.let { savedRows(it, draft) }?.let { emit(draft to it) }
                val rows = rows(draft)
                // One that a newer look cut short got no answers, and has nothing to show.
                currentCoroutineContext().ensureActive()
                words = null
                emit(draft to rows)
            }
        }

    private val runs: Flow<List<RunRow>> = if (id == null) {
        flowOf(emptyList())
    } else {
        graph.automations.runs(id).map { runs ->
            runs.take(RUNS).map { RunRow.of(it, null, Instant.now(graph.clock), graph.clock.zone, strings) }
        }
    }

    private val places: Flow<List<SavedPlace>> = graph.settings.places.distinctUntilChanged()

    /** [noteOn] the words, once they stay as they are for a moment. */
    private val note: Flow<String?> = typed.transformLatest { ways ->
        delay(NOTE_AFTER_MS)
        val said = noteOn(ways)
        currentCoroutineContext().ensureActive()
        emit(said)
    }.onStart { emit(null) }

    /** The personal actions with steps that ask nothing: nobody is there to answer when an automation runs. */
    private val mine: Flow<List<Action>> = graph.personalActions.actions.map { all ->
        all.filter { action -> stepsOf(action)?.all { (step, _) -> graph.asks(step).isEmpty() } == true }
    }.onStart { emit(emptyList()) }

    private suspend fun stepsOf(action: Action): List<Pair<PlanStep, String?>>? =
        runCatching { graph.stepsOf(action.does, open = false) }.getOrNull()?.ifEmpty { null }

    val state: StateFlow<AutomationPage> = combine(
        rows,
        combine(kept, saving, tools, ::Triple),
        automation,
        graph.settings.automationsPaused,
        runs,
    ) { described, (kept, saving, tools), automation, paused, runs ->
        val (draft, rows) = described ?: return@combine AutomationPage()
        val command = draft.isCommand
        AutomationPage(
            loading = false,
            gone = id != null && automation == null,
            saved = id != null,
            name = automation?.name.orEmpty(),
            enabled = automation?.enabled ?: true,
            status = automation?.let {
                strings.status(it, paused && !command, Instant.now(graph.clock), graph.clock.zone)
            }.orEmpty(),
            trigger = rows.trigger,
            command = command,
            phrases = kept.trigger?.let(SaidCommands::phrases).orEmpty(),
            wasAutomation = command && !wasCommand,
            conditions = rows.conditions,
            steps = rows.steps,
            waitsForTap = rows.waitsForTap,
            end = rows.end,
            notify = draft.how.notifyAfterRun,
            askFirst = draft.how.askFirst,
            askMissing = rows.askMissing,
            runs = runs,
            changed = draft != kept,
            saving = saving,
            tools = tools,
        )
    }.combine(places) { page, places -> page.copy(places = places) }
        .combine(note) { page, note -> page.copy(note = note.takeIf { page.command }) }
        .combine(unclear) { page, words -> page.copy(unclear = words) }
        .combine(mine) { page, mine -> page.copy(mine = mine) }
        .combine(removed) { page, removed -> page.copy(removed = removed?.words) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutomationPage())

    init {
        viewModelScope.launch {
            placesNow = places.first()
            val start = load()
            wasCommand = start.isCommand
            if (wasCommand) show(start.trigger?.let(SaidCommands::phrases).orEmpty())
            draft.value = start
            tools.value = runCatching { graph.engine.automationTools() }.getOrDefault(emptyList())
        }
        // The trigger may wait for the place that was changed.
        viewModelScope.launch {
            places.drop(1).collect {
                placesNow = it
                refresh()
            }
        }
    }

    private suspend fun load(): Draft {
        val saved = id?.let { graph.automations.get(it) }
        if (saved != null) {
            name = saved.name.orEmpty()
            val plan = pieces.of(saved).plan
            val said = AutomationPieces.said(saved).takeIf { it.size == plan?.steps?.size }
            return Draft(
                trigger = plan?.trigger,
                options = plan?.options ?: PlanOptions(),
                conditions = plan?.conditions.parts(),
                steps = plan?.steps.orEmpty().mapIndexed { i, step -> Draft.Step(step, said?.get(i)) },
                how = saved.options,
            ).also {
                kept.value = it
                words = saved
            }
        }
        if (command != null) return newCommand(command)
        if (action != null) return byItself(action)
        waiting?.let { token -> runCatching { graph.engine.toEdit(token) }.getOrNull() }?.let { return of(it) }
        return sentence?.let { understood(it) } ?: Draft()
    }

    /** What the request [text] for an automation says, or null when it is not understood as one. */
    private suspend fun understood(text: String): Draft? =
        runCatching { graph.engine.draft(text) }.getOrNull()?.let(::of)

    private fun of(parts: AutomationDraftParts): Draft {
        val trigger = parts.trigger
        return Draft(
            trigger = trigger,
            options = PlanOptions(
                repeat = if (parts.repeat == RepeatOption.Once && trigger != null) repeat(trigger) else parts.repeat,
            ),
            conditions = parts.condition.parts(),
            steps = parts.steps.map { Draft.Step(it.step, it.summary) },
            how = AutomationManager.byDefault(trigger, parts.putBack).copy(askFirst = parts.askFirst),
        )
    }

    /**
     * A new command from what was [said] after "כשאני אומר". When all of it is not understood, it is parted into the
     * words and what to do where a verb comes, and what to do is left on the page to be said another way.
     */
    private suspend fun newCommand(said: String): Draft {
        val empty = Draft(trigger = PlanCall(SaidCommands.TOOL), options = PlanOptions(repeat = RepeatOption.Always))
        if (said.isBlank()) return empty
        understood("$WHEN_I_SAY $said")?.takeIf { it.isCommand }?.let { return it }
        val (words, request) = NamedRequest.split(said)
        val step = request.ifEmpty { null }?.let { runCatching { graph.engine.step(it) }.getOrNull() }
        if (step == null) unclear.value = request.ifEmpty { null }
        return empty.copy(
            trigger = SaidCommands.trigger(listOf(words)),
            steps = listOfNotNull(step).map { Draft.Step(it.step, it.summary) },
        )
    }

    /** What the personal action [id] does, as steps. A request that is more than one step is left to be put in words. */
    private suspend fun byItself(id: String): Draft {
        val action = graph.personalActions.get(id) ?: return Draft()
        name = action.label
        val all = graph.stepsOf(action.does, open = false)
        // Nobody is there to answer what a step asks each time, so it waits to be said whole.
        val (steps, asking) = all.orEmpty().partition { (step, _) -> graph.asks(step).isEmpty() }
        unclear.value = asking.firstOrNull()?.let { (step, said) -> pieces.step(step, said).text }
            ?: (action.does as? ActionDoes.Say)?.text.takeIf { all == null }
        return Draft(
            steps = steps.mapIndexed { i, (step, said) ->
                Draft.Step(step.copy(id = "s${i + 1}"), said)
            },
        )
    }

    /** Puts [words] on the page as the ways to say the command, and an empty one after them. */
    private fun show(words: List<String>?) {
        ways = words?.dropLastWhile { it.isBlank() }?.plus("")
        typed.value = ways
    }

    /**
     * The first thing worth knowing about the words of [ways]: they are another command's, or a request already. The
     * words that the command was saved with need no note.
     */
    private suspend fun noteOn(ways: List<String>?): String? {
        val phrases = ways?.let(::said).orEmpty()
        if (phrases == kept.value.trigger?.let(SaidCommands::phrases)) return null
        val taken = phrases.firstOrNull { graph.saidCommands.same(it, except = id) != null }
        if (taken != null) return graph.context.getString(R.string.command_taken, taken)
        return phrases.firstNotNullOfOrNull { phrase ->
            val step = runCatching { graph.engine.step(phrase) }.getOrNull()
            step?.let {
                graph.context.getString(R.string.command_instead, phrase, pieces.step(it.step, it.summary).text)
            }
        }
    }

    /** What is said of [ways], each once and without marks around it. */
    private fun said(ways: List<String>): List<String> = SaidCommands.phrases(SaidCommands.trigger(ways))

    /** What the draft's parts say of themselves now. */
    private suspend fun rows(draft: Draft): Rows {
        val steps = draft.steps.map { (step, said) ->
            val piece = pieces.step(step, said)
            val opensPanel = step.call == SWITCH && preview(PlanCall(step.call, step.args))?.data?.get("via") == PANEL
            DoRow(step, piece, missing(piece), opensPanel)
        }
        // The words of a command are edited on the page itself.
        val words = WhenRow(PlanCall(SaidCommands.TOOL), Piece(OzerIcons.Voice, "")).takeIf { draft.isCommand }
        val trigger = words ?: draft.trigger?.let { call ->
            val answer = preview(call)
            val place = call.args.text("place")?.let { id -> places.first().firstOrNull { it.id == id } }
            val said = answer?.data?.get("text") as? String ?: pieces.unsaid(call, place?.words) ?: toolName(call)
            // An event on the phone, unlike a time, comes again and again, unless it was asked for once.
            val repeat = draft.options.repeat
            val once = repeat.single && (repeat != RepeatOption.Once || answer?.data?.get("at") != null)
            val piece = pieces.trigger(
                call,
                if (once) graph.context.getString(R.string.automation_once, said) else said,
            ).needing(answer)
            val problem = if (answer?.ok == false) answer.say ?: said else null
            WhenRow(call, piece, missing(piece), problem, place.takeIf { problem != null })
        }
        val conditions = draft.conditions.map { node ->
            val answers = node.calls().associateWith { preview(it) }
            val said = answers.mapValues { (call, answer) -> answer?.data?.get("text") as? String ?: toolName(call) }
            val holds = runCatching { graph.engine.holds(Plan(steps = emptyList(), conditions = node)) }.getOrNull()
            ifRow(node, holds, answers.values) { said[it].orEmpty() }
        }
        return Rows(trigger, conditions, steps, end(draft, steps), waitsForTap(draft), askMissing(draft))
    }

    /**
     * Whether a screen that [draft] opens would wait in a notification
     * ([io.github.efrul.ozersheli.platform.Screens]). A command runs while the assistant is seen, and opens it at once.
     */
    private suspend fun waitsForTap(draft: Draft): Boolean {
        if (draft.isCommand || draft.steps.isEmpty() || graph.screens.always()) return false
        val kept = graph.settings.keptAnswers.first()
        return runCatching {
            val phone = graph.availability()
            draft.steps.any { phone.opensScreen(it.step.call, kept, it.step.args) }
        }.getOrDefault(false)
    }

    private fun ifRow(
        node: ConditionNode,
        holds: Boolean?,
        answers: Collection<CallPreview?> = emptyList(),
        said: (PlanCall) -> String,
    ): IfRow {
        val piece = answers.fold(pieces.condition(node, said)) { piece, answer -> piece.needing(answer) }
        val opposite = pieces.condition(if (node is ConditionNode.Not) node.item else ConditionNode.Not(node), said)
        return IfRow(node, piece, missing(piece), holds, opposite.text)
    }

    /**
     * The parts of [draft] in the words [automation] was saved with, which take no engine. Null when they do not say
     * each part: another trigger or condition was picked, there is more than one condition, or it is an old one.
     */
    private fun savedRows(automation: SavedAutomation, draft: Draft): Rows? {
        val trigger = draft.trigger?.takeIf { it == kept.value.trigger } ?: return null
        val fires = pieces.trigger(trigger, AutomationPieces.fires(automation) ?: return null)
        val conditions = draft.conditions.map { node ->
            val said = AutomationPieces.condition(automation)
                ?.takeIf { listOf(node) == kept.value.conditions && node.calls().size == 1 } ?: return null
            ifRow(node, holds = null) { said }
        }
        val steps = draft.steps.map { (step, said) -> pieces.step(step, said).let { DoRow(step, it, missing(it)) } }
        return Rows(WhenRow(trigger, fires, missing(fires)), conditions, steps, askMissing = askMissing(draft))
    }

    private suspend fun end(draft: Draft, steps: List<DoRow>): EndRow? {
        val trigger = draft.trigger ?: return null
        val plan = Plan(steps = draft.steps.map { it.step }, kind = PlanKind.AUTOMATION, trigger = trigger)
        val end = runCatching { graph.automationManager.end(plan) }.getOrNull()?.takeIf { it.restorable.isNotEmpty() }
        return end?.let {
            EndRow(
                text = it.text,
                stays = steps.filter { row -> row.step.id in end.notRestorable }.map { row -> row.piece.text },
                restore = draft.how.onEnd == SavedAutomation.END_RESTORE,
            )
        }
    }

    /** With the permissions that [answer] names: whether the phone's calendar is one of them, only the tool knows. */
    private fun Piece.needing(answer: CallPreview?): Piece {
        val named = (answer?.data?.get("permissions") as? List<*>).orEmpty().filterIsInstance<String>()
        return copy(access = (access + Access.of(named)).distinct())
    }

    private suspend fun toolName(call: PlanCall): String =
        runCatching { graph.engine.automationTools() }.getOrNull()?.firstOrNull { it.id == call.call }?.name.orEmpty()

    private fun missing(piece: Piece): Access? = piece.access.firstOrNull { !granted(it) }

    private fun granted(access: Access): Boolean = access.granted(graph.context, graph.capabilities)

    /** What a trigger or a condition says of itself with these values, for the pickers. */
    suspend fun preview(call: PlanCall): CallPreview? = runCatching { graph.engine.preview(call) }
        .onFailure { if (it is CancellationException) throw it }
        .getOrNull()

    /** Back on the screen: what the phone allows may have changed in its settings, and the time has passed. */
    fun refresh() = looks.update { it + 1 }

    fun rename(text: String) {
        name = text
    }

    /** The way at [index] to say the command, as it is typed. */
    fun setWay(index: Int, text: String) {
        val now = ways ?: return
        show(now.with(index, text))
    }

    private fun change(change: (Draft) -> Draft) {
        val old = draft.value ?: return
        val new = draft.updateAndGet { it?.let(change) } ?: return
        // Once other parts are there, what was removed before does not come back into them.
        if (new.conditions != old.conditions || new.steps != old.steps) removed.value = null
    }

    private fun remove(words: String?, change: (Draft) -> Draft) {
        val before = draft.value ?: return
        change(change)
        if (words != null) removed.value = Removed(words, before.conditions, before.steps)
    }

    /** "ביטול" of the last [removeStep] or [removeCondition]. */
    fun putBack() = removed.value?.let { was -> change { it.copy(conditions = was.conditions, steps = was.steps) } }

    fun forgetRemoved() {
        removed.value = null
    }

    fun setTrigger(call: PlanCall) {
        val command = call.call == SaidCommands.TOOL
        if (command && ways == null) show(leftWays.orEmpty())
        if (!command && ways != null) {
            leftWays = ways
            show(null)
        }
        // One that was a command when it was saved is the same one again.
        val trigger = kept.value.trigger?.takeIf { command && kept.value.isCommand } ?: call
        change { d ->
            // A plan that was saved keeps how it repeats as long as its trigger is the same one.
            if (trigger ==
                d.trigger
            ) {
                d
            } else {
                // One that now lasts until a time puts back then what it changed, unless it is turned off.
                val lasts = AutomationManager.lasts(trigger) && !AutomationManager.lasts(d.trigger)
                d.copy(
                    trigger = trigger,
                    options = d.options.copy(repeat = repeat(trigger)),
                    how = if (lasts) d.how.copy(onEnd = SavedAutomation.END_RESTORE) else d.how,
                )
            }
        }
    }

    /** Adds [node] to "רק אם", or puts it in the place of the one at [index]. */
    fun setCondition(index: Int?, node: ConditionNode) =
        change { it.copy(conditions = it.conditions.with(index, node)) }

    fun removeCondition(index: Int) = remove(state.value.conditions.getOrNull(index)?.piece?.text) { d ->
        d.copy(conditions = d.conditions.filterIndexed { i, _ -> i != index })
    }

    /**
     * Adds [step], said as [said], to "מה לעשות", or puts it in the place of the one at [index]. An added one stands for
     * what was not understood of a new command.
     */
    fun setStep(index: Int?, step: PlanStep, said: String? = null) {
        if (index == null) unclear.value = null
        change { d ->
            // A step keeps its id for as long as it is there: another one may use its answer.
            val id =
                d.steps.getOrNull(index ?: -1)?.step?.id
                    ?: "s" + ((d.steps.mapNotNull { it.step.number }.maxOrNull() ?: 0) + 1)
            d.copy(steps = d.steps.with(index, Draft.Step(step.copy(id = id), said)))
        }
    }

    /** Adds the steps of the personal action [action], as they are now, or puts them in the place of the one at [index]. */
    fun addSteps(index: Int?, action: Action) {
        viewModelScope.launch {
            val own = stepsOf(action) ?: return@launch
            if (index == null) unclear.value = null
            change { d ->
                val last = d.steps.mapNotNull { it.step.number }.maxOrNull() ?: 0
                val added = own.mapIndexed { i, (step, said) -> Draft.Step(step.copy(id = "s${last + i + 1}"), said) }
                val at = index ?: d.steps.size
                d.copy(steps = d.steps.take(at) + added + d.steps.drop(at + 1))
            }
        }
    }

    private val PlanStep.number: Int? get() = id.removePrefix("s").toIntOrNull()

    /** A request in words as a step ("תשלחו לאמא שיצאתי"). Returns whether it was understood as one. */
    suspend fun setWords(index: Int?, text: String): Boolean {
        val step = runCatching { graph.engine.step(text) }.getOrNull() ?: return false
        setStep(index, step.step, step.summary)
        return true
    }

    fun removeStep(index: Int) = remove(state.value.steps.getOrNull(index)?.piece?.text) { d ->
        d.copy(steps = d.steps.filterIndexed { i, _ -> i != index })
    }

    /** The steps by their [ids], in the order they were dragged into. */
    fun moveSteps(ids: List<String>) = change { d -> d.copy(steps = d.steps.sortedBy { ids.indexOf(it.step.id) }) }

    /** "להחזיר למה שהיה", when the trigger ends. */
    fun setRestore(restore: Boolean) = change {
        val end = if (restore) SavedAutomation.END_RESTORE else SavedAutomation.END_KEEP
        it.copy(how = it.how.copy(onEnd = end))
    }

    /** Whether a notification tells of every run, and not only of one that failed. */
    fun setNotify(notify: Boolean) = change { it.copy(how = it.how.copy(notifyAfterRun = notify)) }

    /**
     * Whether it waits for an approval each time. Returns false when an automation is to [ask] and cannot yet: its
     * question is a notification, and the app may not show any.
     */
    fun setAskFirst(ask: Boolean): Boolean {
        change { it.copy(how = it.how.copy(askFirst = ask)) }
        return draft.value?.let(::askMissing) == null
    }

    /** The question of an automation is a notification; a command asks in the assistant. */
    private fun askMissing(draft: Draft): Access? =
        Access.NOTIFICATIONS.takeIf { draft.how.askFirst && !draft.isCommand && !granted(it) }

    /**
     * The step at [index] as a plan of its own and what it is called, to be tried in the assistant: there it can ask to
     * be approved, and shows its card.
     */
    fun stepToTry(index: Int): Pair<Plan, String>? =
        state.value.steps.getOrNull(index)?.let { Plan(steps = listOf(it.step)) to it.piece.text }

    /** All the steps as they are on the page, and what they are called: "ניסיון", without the trigger and conditions. */
    fun toTry(): Pair<Plan, String>? {
        val steps = state.value.steps.map { it.step to it.piece.text }.ifEmpty { return null }
        val plan = ActionPlans.of(steps, askFirst = state.value.askFirst)
        return plan to name.trim().ifEmpty { AutomationPieces.joined(steps.map { it.second }) }
    }

    /** Saves a new place, for the trigger to wait for. */
    suspend fun addPlace(place: SavedPlace): SavedPlace = graph.savePlace(place)

    /** Saves where the phone is now as the place the trigger waits for, as "תשמרו את המיקום הזה בתור הבית" does. */
    fun savePlace() {
        val place = draft.value?.trigger?.args?.get("place") ?: return
        viewModelScope.launch {
            val step = PlanStep(id = "s1", call = REMEMBER, args = mapOf("place" to place))
            val said = runCatching { graph.engine.run(Plan(steps = listOf(step)), "") }.getOrNull()?.sayText()
            say(said ?: graph.context.getString(R.string.automation_run_now_failed))
            refresh()
        }
    }

    fun setEnabled(enabled: Boolean) {
        val id = id ?: return
        graph.appScope.launch { graph.automationManager.setEnabled(id, enabled) }
    }

    /**
     * Checks what is on the page and saves it, or says why it cannot be. A new automation is over then ([done]), and so
     * is a saved one with [leave]; otherwise the page goes on from what was saved.
     */
    fun save(leave: Boolean = false) {
        val draft = draft.value ?: return
        val steps = state.value.steps
        val phrases = ways?.let(::said).orEmpty()
        val now = if (draft.isCommand) draft.copy(trigger = SaidCommands.trigger(phrases)) else draft
        val trigger = now.trigger?.takeUnless { now.isCommand && phrases.isEmpty() } ?: return
        if (now.steps.isEmpty() || saving.value || over) return
        saving.value = true
        viewModelScope.launch {
            val failed = graph.context.getString(R.string.automation_edit_failed)
            val plan = Plan(
                steps = now.steps.map { it.step },
                kind = PlanKind.AUTOMATION,
                trigger = trigger,
                conditions = now.conditions.together(),
                options = now.options,
            )
            val said = now.steps.map { (step, said) ->
                steps.firstOrNull { it.step == step }?.piece?.text ?: pieces.step(step, said).text
            }
            when (val checked = runCatching { graph.engine.check(plan, said) }.getOrNull()) {
                is AutomationCheck.Ok -> {
                    val saved = runCatching { store(checked, now) }.getOrNull()
                    when {
                        saved == null -> say(failed)

                        id == null || leave -> {
                            over = true
                            _done.emit(savedMessage(saved))
                        }

                        else -> {
                            kept.value = now
                            // Its trigger is what was typed, unless another was chosen meanwhile.
                            change { if (it.trigger == draft.trigger) it.copy(trigger = trigger) else it }
                            if (now.isCommand && ways?.let(::said) == phrases) show(phrases)
                            say(savedMessage(saved))
                        }
                    }
                }

                is AutomationCheck.Failed -> say(checked.say)

                null -> say(failed)
            }
            saving.value = false
        }
    }

    private suspend fun store(checked: AutomationCheck.Ok, draft: Draft): SavedAutomation? {
        val manager = graph.automationManager
        // Asked for what is saved, and not read off the page: its row comes only after the engine, maybe after "שמירה".
        val ends = runCatching { manager.end(checked.plan) }.getOrNull()?.restorable.orEmpty().isNotEmpty()
        val options = draft.how.copy(onEnd = if (ends) draft.how.onEnd else SavedAutomation.END_KEEP)
        val saved = if (id == null) {
            manager.save(checked.plan, checked.text, options)
        } else {
            manager.change(id, checked.plan, checked.text, options)
        } ?: return null
        // A command is called by its words.
        val called = if (draft.isCommand) "" else name.trim()
        val named = if (called == saved.name.orEmpty()) saved else manager.rename(saved.id, called)
        if (id != null) AutomationShortcuts.update(graph.context, named ?: saved)
        return named ?: saved
    }

    /** That it was saved, with what is most worth knowing: what it needs in order to work, or when it runs. */
    private fun savedMessage(saved: SavedAutomation): String {
        val context = graph.context
        val missing = pieces.of(saved).access.firstOrNull { !granted(it) }
        val next = saved.nextAt
        return when {
            missing != null -> context.getString(R.string.automation_saved_missing, context.getString(missing.label))

            SaidCommands.isCommand(saved) ->
                context.getString(R.string.command_saved, SaidCommands.phrases(saved).firstOrNull().orEmpty())

            next != null -> context.getString(
                R.string.automation_saved_next,
                strings.moment(next, Instant.now(graph.clock), graph.clock.zone),
            )

            else -> context.getString(R.string.automation_saved)
        }
    }

    fun runNow() {
        val id = id ?: return
        graph.appScope.launch {
            val run = graph.automationManager.runNow(id)
            val context = graph.context
            val command = ways != null
            val message = when {
                run == null -> context.getString(R.string.automation_run_now_nothing)

                run.outcome == FireOutcome.MANUAL -> run.say.ifBlank { null } ?: context.getString(
                    if (command) R.string.command_run_now_done else R.string.automation_run_now_done,
                )

                // The steps say why in Hebrew; the error is for the log, in English.
                else -> run.say.ifBlank { null } ?: context.getString(
                    if (command) R.string.command_run_now_failed else R.string.automation_run_now_failed,
                )
            }
            say(message)
        }
    }

    /** Whether the launcher takes shortcuts, for "הוספה למסך הבית". */
    val canPin: Boolean = id != null && AutomationShortcuts.canPin(graph.context)

    /** Asks the launcher to pin a shortcut with [icon] that runs this automation; says so when it would not ask. */
    fun pin(icon: ShortcutIcon) {
        val id = id ?: return
        graph.appScope.launch {
            val saved = graph.automations.get(id) ?: return@launch
            if (!AutomationShortcuts.pin(graph.context, saved, icon)) {
                say(graph.context.getString(R.string.automation_shortcut_failed))
            }
        }
    }

    fun delete() {
        val id = id ?: return
        graph.appScope.launch {
            graph.automationManager.delete(id)
            AutomationShortcuts.disable(graph.context, id)
        }
        _done.tryEmit(
            graph.context.getString(if (ways != null) R.string.commands_deleted else R.string.automations_deleted),
        )
    }

    private suspend fun say(message: String) = _messages.emit(message)

    private fun <T> List<T>.with(index: Int?, item: T): List<T> =
        if (index == null || index !in indices) this + item else mapIndexed { i, it -> if (i == index) item else it }

    private companion object {
        /** How many of the last runs the page shows. */
        const val RUNS = 4
        const val SWITCH = "setting.switch"
        const val PANEL = "panel"
        const val REMEMBER = "places.remember"

        /** How a command begins when it is said, for the engine to read what came after it. */
        const val WHEN_I_SAY = "כשאני אומר"

        /** How long the words of a command stay as they are before something is said of them. */
        const val NOTE_AFTER_MS = 500L

        /** A time without days, and anything on a date, is once; everything else is a rule, and comes again. */
        fun repeat(call: PlanCall): RepeatOption =
            if ("date" in call.args || (call.call == "trigger.time.at" && "days" !in call.args)) {
                RepeatOption.Once
            } else {
                RepeatOption.Always
            }
    }
}
