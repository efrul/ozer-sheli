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
import io.github.efrul.ozersheli.assist.sayText
import io.github.efrul.ozersheli.assist.words
import io.github.efrul.ozersheli.automations.AutomationShortcuts
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.engine.AutomationCheck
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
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

/** One automation on its page (docs/design/screens.md §7), saved or new: what it is made of, and how it did. */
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
    val conditions: List<IfRow> = emptyList(),
    val steps: List<DoRow> = emptyList(),
    /** Null when the trigger has no end, or nothing here can be put back. */
    val end: EndRow? = null,
    val runs: List<RunRow> = emptyList(),
    /** Its parts are not as they were saved. */
    val changed: Boolean = false,
    val saving: Boolean = false,
    /** The triggers and conditions of the loaded packs, for the pickers. Null until the engine has started. */
    val tools: List<AutomationTool>? = null,
    /** The places a trigger can wait for. */
    val places: List<SavedPlace> = emptyList(),
) {
    /** It has a trigger and something to do. */
    val complete: Boolean get() = trigger != null && steps.isNotEmpty()
}

/**
 * The page of one automation, to see and to change (docs/design/screens.md §7): automation [id], or a new one, empty or
 * from a [sentence] that is understood as a request for an automation. What is changed here is kept in a draft until
 * [save], which checks it as the engine checks such a request ([io.github.efrul.ozersheli.engine.AssistantEngine.check]);
 * only the switch, a run by hand and deleting take effect at once.
 */
