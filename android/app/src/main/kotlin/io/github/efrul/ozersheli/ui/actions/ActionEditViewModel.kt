package io.github.efrul.ozersheli.ui.actions

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.actions.ActionPlaces
import io.github.efrul.ozersheli.actions.ActionPlaces.setTile
import io.github.efrul.ozersheli.actions.ActionPlaces.tileOf
import io.github.efrul.ozersheli.actions.ActionPlaces.tilesFull
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.actions.asks
import io.github.efrul.ozersheli.actions.stepsOf
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.PersonalActions
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.engine.AutomationCheck
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.engine.ConfirmOption
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.surfaces.IconGuess
import io.github.efrul.ozersheli.ui.automations.AutomationPieces
import io.github.efrul.ozersheli.ui.automations.Piece
import io.github.efrul.ozersheli.ui.automations.StepLine
import io.github.efrul.ozersheli.ui.home.missing
import io.github.efrul.ozersheli.ui.home.pieceOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A part of what a personal action does. */
sealed interface ActionPart {
    /** All of it: a switch, a request in words, or what no step can come after, as opening a screen. */
    data class Whole(val does: ActionDoes) : ActionPart

    /** One of its steps, how the engine said it when it was understood, and what it asks each time it runs. */
    data class Step(val step: PlanStep, val said: String? = null, val asks: List<String> = emptyList()) : ActionPart
}

/** What is chosen on the page of a personal action, and saved with it. */
@Immutable
data class ActionEdit(
    /** As it is typed; empty while it is called by what it does. */
    val name: String = "",
    val parts: List<ActionPart> = emptyList(),
    /** Its steps wait for an approval each time. */
    val askFirst: Boolean = false,
    /** The icon that was chosen for it; null while it has the one that fits it. */
    val icon: ShortcutIcon? = null,
    val inQuick: Boolean = true,
    /** On one of the personal tiles in Quick Settings (U45). */
    val inTile: Boolean = false,
    /** A shortcut on the home screen: asked for on saving, when it has none yet. */
    val inShortcut: Boolean = false,
    /** "מתי להציע": when it goes up to "מתאים לעכשיו". */
    val showWhen: ShowWhen = ShowWhen.Always,
) {
    /** The one thing that it does as a whole, and not as steps. */
    val whole: ActionDoes? get() = (parts.singleOrNull() as? ActionPart.Whole)?.does

    /** Something can come after it: a screen that opens, listening and typing are the end of it. */
    val goesOn: Boolean
        get() = when (whole) {
            is ActionDoes.OpenScreen, is ActionDoes.Listen, is ActionDoes.Type -> false
            else -> true
        }

    /** A screen does not open from a tile. */
    val canTile: Boolean get() = whole !is ActionDoes.OpenScreen
}

/** What was removed, by the [words] of its row, and all the [parts] before that. */
@Immutable
data class RemovedStep(val words: String, val parts: List<ActionPart>)

/**
 * The page of a personal action (U17, docs/design/screens.md §17). [id] is null for a new one. [edit] is what is chosen
 * on it now, and [kept] what was saved.
 */
