package io.github.efrul.ozersheli.ui.actions

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.actions.tryAction
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.PersonalActions
import io.github.efrul.ozersheli.data.action.ShowWhen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
    val inQuick: Boolean = true,
    /** "מתי להציג": when it goes up to "מתאים לעכשיו". */
    val showWhen: ShowWhen = ShowWhen.Always,
    val loaded: Boolean = false,
    /** What [ActionEditViewModel.tryIt] said ("הדלקתי את הפנס."), shown for a moment. */
    val tried: String? = null,
    /** Saved or deleted: the screen closes. */
    val done: Boolean = false,
) {
    /** It can be saved: it does something and has a name. A request needs its words. */
    val canSave: Boolean
        get() = name.isNotBlank() && does != null && (does !is ActionDoes.Say || does.text.isNotBlank())

    fun action(): Action? = does?.let {
        Action(id.orEmpty(), name.trim(), from?.icon ?: PersonalActions.iconOf(it), it)
    }
}

class ActionEditViewModel(private val graph: AppGraph, id: String?, said: String? = null) : ViewModel() {
    private val draft = MutableStateFlow(ActionDraft(id = id, loaded = id == null).withSaid(said))
    val state: StateFlow<ActionDraft> = draft.asStateFlow()

    /** A new action from "כשאני אומר [said]" (U57): its name, and the rest as a request in words. */
    private fun ActionDraft.withSaid(said: String?): ActionDraft {
        if (id != null || said == null) return this
        val (name, request) = NamedRequest.split(NamedRequest.recover(graph.lastRequestText, said))
        return copy(name = name, does = ActionDoes.Say(request))
    }

    init {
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
                        showWhen = graph.personalActions.showWhenOf(id),
                        loaded = true,
                    )
                }
            }
        }
    }

    fun setName(name: String) = draft.update { it.copy(name = name) }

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

    fun setShowWhen(showWhen: ShowWhen) = draft.update { it.copy(showWhen = showWhen) }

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
            val quick = graph.settings.quickActions.first()
            val updated = when {
                d.inQuick && id !in quick -> quick + id
                !d.inQuick -> quick - id
                else -> quick
            }
            if (updated != quick) graph.settings.setQuickActions(updated)
            draft.update { it.copy(done = true) }
        }
    }

    fun delete() {
        val id = draft.value.id ?: return
        viewModelScope.launch {
            graph.personalActions.delete(id)
            val quick = graph.settings.quickActions.first()
            if (id in quick) graph.settings.setQuickActions(quick - id)
            draft.update { it.copy(done = true) }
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
