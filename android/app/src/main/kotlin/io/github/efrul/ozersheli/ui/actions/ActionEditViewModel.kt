package io.github.efrul.ozersheli.ui.actions

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.actions.ActionPlaces
import io.github.efrul.ozersheli.actions.ActionPlaces.setTile
import io.github.efrul.ozersheli.actions.ActionPlaces.tileOf
import io.github.efrul.ozersheli.actions.ActionPlaces.tilesFull
import io.github.efrul.ozersheli.actions.tryAction
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.PersonalActions
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.surfaces.IconGuess
import io.github.efrul.ozersheli.ui.automations.Piece
import io.github.efrul.ozersheli.ui.home.missing
import io.github.efrul.ozersheli.ui.home.pieceOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A personal action being edited (U17, docs/design/screens.md §17): what it does, its name, and whether it is in
 * "גישה מהירה". [id] is null for a new one.
 */
@Immutable
data class ActionDraft(
    val id: String? = null,
    val name: String = "",
    val does: ActionDoes? = null,
    /** The app's action it was made from, for its icon and its name on the card ("פנס"). */
    val from: Action? = null,
    /** The icon that was chosen for it; null while it has the one that fits it ([drawn]). */
    val icon: ShortcutIcon? = null,
    val inQuick: Boolean = true,
    /** On one of the personal tiles in Quick Settings (U45). */
    val inTile: Boolean = false,
    /** Every tile has another action, so this one cannot have one. */
    val tilesFull: Boolean = false,
    /** A shortcut on the home screen: asked for on saving, when it has none yet. */
    val inShortcut: Boolean = false,
    /** It already has a shortcut, so saving only renames it. */
    val pinned: Boolean = false,
    /** The launcher takes shortcuts. */
    val canPin: Boolean = false,
    /** "מתי להציע": when it goes up to "מתאים לעכשיו". */
    val showWhen: ShowWhen = ShowWhen.Always,
    /** [showWhen] as its row says it, and what it needs and was not allowed yet. */
    val condition: Piece? = null,
    val missing: Access? = null,
    val loaded: Boolean = false,
    /** What [ActionEditViewModel.tryIt] said ("הדלקתי את הפנס."), shown for a moment. */
    val tried: String? = null,
    /** Saved or deleted: the screen closes. */
    val done: Boolean = false,
) {
    /** It can be saved: it does something and has a name. A request needs its words. */
    val canSave: Boolean
        get() = name.isNotBlank() && does != null && (does !is ActionDoes.Say || does.text.isNotBlank())

    /** A screen does not open from a tile. */
    val canTile: Boolean get() = does !is ActionDoes.OpenScreen

    /** The icon it has: the chosen one, or one that fits what it does and its name ("לנווט הביתה": a house). */
    val drawn: ShortcutIcon
        get() = icon
            ?: ShortcutIcon.byName(from?.icon)
            ?: IconGuess.of(name)
            ?: ShortcutIcon.byName(does?.let(PersonalActions::iconOf))
            ?: ShortcutIcon.IDEAS

    fun action(): Action? = does?.let { Action(id.orEmpty(), name.trim(), drawn.id, it) }
}

class ActionEditViewModel(private val graph: AppGraph, id: String?, said: String? = null) : ViewModel() {
    private val draft = MutableStateFlow(
        ActionDraft(
            id = id,
            loaded = id == null,
            canPin = runCatching {
                ActionPlaces.canPin(graph.context)
            }.getOrDefault(false),
        ).withSaid(said),
    )
    val state: StateFlow<ActionDraft> = draft.asStateFlow()