@Immutable
data class ActionDraft(
    val id: String? = null,
    val edit: ActionEdit = ActionEdit(),
    val kept: ActionEdit = ActionEdit(),
    /** [ActionEdit.parts] as their rows say them. */
    val lines: List<StepLine> = emptyList(),
    /** What it is called without a name of its own: what it does. */
    val called: String = "",
    /** Every tile has another action, so this one cannot have one. */
    val tilesFull: Boolean = false,
    /** It already has a shortcut, so saving only renames it. */
    val pinned: Boolean = false,
    /** The launcher takes shortcuts. */
    val canPin: Boolean = false,
    /** [ActionEdit.showWhen] as its row says it, and what it needs and was not allowed yet. */
    val condition: Piece? = null,
    val missing: Access? = null,
    /** The step that was removed last, while it can still be put back. */
    val removed: RemovedStep? = null,
    val loaded: Boolean = false,
    val saving: Boolean = false,
    /** Saved or deleted: the screen closes. */
    val done: Boolean = false,
) {
    val changed: Boolean get() = edit != kept

    /** It does something, and can be saved. */
    val complete: Boolean get() = edit.parts.isNotEmpty()

    val name: String get() = edit.name.trim().ifEmpty { called }

    /** The icon it has: the chosen one, or one that fits what it does and its name ("לנווט הביתה": a house). */
    val drawn: ShortcutIcon
        get() = edit.icon
            ?: edit.whole?.let { ShortcutIcon.byName(ready(it)?.icon) }
            ?: IconGuess.of(name)
            ?: ShortcutIcon.byName(does()?.let(PersonalActions::iconOf)?.takeIf { edit.whole != null })
            ?: ShortcutIcon.byName((edit.parts.firstOrNull() as? ActionPart.Step)?.step?.call)
            ?: ShortcutIcon.IDEAS

    /** What a tap on it does, or null while nothing was chosen. */
    fun does(): ActionDoes? = when {
        edit.parts.isEmpty() -> null
        edit.whole != null -> edit.whole
        else -> ActionDoes.RunPlan(PlanJson.encode(ActionPlans.of(steps(), edit.askFirst)))
    }

    /** Its steps, each with the words of its row. */
    internal fun steps(): List<Pair<PlanStep, String>> = edit.parts.mapIndexedNotNull { i, part ->
        (part as? ActionPart.Step)?.let { it.step to lines.getOrNull(i)?.piece?.text.orEmpty() }
    }

    fun action(): Action? = does()?.let { Action(id.orEmpty(), name, drawn.id, it) }
}

/** The app's own action that does the same as [does], also when that only turns its switch on or off. */
internal fun ready(does: ActionDoes): Action? = when (does) {
    is ActionDoes.Toggle -> ActionCatalog.all.firstOrNull {
        (it.does as? ActionDoes.Toggle)?.switch == does.switch
    }

    else -> ActionCatalog.all.firstOrNull { it.does == does }
}

