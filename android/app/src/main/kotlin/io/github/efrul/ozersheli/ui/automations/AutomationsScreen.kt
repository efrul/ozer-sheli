@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.automations

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.NoticeCard
import io.github.efrul.ozersheli.ui.common.OzerTopBar

/** What the automations screen can do; the host navigates and starts a new automation in the command bar. */
data class AutomationsActions(
    val onOpen: (AutomationCard) -> Unit = {},
    val onToggle: (AutomationCard, Boolean) -> Unit = { _, _ -> },
    val onPause: (Boolean) -> Unit = {},
    val onRuns: () -> Unit = {},
    val onNew: () -> Unit = {},
    /** A ready idea (U44): the editor, filled with its sentence. */
    val onIdea: (String) -> Unit = {},
    val onBack: () -> Unit = {},
)

/**
 * Ready ideas by situation (U44, docs/design/screens.md §7): each is a sentence the assistant understands as an
 * automation, and fills the editor. `core.automation`'s tests.yaml has each of them, so `ozer test` checks them.
 */
internal enum class AutomationIdea(
    @StringRes val title: Int,
    @StringRes val sentence: Int,
    @DrawableRes val icon: Int,
) {
    HOME(R.string.automation_idea_home_title, R.string.automation_idea_home, OzerIcons.Home),
    NIGHT(R.string.automation_idea_night_title, R.string.automation_idea_night, OzerIcons.Schedule),
    CAR(R.string.automation_idea_car_title, R.string.automation_idea_car, OzerIcons.Bluetooth),
    SHABBAT(R.string.automation_idea_shabbat_title, R.string.automation_idea_shabbat, OzerIcons.Candle),
}

/**
 * The automations (docs/design/screens.md §7): a card for each one, "כאשר ← אם ← אז", with its switch and when it last
 * ran. One that is off sits on a lower surface with an outline, and says so in words. The top bar opens the log of
 * runs and the menu that pauses all of them; while they are paused, a banner says so and resumes them.
 */
@Composable
fun AutomationsScreen(state: AutomationsUiState, actions: AutomationsActions, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    val empty = !state.loading && state.cards.isEmpty()
    val pauseLabel = if (state.paused) R.string.automations_resume_all else R.string.automations_pause_all
    Scaffold(
        modifier = modifier,
        topBar = {
            OzerTopBar(title = stringResource(R.string.automations_title), onBack = actions.onBack) {
                ActionIcon(OzerIcons.History, stringResource(R.string.automations_runs), actions.onRuns)
                Box {
                    ActionIcon(OzerIcons.More, stringResource(R.string.automations_more), { menu = true })
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(pauseLabel)) },
                            leadingIcon = {
                                Icon(painterResource(if (state.paused) OzerIcons.Play else OzerIcons.Pause), null)
                            },
                            onClick = {
                                menu = false
                                actions.onPause(!state.paused)
                            },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = actions.onNew,
                icon = { Icon(painterResource(OzerIcons.Add), contentDescription = null) },
                text = { Text(stringResource(R.string.automations_new)) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 0.dp, end = 0.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.paused) {
                item("paused") {
                    NoticeCard(
                        icon = OzerIcons.Pause,
                        title = stringResource(R.string.automations_paused_title),
                        body = stringResource(R.string.automations_pause_all_body),
                        actionLabel = stringResource(R.string.automations_resume),
                        onAction = { actions.onPause(false) },
                        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
                    )
                }
            }
            if (empty) {
                item("empty") {
                    EmptyState(
                        icon = OzerIcons.Bolt,
                        title = stringResource(R.string.automations_empty),
                        body = stringResource(R.string.automations_empty_body),
                        actionLabel = stringResource(R.string.automations_new),
                        onAction = actions.onNew,
                    )
                }
                item("ideas") { Ideas(actions.onIdea) }
            } else if (!state.loading) {
                item("summary") { Summary(state) }
                itemsIndexed(state.cards, key = { _, card -> card.id }) { index, card ->
                    AutomationCardItem(card, index, actions)
                }
                item("ideas") { Ideas(actions.onIdea) }
            }
        }
    }
}

