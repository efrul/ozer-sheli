package io.github.efrul.ozersheli.ui.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.suggest.SuggestionTiming
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.PickTile
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.TileGrid
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.ui.automations.IfPanel
import io.github.efrul.ozersheli.ui.automations.PlacePicks
import io.github.efrul.ozersheli.ui.automations.Preview
import io.github.efrul.ozersheli.ui.common.AccessRow
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.Panel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

@Immutable
class SuggestionsActions(
    /** An action, when to suggest it, and whether the ranking knows it ([SuggestionRow.choice]). */
    val onTiming: (Action, SuggestionTiming, Boolean) -> Unit = { _, _, _ -> },
    val onNewAction: () -> Unit = {},
    val onEditAction: (String) -> Unit = {},
    val onGrant: (Access) -> Unit = {},
    val preview: Preview = { null },
    /** The saved places, for a condition of being at one. */
    val places: suspend () -> List<SavedPlace> = { emptyList() },
    val onBack: () -> Unit = {},
)

/**
 * "מתאים לעכשיו" (docs/design/screens.md §1): what can be suggested, by when it is: while a condition of the user's
 * holds, by habits and what happens on the phone, or never. A tap on an action chooses when, and "הצעה חדשה" suggests
 * any other action of the app, or one of the user's own, by a condition.
 */
@Composable
fun SuggestionsScreen(state: SuggestionsUiState, actions: SuggestionsActions, modifier: Modifier = Modifier) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    // The action a condition is being chosen for, and the one it has.
    var ruling by remember { mutableStateOf<Pair<Action, ShowWhen?>?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current

    fun set(row: SuggestionRow, timing: SuggestionTiming) {
        actions.onTiming(row.action, timing, row.choice.byHabits)
        // Without its condition it leaves the list, so that is said, with a way back.
        if (timing != SuggestionTiming.Never || row.choice.byHabits) return
        scope.launch {
            val result = snackbar.showSnackbar(
                message = resources.getString(R.string.suggestions_removed, row.action.label),
                actionLabel = resources.getString(R.string.action_undo),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) actions.onTiming(row.action, row.choice.timing, false)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.home_suggested), onBack = actions.onBack) },
        snackbarHost = { OzerSnackbarHost(snackbar) },
    ) { padding ->
        if (state.loading) {
            LoadingPage(Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp),
        ) {
            item("new") {
                RowGroup {
                    GroupRow(
                        title = stringResource(R.string.suggestions_new),
                        detail = stringResource(R.string.suggestions_new_body),
                        plainIcon = OzerIcons.Add,
                        tone = RowTone.ACTION,
                        onClick = { adding = true },
                    )
                }
            }
            val groups = listOf(
                R.string.suggestions_condition to state.rows.filter { it.show != null },
                R.string.suggestions_habits to state.rows.filter { it.choice.timing == SuggestionTiming.Habits },
                R.string.suggest_hide to state.rows.filter { it.choice.timing == SuggestionTiming.Never },
            )
            groups.filter { (_, rows) -> rows.isNotEmpty() }.forEach { (title, rows) ->
                item(title) {
                    GroupTitle(stringResource(title))
                    RowGroup {
                        rows.forEach { row -> SuggestionLine(row, actions.onGrant) { chosen = row.action.id } }
                    }
                }
            }
        }
    }

    state.rows.firstOrNull { it.action.id == chosen }?.let { row ->
        TimingPanel(
            row = row,
            onHabits = {
                chosen = null
                set(row, SuggestionTiming.Habits)
            },
            onCondition = {
                chosen = null
                ruling = row.action to row.show
            },
            onNever = {
                chosen = null
                set(row, SuggestionTiming.Never)
            },
            onEdit = {
                chosen = null
                actions.onEditAction(row.action.id)
            },
            onDismiss = { chosen = null },
        )
    }
    if (adding) {
        NewSuggestionPanel(
            more = state.more,
            onPick = { action ->
                adding = false
                ruling = action to null
            },
            onNewAction = {
                adding = false
                actions.onNewAction()
            },
            onDismiss = { adding = false },
        )
    }
    ruling?.let { (action, show) ->
        val byHabits = state.rows.firstOrNull { it.action.id == action.id }?.choice?.byHabits == true
        val places by produceState(emptyList<SavedPlace>(), actions.places) { value = actions.places() }
        IfPanel(
            tools = state.tools,
            current = show.call(),
            preview = actions.preview,
            onPick = { call ->
                ruling = null
                val picked = ShowWhen.of(call.call, JsonObject(call.args))
                actions.onTiming(action, SuggestionTiming.Condition(picked), byHabits)
            },
            onDismiss = { ruling = null },
            title = stringResource(R.string.suggestions_pick_condition, action.label),
            places = PlacePicks(places),
        )
    }
}