class ActionEditViewModel(private val graph: AppGraph, id: String?) : ViewModel() {
    /** The saved places, for a step that goes to one of them. */
    @Volatile
    private var places: List<SavedPlace> = emptyList()
    private val pieces = AutomationPieces(graph.context) { places }
    private val draft = MutableStateFlow(
        ActionDraft(
            id = id,
            loaded = id == null,
            canPin = runCatching { ActionPlaces.canPin(graph.context) }.getOrDefault(false),
        ),
    )
    val state: StateFlow<ActionDraft> = draft.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** That it was saved, or why something cannot be. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** What a condition can be, as the automations offer it; null until it is read. */
    val tools: StateFlow<List<AutomationTool>?> = flow {
        emit(runCatching { graph.engine.automationTools() }.getOrDefault(emptyList()))
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    init {
        viewModelScope.launch {
            places = runCatching { graph.settings.places.first() }.getOrDefault(emptyList())
            if (id == null) {
                val full = runCatching { graph.tilesFull(null) }.getOrDefault(false)
                draft.update { it.copy(tilesFull = full) }
            } else {
                load(id)
            }
        }
    }

    private suspend fun load(id: String) {
        val action = graph.personalActions.get(id)
        if (action == null) {
            draft.value = ActionDraft(done = true)
            return
        }
        val pinned = ActionPlaces.isPinned(graph.context, id)
        val plan = (action.does as? ActionDoes.RunPlan)?.let { ActionPlans.parse(it.plan) }
        val said = plan?.let(ActionPlans::said).orEmpty()
        val edit = ActionEdit(
            parts = plan?.steps?.mapIndexed { i, step -> ActionPart.Step(step, said.getOrNull(i), graph.asks(step)) }
                ?: listOf(ActionPart.Whole(action.does)),
            askFirst = plan?.options?.confirm == ConfirmOption.ALWAYS,
            inQuick = id in graph.settings.quickActions.first(),
            inTile = graph.tileOf(id) != null,
            inShortcut = pinned,
            showWhen = graph.personalActions.showWhenOf(id),
        )
        val shown = draft.value.copy(tilesFull = graph.tilesFull(id), pinned = pinned, loaded = true).with(edit)
        // One that is called by what it does has no name of its own, and none to keep when that changes.
        val named = shown.with(shown.edit.copy(name = action.label.takeIf { it != shown.called }.orEmpty()))
        val chosen = ShortcutIcon.entries.firstOrNull { it.id == action.icon }
        val drawn = named.with(named.edit.copy(icon = chosen.takeIf { it != named.drawn }))
        draft.value = drawn.copy(kept = drawn.edit)
        refresh()
    }

    /** The page with [edit] on it, and what is said of that. */
    private fun ActionDraft.with(edit: ActionEdit): ActionDraft {
        val only = edit.parts.singleOrNull()
        // A switch alone is a switch, so that its tile shows whether it is on.
        val switch = (only as? ActionPart.Step)?.let { ActionPlans.switchOf(it.step) }
        val parts = if (switch == null) edit.parts else listOf(ActionPart.Whole(switch))
        return copy(
            edit = edit.copy(parts = parts),
            lines = parts.map { line(it) },
            called = parts.joinToString(", ") { nameOf(it) },
        )
    }

    private fun line(part: ActionPart): StepLine = when (part) {
        is ActionPart.Step -> {
            val piece = pieces.step(part.step, part.said)
            val asks = part.asks.takeIf { it.isNotEmpty() }?.joinToString(" ")
            StepLine(
                part.step.id,
                piece,
                detail = asks?.let { graph.context.getString(R.string.action_edit_asks, it) },
                missing = piece.missing(graph),
            )
        }

        is ActionPart.Whole -> {
            val own = ready(part.does)
            val icon = OzerIcons.byName(own?.icon ?: PersonalActions.iconOf(part.does))
            val say = own?.label.orEmpty()
            when (val does = part.does) {
                is ActionDoes.Say ->
                    StepLine(
                        WHOLE,
                        Piece(icon, "„${does.text}”"),
                        graph.context.getString(R.string.action_edit_request_detail),
                    )

                is ActionDoes.Type ->
                    StepLine(
                        WHOLE,
                        Piece(
                            icon,
                            say.ifEmpty {
                                "„${does.prefill}…”"
                            },
                        ),
                        graph.context.getString(R.string.action_edit_type),
                    )

                is ActionDoes.Listen -> StepLine(
                    WHOLE,
                    Piece(icon, say),
                    graph.context.getString(R.string.action_edit_listen),
                )

                is ActionDoes.OpenScreen -> StepLine(
                    WHOLE,
                    Piece(icon, say),
                    graph.context.getString(R.string.action_edit_screen),
                )

                is ActionDoes.Toggle, is ActionDoes.RunPlan -> StepLine(WHOLE, Piece(icon, say))
            }
        }
    }

    /** What an action that only does [part] is called: "פנס", "להדליק פנס", "תנווט לעבודה". */
    private fun nameOf(part: ActionPart): String = when (part) {
        is ActionPart.Step -> pieces.step(part.step, part.said).text

        is ActionPart.Whole -> when (val does = part.does) {
            is ActionDoes.Say -> ready(does)?.label ?: does.text

            is ActionDoes.Toggle if does.set != null ->
                pieces.step(ActionPlans.toggle(does.switch, !does.set!!, "").steps.first(), null).text

            else -> ready(does)?.label.orEmpty()
        }
    }

    /** Once other parts are there, what was removed before does not come back into them. */
    private fun change(change: (ActionEdit) -> ActionEdit) = draft.update { old ->
        val new = old.with(change(old.edit))
        if (new.edit.parts == old.edit.parts) new else new.copy(removed = null)
    }

    fun setName(name: String) = change { it.copy(name = name) }

    fun setIcon(icon: ShortcutIcon) = change { it.copy(icon = icon) }

    /** Whether something can be added after what is there; says why when what is there is a request of its own. */
    suspend fun canAdd(): Boolean {
        val whole = draft.value.edit.whole ?: return true
        if (graph.stepsOf(whole) != null) return true
        _messages.emit(graph.context.getString(R.string.action_edit_not_a_step))
        return false
    }

    /** "פעולות מוכנות": [action] of the app's own, at [index] or, when that is null, after the others. */
    suspend fun choose(index: Int?, action: Action) {
        if (alone(index)) {
            change { it.copy(parts = listOf(ActionPart.Whole(action.does))) }
        } else {
            graph.stepsOf(action.does)?.singleOrNull()?.let { (step, said) -> setStep(index, step, said) }
        }
    }

    /**
     * What is asked for in words ("תנווט לעבודה"). Alone it stays a request, and is understood each time it is asked;
     * among others it is a step, and false when it was not understood as one.
     */
    suspend fun setWords(index: Int?, text: String): Boolean {
        if (alone(index)) {
            change { it.copy(parts = listOf(ActionPart.Whole(ActionDoes.Say(text)))) }
            return true
        }
        val step = runCatching { graph.engine.step(text, open = true) }.getOrNull() ?: return false
        setStep(index, step.step, step.summary)
        return true
    }

    /** [index] is where the only part of the action is, or will be. */
    private fun alone(index: Int?): Boolean = draft.value.edit.parts.size.let { it == 0 || (it == 1 && index == 0) }

    /** Adds [step], said as [said], or puts it in the place of the one at [index]. */
    suspend fun setStep(index: Int?, step: PlanStep, said: String? = null) {
        val before = draft.value.edit.parts
        // What was there alone is the first step once another comes after it.
        val steps = if (alone(index)) {
            before.filterIsInstance<ActionPart.Step>()
        } else {
            before.flatMap { part ->
                when (part) {
                    is ActionPart.Step -> listOf(part)

                    is ActionPart.Whole ->
                        graph.stepsOf(part.does)?.map { (own, words) -> ActionPart.Step(own, words, graph.asks(own)) }
                            ?: return
                }
            }
        }
        val at = index?.takeIf { it in steps.indices }
        val id = at?.let { steps[it].step.id } ?: ("s" + ((steps.mapNotNull { it.step.number }.maxOrNull() ?: 0) + 1))
        val new = ActionPart.Step(step.copy(id = id), said, graph.asks(step))
        change {
            it.copy(
                parts = if (at ==
                    null
                ) {
                    steps + new
                } else {
                    steps.mapIndexed { i, old -> if (i == at) new else old }
                },
            )
        }
    }

    private val PlanStep.number: Int? get() = id.removePrefix("s").toIntOrNull()

    fun remove(index: Int) = draft.update { old ->
        val words = old.lines.getOrNull(index)?.piece?.text ?: return@update old
        old.with(old.edit.copy(parts = old.edit.parts.filterIndexed { i, _ -> i != index }))
            .copy(removed = RemovedStep(words, old.edit.parts))
    }

    /** "ביטול" of the last [remove]. */
    fun putBack() {
        val parts = draft.value.removed?.parts ?: return
        change { it.copy(parts = parts) }
    }

    fun forgetRemoved() = draft.update { it.copy(removed = null) }

    /** The steps by the [keys] of their rows, in the order they were dragged into. */
    fun move(keys: List<String>) = change { edit ->
        edit.copy(parts = edit.parts.sortedBy { keys.indexOf((it as? ActionPart.Step)?.step?.id.orEmpty()) })
    }

    /** For a switch: switch over (null), turn on (true) or turn off (false). */
    fun setSwitchMode(set: Boolean?) = change { edit ->
        val toggle = edit.whole as? ActionDoes.Toggle ?: return@change edit
        edit.copy(parts = listOf(ActionPart.Whole(toggle.copy(set = set))))
    }

    fun setAskFirst(ask: Boolean) = change { it.copy(askFirst = ask) }

    fun setInQuick(inQuick: Boolean) = change { it.copy(inQuick = inQuick) }

    fun setInTile(inTile: Boolean) = change { it.copy(inTile = inTile) }

    fun setInShortcut(inShortcut: Boolean) = change { it.copy(inShortcut = inShortcut) }

    fun setShowWhen(showWhen: ShowWhen) {
        change { it.copy(showWhen = showWhen) }
        refresh()
    }

    /** Looks again: another condition was chosen, or something was allowed or pinned meanwhile. */
    fun refresh() {
        viewModelScope.launch {
            val show = draft.value.edit.showWhen
            val piece = graph.pieceOf(show)
            draft.update { now ->
                val looked = now.with(now.edit).seen()
                if (looked.edit.showWhen != show) {
                    looked
                } else {
                    looked.copy(condition = piece, missing = piece?.missing(graph))
                }
            }
        }
    }

    /** With whether it has a shortcut: the launcher asks before it adds one, and may have been told not to. */
    private fun ActionDraft.seen(): ActionDraft {
        val own = id ?: return this
        val pinned = runCatching { ActionPlaces.isPinned(graph.context, own) }.getOrDefault(false)
        if (edit.inShortcut != kept.inShortcut) return copy(pinned = pinned)
        return copy(
            pinned = pinned,
            edit = edit.copy(inShortcut = pinned),
            kept = kept.copy(inShortcut = pinned),
        )
    }

    /** What the condition [call] says of itself, while its values are chosen. */
    suspend fun preview(call: PlanCall): CallPreview? = runCatching { graph.engine.preview(call) }.getOrNull()

    /** The step at [index] as an action of its own, for "ניסיון עכשיו". */
    fun stepToTry(index: Int): Action? {
        val now = draft.value
        val step = now.steps().getOrNull(index) ?: return null
        val plan = ActionPlans.of(listOf(step), askFirst = false)
        return Action("", step.second, now.drawn.id, ActionDoes.RunPlan(PlanJson.encode(plan)))
    }

    /** Saves it, or says why it cannot be. A new one is over then, and so is a saved one with [leave]. */
    fun save(leave: Boolean = false) {
        val d = draft.value
        val action = d.action() ?: return
        // Once it is done the page only fades out, and another tap would save it again.
        if (d.saving || d.done) return
        draft.update { it.copy(saving = true) }
        viewModelScope.launch {
            val problem = problem(d)
            if (problem != null) {
                draft.update { it.copy(saving = false) }
                _messages.emit(problem)
                return@launch
            }
            val id = graph.personalActions.save(action, d.edit.showWhen)
            // A condition asks for it to be suggested, also after "לא להציע".
            if (d.edit.showWhen != ShowWhen.Always) graph.settings.showSuggestion(id)
            val quick = graph.settings.quickActions.first()
            val updated = when {
                d.edit.inQuick && id !in quick -> quick + id
                !d.edit.inQuick -> quick - id
                else -> quick
            }
            if (updated != quick) graph.settings.setQuickActions(updated)
            place(action.copy(id = id), d)
            draft.update { it.copy(kept = d.edit, saving = false, done = d.id == null || leave) }
            if (!draft.value.done) _messages.emit(graph.context.getString(R.string.action_edit_saved))
        }
    }

    /** Why the steps of [draft] would not run, or null. */
    private suspend fun problem(draft: ActionDraft): String? {
        val steps = draft.steps().ifEmpty { return null }
        val plan = ActionPlans.of(steps, draft.edit.askFirst)
        return when (val checked = runCatching { graph.engine.check(plan, steps.map { it.second }) }.getOrNull()) {
            is AutomationCheck.Ok -> null
            is AutomationCheck.Failed -> checked.say
            null -> graph.context.getString(R.string.action_edit_failed)
        }
    }

    fun delete() {
        val id = draft.value.id ?: return
        viewModelScope.launch {
            graph.personalActions.delete(id)
            val quick = graph.settings.quickActions.first()
            if (id in quick) graph.settings.setQuickActions(quick - id)
            runCatching { graph.setTile(graph.context, id, on = false) }
            ActionPlaces.disable(graph.context, id)
            draft.update { it.copy(done = true) }
        }
    }

    /** Its tile and its shortcut, as [d] chose (U45). A new tile is offered to Quick Settings at once. */
    private suspend fun place(action: Action, d: ActionDraft) {
        runCatching {
            val before = graph.tileOf(action.id)
            val slot = graph.setTile(graph.context, action.id, on = d.edit.inTile && d.edit.canTile)
            if (slot != null && before == null) ActionPlaces.requestAdd(graph.context, slot, action)
        }
        when {
            d.pinned -> ActionPlaces.update(graph.context, action)
            d.edit.inShortcut -> ActionPlaces.pin(graph.context, action)
        }
    }

    private companion object {
        /** The key of the only row of an action that is not steps. */
        const val WHOLE = "whole"
    }
}