/** "רעיונות": a row of ready ideas by situation; a tap opens the editor filled with the idea (U44). */
@Composable
private fun Ideas(onIdea: (String) -> Unit) {
    Column(Modifier.padding(top = 16.dp)) {
        Text(
            stringResource(R.string.automation_ideas),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = OzerTheme.spacing.screen),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(AutomationIdea.entries) { idea ->
                val sentence = stringResource(idea.sentence)
                Surface(
                    onClick = { onIdea(sentence) },
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.width(IDEA_WIDTH),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(painterResource(idea.icon), contentDescription = null)
                        Text(stringResource(idea.title), style = MaterialTheme.typography.titleSmall)
                        Text(
                            sentence,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private val IDEA_WIDTH = 200.dp

/** "3 פעילות, אחת כבויה. רצות במכשיר בלבד." */
@Composable
private fun Summary(state: AutomationsUiState) {
    val active = if (state.active == 0) {
        stringResource(R.string.automations_none_active)
    } else {
        pluralStringResource(R.plurals.automations_active, state.active, state.active)
    }
    val off = if (state.off == 0) null else pluralStringResource(R.plurals.automations_off, state.off, state.off)
    val text = listOfNotNull(active, off).joinToString(", ") + ". " + stringResource(R.string.automations_local)
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 4.dp),
    )
}

@Composable
private fun AutomationCardItem(card: AutomationCard, index: Int, actions: AutomationsActions) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { actions.onOpen(card) },
        shape = OzerTheme.shapes.cardLarge,
        color = if (card.enabled) colors.surfaceContainer else colors.surfaceContainerLow,
        border = if (card.enabled) null else BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconContainer(
                    icon = card.icon,
                    index = index,
                    containerColor = if (card.enabled) colors.primaryContainer else colors.surfaceContainerHighest,
                    contentColor = if (card.enabled) colors.onPrimaryContainer else colors.onSurfaceVariant,
                )
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                )
                Switch(
                    checked = card.enabled,
                    onCheckedChange = { actions.onToggle(card, it) },
                    modifier = Modifier.semantics { contentDescription = card.title },
                )
            }
            Column(Modifier.padding(top = 12.dp)) {
                val steps = listOfNotNull(
                    card.whenText?.let { FlowStep.WHEN to it },
                    card.ifText?.let { FlowStep.IF to it },
                    card.thenText.ifBlank { null }?.let { FlowStep.THEN to it },
                )
                steps.forEachIndexed { i, (step, text) -> FlowLine(step, text, first = i == 0) }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 10.dp),
            ) {
                Icon(
                    painterResource(if (card.enabled) OzerIcons.Schedule else OzerIcons.Info),
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Text(card.status, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** The three parts of an automation, each with its own key color, as in the sketch. */
enum class FlowStep(@param:StringRes val key: Int) {
    WHEN(R.string.automation_when),
    IF(R.string.automation_if),
    THEN(R.string.automation_then),
}

/** The key chip of [step]: "כאשר" on primary, "אם" on tertiary, "אז" on a light tertiary container. */
@Composable
internal fun FlowKey(step: FlowStep, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (step) {
        FlowStep.WHEN -> colors.primary to colors.onPrimary
        FlowStep.IF -> colors.tertiary to colors.onTertiary
        FlowStep.THEN -> colors.tertiaryContainer to colors.onTertiaryContainer
    }
    Box(
        modifier = modifier
            // The same width for the three, so that what they say lines up; it grows with the text, or "כאשר" is cut.
            .width(56.dp * LocalDensity.current.fontScale)
            .heightIn(min = 28.dp)
            .background(container, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(step.key), style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
    }
}

/** One part of the flow: its key chip, joined to the one above by a short line, and what it says. */
@Composable
private fun FlowLine(step: FlowStep, text: String, first: Boolean) {
    Row(verticalAlignment = Alignment.Top) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .width(2.dp)
                    .height(6.dp)
                    .background(if (first) Color.Transparent else MaterialTheme.colorScheme.outlineVariant),
            )
            FlowKey(step)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, top = 9.dp),
        )
    }
}

/** The log of the latest runs of every automation, the newest first. */
@Composable
fun AutomationRunsScreen(state: AutomationRunsUiState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.automations_runs), onBack = onBack) },
    ) { padding ->
        if (!state.loading && state.runs.isEmpty()) {
            EmptyState(
                icon = OzerIcons.History,
                title = stringResource(R.string.automations_runs_empty),
                body = stringResource(R.string.automations_runs_empty_body),
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                itemsIndexed(state.runs, key = { _, run -> run.id }) { index, run ->
                    RunRowItem(run, index, state.runs.size)
                }
            }
        }
    }
}

/** A run: its outcome in words with an icon, when, and what it said; in the log also which automation. */
@Composable
internal fun RunRowItem(run: RunRow, index: Int, count: Int) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = segmentShape(index, count),
        color = colors.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 1.dp)
            .heightIn(min = 56.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
            val (icon, tint) = when (run.tone) {
                RunTone.RAN -> OzerIcons.Done to colors.primary
                RunTone.MANUAL -> OzerIcons.Play to colors.primary
                RunTone.FAILED -> OzerIcons.Report to colors.error
                RunTone.SKIPPED -> OzerIcons.Info to colors.onSurfaceVariant
            }
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp),
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
                run.automation?.let { Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 2) }
                Text(
                    text = stringResource(outcomeLabel(run.outcome)),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (run.tone == RunTone.FAILED) colors.error else colors.primary,
                )
                run.said?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(run.time, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
    }
}

/** An outcome key of the run history in words. */
@StringRes
internal fun outcomeLabel(outcome: String): Int = when (outcome) {
    "ran" -> R.string.automation_outcome_ran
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