/** An action, when it is suggested, and under it what its condition is missing. */
@Composable
private fun SuggestionLine(row: SuggestionRow, onGrant: (Access) -> Unit, onClick: () -> Unit) {
    val quick = if (row.choice.pinned) stringResource(R.string.suggestions_in_quick) else null
    val said = row.detail.takeIf { it.isNotEmpty() }
    GroupRow(
        title = row.action.label,
        // A condition the user set is always said: outside the home screen it also suggests what is in "גישה מהירה".
        detail = if (row.show != null) listOfNotNull(said, quick).joinToString(" · ") else quick ?: said,
        icon = OzerIcons.byName(row.action.icon),
        faded = row.choice.timing == SuggestionTiming.Never,
        onClick = onClick,
    )
    if (row.missing != null) AccessRow(row.missing, granted = false, onGrant = onGrant)
}

/** "מתי להציע": by habits, for what the ranking knows; while a condition holds; or never. */
@Composable
private fun TimingPanel(
    row: SuggestionRow,
    onHabits: () -> Unit,
    onCondition: () -> Unit,
    onNever: () -> Unit,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val timing = row.choice.timing
    val quick = if (row.choice.pinned) stringResource(R.string.suggestions_in_quick_body) else null
    Panel(onDismiss = onDismiss, full = true, title = row.action.label, detail = quick) {
        RowGroup {
            if (row.choice.byHabits) {
                TimingRow(
                    title = stringResource(R.string.suggestions_habits),
                    detail = stringResource(R.string.suggestions_habits_body),
                    icon = OzerIcons.Sparkle,
                    selected = timing == SuggestionTiming.Habits,
                    onClick = onHabits,
                )
            }
            TimingRow(
                title = stringResource(R.string.suggestions_condition),
                detail = if (row.show != null) row.detail else stringResource(R.string.suggestions_condition_body),
                icon = OzerIcons.Tune,
                selected = row.show != null,
                onClick = onCondition,
            )
            TimingRow(
                title = stringResource(R.string.suggest_hide),
                detail = null,
                icon = OzerIcons.Hide,
                selected = timing == SuggestionTiming.Never,
                onClick = onNever,
            )
        }
        if (row.own) {
            Spacer(Modifier.height(12.dp))
            RowGroup {
                GroupRow(
                    title = stringResource(R.string.suggestions_edit_action),
                    plainIcon = OzerIcons.Edit,
                    tone = RowTone.ACTION,
                    onClick = onEdit,
                )
            }
        }
    }
}

@Composable
private fun TimingRow(title: String, detail: String?, icon: Int, selected: Boolean, onClick: () -> Unit) {
    GroupRow(
        title = title,
        detail = detail,
        plainIcon = icon,
        tone = if (selected) RowTone.HIGHLIGHT else RowTone.PLAIN,
        trailingIcon = OzerIcons.Check.takeIf { selected },
        onClick = onClick,
    )
}

/** "הצעה חדשה": what to suggest; when comes next. */
@Composable
private fun NewSuggestionPanel(
    more: List<Action>,
    onPick: (Action) -> Unit,
    onNewAction: () -> Unit,
    onDismiss: () -> Unit,
) {
    Panel(
        onDismiss = onDismiss,
        full = true,
        title = stringResource(R.string.suggestions_new),
        detail = stringResource(R.string.suggestions_new_hint),
    ) {
        RowGroup {
            GroupRow(
                title = stringResource(R.string.home_quick_new_action),
                plainIcon = OzerIcons.Add,
                tone = RowTone.ACTION,
                onClick = onNewAction,
            )
        }
        Spacer(Modifier.height(8.dp))
        TileGrid(
            tiles = more.map { action -> PickTile(OzerIcons.byName(action.icon), action.label) { onPick(action) } },
            modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
        )
    }
}
