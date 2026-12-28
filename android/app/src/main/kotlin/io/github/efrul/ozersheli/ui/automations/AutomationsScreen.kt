package io.github.efrul.ozersheli.ui.automations

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupSplitRow
import io.github.efrul.ozersheli.designsystem.component.GroupSwitchRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowButton
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.isLargeFont
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.addressedString
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.AddBar
import io.github.efrul.ozersheli.ui.common.AddBarEvent
import io.github.efrul.ozersheli.ui.common.AddBarUi
import io.github.efrul.ozersheli.ui.common.MenuItem
import io.github.efrul.ozersheli.ui.common.OzerMenu
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.Panel

/** What the automations screen can do; the host navigates and saves. */
@Immutable
data class AutomationsActions(
    val onOpen: (AutomationCard) -> Unit = {},
    val onToggle: (AutomationCard, Boolean) -> Unit = { _, _ -> },
    val onPause: (Boolean) -> Unit = {},
    val onListen: (Boolean) -> Unit = {},
    /** The page of a new automation, empty. */
    val onNew: () -> Unit = {},
    /** The page of a new command, empty. */
    val onNewCommand: () -> Unit = {},
    /** A ready idea (U44): the page, filled with its sentence. */
    val onIdea: (String) -> Unit = {},
    val onMessageShown: () -> Unit = {},
    val onBack: () -> Unit = {},
)

/** What the screen shows besides the automations: the log, background listening, and a message to say once. */
@Immutable
data class AutomationsExtras(
    val history: List<RunDay> = emptyList(),
    /** Listening to the phone while the app is closed, and whether being the system's assistant does it anyway. */
    val listening: Boolean = false,
    val assistant: Boolean = false,
    val message: String? = null,
)

/**
 * Ready ideas (U44, docs/design/screens.md §7): each is a [sentence] the assistant understands as an automation, and
 * fills the page. `core.automation`'s tests.yaml has each of them, so `ozer test` checks them. An idea whose [trigger]
 * is in use already is not offered.
 */
internal enum class AutomationIdea(
    @param:StringRes val fires: Int,
    @param:StringRes val does: Int,
    @param:StringRes val sentence: Int,
    @param:DrawableRes val icon: Int,
    val trigger: String,
) {
    GOOD_NIGHT(
        R.string.automation_idea_said_when,
        R.string.automation_idea_said_do,
        R.string.automation_idea_said,
        OzerIcons.Voice,
        SaidCommands.TOOL,
    ),
    HOME(
        R.string.automation_idea_home_when,
        R.string.automation_idea_home_do,
        R.string.automation_idea_home,
        OzerIcons.Home,
        "trigger.place.arrive",
    ),
    NIGHT(
        R.string.automation_idea_night_when,
        R.string.automation_idea_night_do,
        R.string.automation_idea_night,
        OzerIcons.Moon,
        "trigger.time.at",
    ),
    SHABBAT_REST(
        R.string.automation_idea_rest_when,
        R.string.automation_idea_rest_do,
        R.string.automation_idea_rest,
        OzerIcons.Candle,
        "trigger.zmanim",
    ),
    SHABBAT(
        R.string.automation_idea_shabbat_when,
        R.string.automation_idea_shabbat_do,
        R.string.automation_idea_shabbat,
        OzerIcons.Candle,
        "trigger.zmanim",
    ),
    CAR(
        R.string.automation_idea_car_when,
        R.string.automation_idea_car_do,
        R.string.automation_idea_car,
        OzerIcons.Car,
        "trigger.car",
    ),
    HEADPHONES(
        R.string.automation_idea_headphones_when,
        R.string.automation_idea_headphones_do,
        R.string.automation_idea_headphones,
        OzerIcons.Headphones,
        "trigger.headphones",
    ),
    BATTERY(
        R.string.automation_idea_battery_when,
        R.string.automation_idea_battery_do,
        R.string.automation_idea_battery,
        OzerIcons.Battery,
        "trigger.battery.below",
    ),
}

/**
 * The automations (docs/design/screens.md §7): a row for each one, with what it does, when it runs next or what it
 * lacks, and its switch; over them the user's own commands, which run when they are said, and under them ready ideas.
 * The bar at the bottom takes a new one in words, and its "+" asks which of the two to put together. The top bar opens
 * what ran lately and the menu that pauses the automations.
 */
