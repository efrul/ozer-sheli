package io.github.efrul.ozersheli.ui.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.PersonalActions
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.suggest.SuggestionChoice
import io.github.efrul.ozersheli.data.suggest.SuggestionTiming
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.ui.automations.AutomationPieces
import io.github.efrul.ozersheli.ui.automations.Piece
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the screen of "מתאים לעכשיו" shows: what can be suggested, and when each action is. */
@Immutable
data class SuggestionsUiState(
    val rows: List<SuggestionRow> = emptyList(),
    /** What is not suggested at all, for "הצעה חדשה": the user's own actions first. */
    val more: List<Action> = emptyList(),
    /** What a condition can be, as the automations offer it; null until it is read. */
    val tools: List<AutomationTool>? = null,
    val loading: Boolean = true,
)

/** An action, and when it is suggested, in words. */
@Immutable
data class SuggestionRow(
    val choice: SuggestionChoice,
    /** The condition ("בין 19:00 ל-23:00"), or why the ranking puts it where it is now. */
    val detail: String = "",
    /** What the condition needs and was not allowed yet: without it, it never holds. */
    val missing: Access? = null,
) {
    val action: Action get() = choice.action
    val own: Boolean get() = action.id.startsWith(PersonalActions.PREFIX)
    val show: ShowWhen? get() = (choice.timing as? SuggestionTiming.Condition)?.show
}

/** Reads and saves when each action is suggested (docs/design/screens.md §1, "מתי להציע"). */
class SuggestionsViewModel(private val graph: AppGraph) : ViewModel() {
    private val tools = MutableStateFlow<List<AutomationTool>?>(null)

    /** Counts the times to look again at what was allowed. */
    private val looks = MutableStateFlow(0)

    val state: StateFlow<SuggestionsUiState> = combine(
        graph.suggestions.observeChoices(),
        graph.personalActions.actions,
        tools,
        looks,
    ) { choices, own, tools, _ ->
        val known = choices.map { it.action.id }.toSet()
        SuggestionsUiState(
            rows = choices.map { row(it) },
            more = (own + ActionCatalog.all).filter { it.id !in known },
            tools = tools,
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SuggestionsUiState())

    init {
        viewModelScope.launch {
            tools.value = runCatching { graph.engine.automationTools() }.getOrDefault(emptyList())
        }
    }

    /** Something may have been allowed since. */
    fun refresh() = looks.update { it + 1 }

    /**
     * When [action] is suggested from now on. A condition of the user's own action is its "מתי להציג", as in its editor.
     * What only a condition can suggest goes off the list without one; anything else is remembered as "לא להציע".
     * In the app's scope: "ביטול" can be tapped after the screen was left.
     */
    fun setTiming(action: Action, timing: SuggestionTiming, byHabits: Boolean) {
        graph.appScope.launch {
            val show = (timing as? SuggestionTiming.Condition)?.show
            if (timing == SuggestionTiming.Never && byHabits) {
                graph.settings.hideSuggestion(action.id)
                return@launch
            }
            if (action.id.startsWith(PersonalActions.PREFIX)) {
                graph.personalActions.save(action, show ?: ShowWhen.Always)
            } else {
                graph.settings.setSuggestionRule(action.id, show ?: ShowWhen.Always)
            }
            graph.settings.showSuggestion(action.id)
        }
    }

    /** What the condition [call] says of itself, while its values are chosen. */
    suspend fun preview(call: PlanCall): CallPreview? = runCatching { graph.engine.preview(call) }.getOrNull()

    private suspend fun row(choice: SuggestionChoice): SuggestionRow {
        val show = (choice.timing as? SuggestionTiming.Condition)?.show
        val piece = show?.let { graph.pieceOf(it) } ?: return SuggestionRow(choice, choice.hint)
        return SuggestionRow(choice, piece.text, piece.missing(graph))
    }
}

/**
 * [show] as a row says it ("בין 19:00 ל-23:00"): its icon, its words, as an automation's page has them, and what it needs.
 * Null when there is no condition.
 */
suspend fun AppGraph.pieceOf(show: ShowWhen): Piece? {
    if (show == ShowWhen.Always) return null
    val other = context.getString(R.string.when_other)
    val conditions = ActionPlans.conditions(show)?.conditions ?: return Piece(OzerIcons.Tune, other)
    val said = conditions.calls().associateWith { call -> runCatching { engine.describe(call) }.getOrNull().orEmpty() }
    val piece = AutomationPieces(context).condition(conditions) { said[it].orEmpty() }
    return if (piece.text.isBlank()) piece.copy(text = other) else piece
}

/** What [this] needs and was not allowed yet; without it a condition never holds. */
fun Piece.missing(graph: AppGraph): Access? = access.firstOrNull { !it.granted(graph.context, graph.capabilities) }

/** [this] as the call that the picker of conditions opens on, when it is a single one. */
internal fun ShowWhen?.call(): PlanCall? = this?.let(ActionPlans::conditions)?.conditions?.calls()?.singleOrNull()