class AutomationPageViewModel(
    private val graph: AppGraph,
    private val id: String? = null,
    private val sentence: String? = null,
) : ViewModel() {
    /** The parts as they are on the page now. */
    private data class Draft(
        val trigger: PlanCall? = null,
        val options: PlanOptions = PlanOptions(),
        val conditions: List<ConditionNode> = emptyList(),
        val steps: List<Step> = emptyList(),
        val restore: Boolean = false,
    ) {
        /** A step, and how the engine said it when it was understood. */
        data class Step(val step: PlanStep, val said: String? = null)
    }

    /** The rows of a [Draft]. */
    private data class Rows(
        val trigger: WhenRow? = null,
        val conditions: List<IfRow> = emptyList(),
        val steps: List<DoRow> = emptyList(),
        val end: EndRow? = null,
    )

    private val strings = automationStrings(graph.context)
    private val pieces = AutomationPieces(graph.context)
    private val draft = MutableStateFlow<Draft?>(null)
    private val kept = MutableStateFlow(Draft())
    private val tools = MutableStateFlow<List<AutomationTool>?>(null)
    private val saving = MutableStateFlow(false)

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

    val state: StateFlow<AutomationPage> = combine(
        rows,
        combine(kept, saving, tools, ::Triple),
        automation,
        graph.settings.automationsPaused,
        runs,
    ) { described, (kept, saving, tools), automation, paused, runs ->
        val (draft, rows) = described ?: return@combine AutomationPage()
        AutomationPage(
            loading = false,
            gone = id != null && automation == null,
            saved = id != null,
            name = automation?.name.orEmpty(),
            enabled = automation?.enabled ?: true,
            status = automation?.let {
                strings.status(it, paused, Instant.now(graph.clock), graph.clock.zone)
            }.orEmpty(),
            trigger = rows.trigger,
            conditions = rows.conditions,
            steps = rows.steps,
            end = rows.end,
            runs = runs,
            changed = draft != kept,
            saving = saving,
            tools = tools,
        )
    }.combine(places) { page, places -> page.copy(places = places) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutomationPage())

    init {
        viewModelScope.launch {
            val start = load()
            draft.value = start
            tools.value = runCatching { graph.engine.automationTools() }.getOrDefault(emptyList())
        }
        // The trigger may wait for the place that was changed.
        viewModelScope.launch { places.drop(1).collect { refresh() } }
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
                restore = saved.onEnd == SavedAutomation.END_RESTORE,
            ).also {
                kept.value = it
                words = saved
            }
        }
        val parts = sentence?.let { runCatching { graph.engine.draft(it) }.getOrNull() } ?: return Draft()
        val trigger = parts.trigger
        return Draft(
            trigger = trigger,
            options = PlanOptions(
                repeat = if (parts.repeat == RepeatOption.Once && trigger != null) repeat(trigger) else parts.repeat,
            ),
            conditions = parts.condition.parts(),
            steps = parts.steps.map { Draft.Step(it.step, it.summary) },
        )
    }

    /** What the draft's parts say of themselves now. */
    private suspend fun rows(draft: Draft): Rows {
        val steps = draft.steps.map { (step, said) ->
            val piece = pieces.step(step, said)
            val opensPanel = step.call == SWITCH && preview(PlanCall(step.call, step.args))?.data?.get("via") == PANEL
            DoRow(step, piece, missing(piece), opensPanel)
        }
        val trigger = draft.trigger?.let { call ->
            val answer = preview(call)
            val place = call.args.text("place")?.let { id -> places.first().firstOrNull { it.id == id } }
            val said = answer?.data?.get("text") as? String ?: pieces.unsaid(call, place?.words) ?: toolName(call)
            // An event on the phone, unlike a time, comes again and again whatever was said.
            val once = draft.options.repeat == RepeatOption.Once && answer?.data?.get("at") != null
            val piece = pieces.trigger(
                call,
                if (once) graph.context.getString(R.string.automation_once, said) else said,
            )
            val problem = if (answer?.ok == false) answer.say ?: said else null
            WhenRow(call, piece, missing(piece), problem, place.takeIf { problem != null })
        }
        val conditions = draft.conditions.map { node ->
            val said = node.calls().associateWith { call ->
                preview(call)?.data?.get("text") as? String
                    ?: toolName(call)
            }
            val holds = runCatching { graph.engine.holds(Plan(steps = emptyList(), conditions = node)) }.getOrNull()
            ifRow(node, holds) { said[it].orEmpty() }
        }
        return Rows(trigger, conditions, steps, end(draft, steps))
    }

    private fun ifRow(node: ConditionNode, holds: Boolean?, said: (PlanCall) -> String): IfRow {
        val piece = pieces.condition(node, said)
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
        return Rows(WhenRow(trigger, fires, missing(fires)), conditions, steps)
    }

    private suspend fun end(draft: Draft, steps: List<DoRow>): EndRow? {
        val trigger = draft.trigger ?: return null
        val plan = Plan(steps = draft.steps.map { it.step }, kind = PlanKind.AUTOMATION, trigger = trigger)
        val end = runCatching { graph.automationManager.end(plan) }.getOrNull()?.takeIf { it.restorable.isNotEmpty() }
        return end?.let {
            EndRow(
                text = it.text,
                stays = steps.filter { row -> row.step.id in end.notRestorable }.map { row -> row.piece.text },
                restore = draft.restore,
            )
        }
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

    private fun change(change: (Draft) -> Draft) = draft.update { it?.let(change) }

    fun setTrigger(call: PlanCall) = change { d ->
        // A plan that was saved keeps how it repeats as long as its trigger is the same one.
        if (call == d.trigger) d else d.copy(trigger = call, options = d.options.copy(repeat = repeat(call)))
    }

    /** Adds [node] to "רק אם", or puts it in the place of the one at [index]. */
    fun setCondition(index: Int?, node: ConditionNode) =
        change { it.copy(conditions = it.conditions.with(index, node)) }

    fun removeCondition(index: Int) = change { d ->
        d.copy(conditions = d.conditions.filterIndexed { i, _ -> i != index })
    }

    /** Adds [step], said as [said], to "מה לעשות", or puts it in the place of the one at [index]. */
    fun setStep(index: Int?, step: PlanStep, said: String? = null) = change { d ->
        // A step keeps its id for as long as it is there: another one may use its answer.
        val id =
            d.steps.getOrNull(index ?: -1)?.step?.id
                ?: "s" + ((d.steps.mapNotNull { it.step.number }.maxOrNull() ?: 0) + 1)
        d.copy(steps = d.steps.with(index, Draft.Step(step.copy(id = id), said)))
    }

    private val PlanStep.number: Int? get() = id.removePrefix("s").toIntOrNull()

    /** A request in words as a step ("תשלחו לאמא שיצאתי"). Returns whether it was understood as one. */
    suspend fun setWords(index: Int?, text: String): Boolean {
        val step = runCatching { graph.engine.step(text) }.getOrNull() ?: return false
        setStep(index, step.step, step.summary)
        return true
    }

    fun removeStep(index: Int) = change { d -> d.copy(steps = d.steps.filterIndexed { i, _ -> i != index }) }

    /** "להחזיר למה שהיה", when the trigger ends. */
    fun setRestore(restore: Boolean) = change { it.copy(restore = restore) }

    /** Runs the step at [index] now, as a request does, and says what it said. */
    fun tryStep(index: Int) {
        val row = state.value.steps.getOrNull(index) ?: return
        viewModelScope.launch {
            val said = runCatching {
                graph.engine.run(Plan(steps = listOf(row.step)), row.piece.text)
            }.getOrNull()?.sayText()
            say(said ?: graph.context.getString(R.string.automation_run_now_failed))
        }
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
        val now = draft.value ?: return
        val steps = state.value.steps
        val trigger = now.trigger ?: return
        if (now.steps.isEmpty() || saving.value) return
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

                        id == null || leave -> _done.emit(savedMessage(saved))

                        else -> {
                            kept.value = now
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
        val restore = draft.restore && state.value.end != null
        val onEnd = if (restore) SavedAutomation.END_RESTORE else SavedAutomation.END_KEEP
        val manager = graph.automationManager
        val saved = if (id == null) {
            manager.save(checked.plan, checked.text, onEnd)
        } else {
            manager.change(id, checked.plan, checked.text, onEnd)
        } ?: return null
        val named = if (name.trim() == saved.name.orEmpty()) saved else manager.rename(saved.id, name.trim())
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
            val message = when {
                run == null -> context.getString(R.string.automation_run_now_nothing)

                run.outcome == FireOutcome.MANUAL ->
                    run.say.ifBlank { null } ?: context.getString(R.string.automation_run_now_done)

                // The steps say why in Hebrew; the error is for the log, in English.
                else -> run.say.ifBlank { null } ?: context.getString(R.string.automation_run_now_failed)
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
        _done.tryEmit(graph.context.getString(R.string.automations_deleted))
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

        /** A time without days is once; everything else is a rule, and comes again. */
        fun repeat(call: PlanCall): RepeatOption =
            if (call.call == "trigger.time.at" && ("date" in call.args || "days" !in call.args)) {
                RepeatOption.Once
            } else {
                RepeatOption.Always
            }
    }
}