@Composable
fun AutomationsScreen(
    state: AutomationsUiState,
    actions: AutomationsActions,
    add: AddBarUi,
    onAddEvent: (AddBarEvent) -> Unit,
    modifier: Modifier = Modifier,
    extras: AutomationsExtras = AutomationsExtras(),
    level: () -> Float = { 0f },
) {
    var open by rememberSaveable { mutableStateOf<ListPanel?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val error = add.error?.let { addressedString(it) }
    LaunchedEffect(error) {
        if (error != null) {
            snackbar.showSnackbar(error)
            onAddEvent(AddBarEvent.ErrorShown)
        }
    }
    LaunchedEffect(extras.message) {
        if (extras.message != null) {
            snackbar.showSnackbar(extras.message)
            actions.onMessageShown()
        }
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            OzerTopBar(title = stringResource(R.string.automations_title), onBack = actions.onBack) {
                if (state.cards.isNotEmpty() || state.commands.isNotEmpty() || extras.history.isNotEmpty()) {
                    val history = stringResource(R.string.automations_history)
                    ActionIcon(OzerIcons.History, history, onClick = { open = ListPanel.HISTORY })
                }
                ListMenu(state, actions, onListening = { open = ListPanel.LISTENING })
            }
        },
        bottomBar = {
            AddBar(
                add = add,
                placeholder = stringResource(R.string.automations_add),
                plusLabel = stringResource(R.string.automations_step_by_step),
                onEvent = onAddEvent,
                level = level,
                onPlus = { open = ListPanel.NEW },
            )
        },
        snackbarHost = { OzerSnackbarHost(snackbar) },
    ) { padding ->
        if (!state.loading) AutomationList(state, actions, Modifier.padding(padding))
    }
    when (open) {
        ListPanel.HISTORY -> HistoryPanel(extras.history, onDismiss = { open = null })
        ListPanel.LISTENING -> ListeningPanel(extras, actions.onListen, onDismiss = { open = null })
        ListPanel.NEW -> NewPanel(actions, onDismiss = { open = null })
        null -> Unit
    }
}

private enum class ListPanel { HISTORY, LISTENING, NEW }