    /** What a condition can be, as the automations offer it; null until it is read. */
    val tools: StateFlow<List<AutomationTool>?> = flow {
        emit(runCatching { graph.engine.automationTools() }.getOrDefault(emptyList()))
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    /** A new action from "כשאני אומר [said]" (U57): its name, and the rest as a request in words. */
    private fun ActionDraft.withSaid(said: String?): ActionDraft {
        if (id != null || said == null) return this
        val (name, request) = NamedRequest.split(NamedRequest.recover(graph.lastRequestText, said))
        return copy(name = name, does = ActionDoes.Say(request))
    }

    /** With the icon it was saved with, when that is a choice and not what fits it anyway. */
    private fun ActionDraft.withIcon(saved: String): ActionDraft {
        val chosen = ShortcutIcon.entries.firstOrNull { it.id == saved }
        return if (chosen == null || chosen == drawn) this else copy(icon = chosen)
    }

    init {
        if (id == null) {
            viewModelScope.launch {
                val full = runCatching { graph.tilesFull(null) }.getOrDefault(false)
                draft.update { it.copy(tilesFull = full) }
            }
        }
        if (id != null) {
            viewModelScope.launch {
                val action = graph.personalActions.get(id)
                val quick = graph.settings.quickActions.first()
                draft.value = if (action == null) {
                    ActionDraft(done = true)
                } else {
                    ActionDraft(
                        id = id,
                        name = action.label,
                        does = action.does,
                        from = fromCatalog(action.does),
                        inQuick = id in quick,
                        inTile = graph.tileOf(id) != null,
                        tilesFull = graph.tilesFull(id),
                        inShortcut = ActionPlaces.isPinned(graph.context, id),
                        pinned = ActionPlaces.isPinned(graph.context, id),
                        canPin = draft.value.canPin,
                        showWhen = graph.personalActions.showWhenOf(id),
                        loaded = true,
                    ).withIcon(action.icon)
                }
                refresh()
            }
        }
    }

    fun setName(name: String) = draft.update { it.copy(name = name) }

    fun setIcon(icon: ShortcutIcon) = draft.update { it.copy(icon = icon) }

    /** "מה יקרה": an action of the app, whose name becomes the action's while the user has not named it. */
    fun choose(action: Action) = draft.update {
        it.copy(does = action.does, from = action, name = it.name.ifBlank { action.label })
    }

    /** "בקשה במילים": what to ask the assistant ("תנווט לעבודה"). */
    fun setRequest(text: String) = draft.update { it.copy(does = ActionDoes.Say(text), from = null) }

    /** For a switch: switch over (null), turn on (true) or turn off (false). */
    fun setSwitchMode(set: Boolean?) = draft.update { d ->
        val toggle = d.does as? ActionDoes.Toggle ?: return@update d
        d.copy(does = toggle.copy(set = set))
    }

    fun setInQuick(inQuick: Boolean) = draft.update { it.copy(inQuick = inQuick) }

    fun setShowWhen(showWhen: ShowWhen) {
        draft.update { it.copy(showWhen = showWhen) }
        refresh()
    }

    /** Says the condition again: another was chosen, or something may have been allowed since. */
    fun refresh() {
        viewModelScope.launch {
            val show = draft.value.showWhen
            val piece = graph.pieceOf(show)
            draft.update {
                if (it.showWhen ==
                    show
                ) {
                    it.copy(condition = piece, missing = piece?.missing(graph))
                } else {
                    it
                }
            }
        }
    }

    /** What the condition [call] says of itself, while its values are chosen. */
    suspend fun preview(call: PlanCall): CallPreview? = runCatching { graph.engine.preview(call) }.getOrNull()

    fun setInTile(inTile: Boolean) = draft.update { it.copy(inTile = inTile) }

    fun setInShortcut(inShortcut: Boolean) = draft.update { it.copy(inShortcut = inShortcut) }

    /** "ניסיון": runs it without saving, and says what happened. */
    fun tryIt() {
        val action = draft.value.action() ?: return
        viewModelScope.launch {
            val said = runCatching { graph.tryAction(action) }.getOrNull()
            draft.update { it.copy(tried = said) }
        }
    }

    fun clearTried() = draft.update { it.copy(tried = null) }

    fun save() {
        val d = draft.value
        val action = d.action()?.takeIf { d.canSave } ?: return
        viewModelScope.launch {
            val id = graph.personalActions.save(action, d.showWhen)
            // A condition asks for it to be suggested, also after "לא להציע".
            if (d.showWhen != ShowWhen.Always) graph.settings.showSuggestion(id)
            val quick = graph.settings.quickActions.first()
            val updated = when {
                d.inQuick && id !in quick -> quick + id
                !d.inQuick -> quick - id
                else -> quick
            }
            if (updated != quick) graph.settings.setQuickActions(updated)
            place(action.copy(id = id), d)
            draft.update { it.copy(done = true) }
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
            val slot = graph.setTile(graph.context, action.id, on = d.inTile && d.canTile)
            if (slot != null && before == null) ActionPlaces.requestAdd(graph.context, slot, action)
        }
        when {
            d.pinned -> ActionPlaces.update(graph.context, action)
            d.inShortcut -> ActionPlaces.pin(graph.context, action)
        }
    }

    private fun fromCatalog(does: ActionDoes): Action? = when (does) {
        is ActionDoes.Toggle -> ActionCatalog.all.firstOrNull {
            (it.does as? ActionDoes.Toggle)?.switch == does.switch
        }

        is ActionDoes.Say -> null

        else -> ActionCatalog.all.firstOrNull { it.does == does }
    }
}