@Composable
private fun AutomationList(state: AutomationsUiState, actions: AutomationsActions, modifier: Modifier = Modifier) {
    val ideas = AutomationIdea.entries.filter { it.trigger !in state.triggers }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)) {
        if (state.paused) {
            item("paused") {
                PausedRow(commands = state.commands.isNotEmpty(), onContinue = { actions.onPause(false) })
            }
        }
        if (state.commands.isNotEmpty()) {
            item("commands-title") { GroupTitle(stringResource(R.string.automations_commands)) }
            item("commands") {
                RowGroup { state.commands.forEach { card -> CardRow(card, actions) } }
            }
        }
        if (state.cards.isEmpty() && state.commands.isEmpty()) {
            item("lead") {
                Text(
                    stringResource(R.string.automations_lead),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp, vertical = 4.dp),
                )
            }
        }
        if (state.cards.isNotEmpty()) {
            if (state.commands.isNotEmpty()) {
                item("automations-title") { GroupTitle(stringResource(R.string.automations_title)) }
            }
            item("automations") {
                RowGroup(Modifier.alpha(if (state.paused) PAUSED_ALPHA else 1f)) {
                    state.cards.forEach { card -> CardRow(card, actions) }
                }
            }
        }
        if (ideas.isNotEmpty()) {
            item("ideas-title") { GroupTitle(stringResource(R.string.automation_ideas)) }
            item("ideas") {
                RowGroup {
                    ideas.forEach { idea ->
                        val sentence = stringResource(idea.sentence)
                        GroupRow(
                            title = stringResource(idea.fires),
                            detail = stringResource(idea.does),
                            icon = idea.icon,
                            trailingIcon = OzerIcons.Add,
                            onClick = { actions.onIdea(sentence) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CardRow(card: AutomationCard, actions: AutomationsActions) {
    GroupSplitRow(
        title = card.title,
        checked = card.enabled,
        label = card.title,
        onClick = { actions.onOpen(card) },
        onChange = { actions.onToggle(card, it) },
        icon = card.icon,
        tone = if (card.next && card.missing == null) RowTone.HIGHLIGHT else RowTone.PLAIN,
    ) {
        val quiet = if (card.next && card.missing == null) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
        // The page has all of it: a row says what it does, and what is worth knowing now.
        val does = card.thenText.ifEmpty { card.whenText.orEmpty() }
        if (does.isNotEmpty()) Text(does, style = rowDetailStyle, color = quiet)
        if (card.missing != null) {
            Text(
                stringResource(R.string.access_missing, stringResource(card.missing.label)),
                style = rowDetailStyle,
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            Text(card.status, style = rowDetailStyle, color = quiet)
        }
    }
}

/** The automations are paused: none runs until "המשך". [commands] go on, when there are any. */
@Composable
private fun PausedRow(commands: Boolean, onContinue: () -> Unit) {
    RowGroup(Modifier.padding(bottom = 10.dp)) {
        GroupRow(
            title = stringResource(R.string.automations_paused_all),
            detail = stringResource(
                if (commands) R.string.automations_paused_but_commands else R.string.automations_paused_all_body,
            ),
            // With a large font the words take the icon's room, so that none is broken in the middle.
            icon = OzerIcons.Pause.takeUnless { isLargeFont },
            tone = RowTone.HIGHLIGHT,
            strong = true,
            trailing = { RowButton(stringResource(R.string.automations_continue), RowTone.HIGHLIGHT) },
            onClick = onContinue,
        )
    }
}

@Composable
private fun ListMenu(state: AutomationsUiState, actions: AutomationsActions, onListening: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        ActionIcon(OzerIcons.More, stringResource(R.string.automations_more), { menu = true })
        OzerMenu(open = menu, onDismiss = { menu = false }) {
            MenuItem(
                text = stringResource(if (state.paused) R.string.automations_continue else R.string.automations_pause),
                icon = if (state.paused) OzerIcons.Run else OzerIcons.Pause,
            ) {
                menu = false
                actions.onPause(!state.paused)
            }
            MenuItem(stringResource(R.string.automations_listening), OzerIcons.Listening) {
                menu = false
                onListening()
            }
        }
    }
}

/** What "+" puts together: a command, which is said, or an automation, which comes by itself. */
@Composable
private fun NewPanel(actions: AutomationsActions, onDismiss: () -> Unit) {
    Panel(onDismiss = onDismiss, title = stringResource(R.string.automations_new), full = true) {
        RowGroup {
            GroupRow(
                title = stringResource(R.string.create_command),
                detail = stringResource(R.string.automations_new_command),
                icon = OzerIcons.Voice,
                onClick = {
                    onDismiss()
                    actions.onNewCommand()
                },
            )
            GroupRow(
                title = stringResource(R.string.create_automation),
                detail = stringResource(R.string.automations_new_automation),
                icon = OzerIcons.Bolt,
                onClick = {
                    onDismiss()
                    actions.onNew()
                },
            )
        }
    }
}

/** Listening to the phone while the app is closed (docs/platform/automation.md §4), when it is not the assistant. */
@Composable
private fun ListeningPanel(extras: AutomationsExtras, onListen: (Boolean) -> Unit, onDismiss: () -> Unit) {
    Panel(onDismiss = onDismiss, title = stringResource(R.string.automations_listening), full = true) {
        RowGroup {
            GroupSwitchRow(
                title = stringResource(R.string.settings_listen),
                detail = stringResource(R.string.settings_listen_body),
                checked = extras.listening,
                onChange = onListen,
            )
        }
        if (extras.assistant) {
            Text(
                stringResource(R.string.settings_listen_assistant),
                style = rowDetailStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
                    .padding(top = 10.dp),
            )
        }
    }
}

/** What ran lately, by day: which automation, what it said, and when. */
@Composable
private fun HistoryPanel(days: List<RunDay>, onDismiss: () -> Unit) {
    Panel(onDismiss = onDismiss, title = stringResource(R.string.automations_history), full = true) {
        if (days.isEmpty()) {
            Text(
                stringResource(R.string.automations_history_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp),
            )
        }
        days.forEach { day ->
            GroupTitle(day.title)
            RowGroup { day.runs.forEach { run -> RunItem(run) } }
        }
    }
}

/**
 * A run of an automation: how it ended in its icon, and what was done, or why nothing was. In the log of all of them
 * its title is the automation and the hour is at its end; on an automation's own page the title is when it was.
 */
@Composable
internal fun RunItem(run: RunRow) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(outcomeLabel(run.outcome))
    GroupRow(
        title = run.automation ?: run.time,
        detail = if (run.tone == RunTone.RAN &&
            run.said != null
        ) {
            run.said
        } else {
            listOfNotNull(label, run.said).joinToString(". ")
        },
        leading = {
            Box(Modifier.padding(horizontal = 8.dp)) {
                Icon(
                    painterResource(
                        when (run.tone) {
                            RunTone.RAN, RunTone.MANUAL -> OzerIcons.CheckCircle
                            RunTone.FAILED -> OzerIcons.Report
                            RunTone.SKIPPED -> OzerIcons.Info
                        },
                    ),
                    contentDescription = null,
                    tint = when (run.tone) {
                        RunTone.RAN, RunTone.MANUAL -> colors.primary
                        RunTone.FAILED -> colors.error
                        RunTone.SKIPPED -> colors.onSurfaceVariant
                    },
                )
            }
        },
        value = run.hour.takeIf { run.automation != null },
    )
}

/** An outcome key of the run history in words. */
@StringRes
internal fun outcomeLabel(outcome: String): Int = when (outcome) {
    "ran" -> R.string.automation_outcome_ran
    "asked" -> R.string.automation_outcome_asked
    "failed" -> R.string.automation_outcome_failed
    "conditions_not_met" -> R.string.automation_outcome_conditions_not_met
    "conditions_failed" -> R.string.automation_outcome_conditions_failed
    "paused" -> R.string.automation_outcome_paused
    "disabled" -> R.string.automation_outcome_disabled
    "cooldown" -> R.string.automation_outcome_cooldown
    "done" -> R.string.automation_outcome_done
    "manual" -> R.string.automation_outcome_manual
    "manual_failed" -> R.string.automation_outcome_manual_failed
    "restored" -> R.string.automation_outcome_restored
    "restore_failed" -> R.string.automation_outcome_restore_failed
    else -> R.string.automation_outcome_ran
}

private const val PAUSED_ALPHA = 0.5f
