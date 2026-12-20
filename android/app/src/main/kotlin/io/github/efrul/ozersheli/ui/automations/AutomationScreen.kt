@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.automations

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** What can be done with one automation; the view model does it. */
data class AutomationActions(
    val onEnabled: (Boolean) -> Unit = {},
    val onRename: (String) -> Unit = {},
    val onRunNow: () -> Unit = {},
    val onDelete: () -> Unit = {},
    /** "הוספה למסך הבית": a shortcut that runs it. */
    val onPin: () -> Unit = {},
    val onBack: () -> Unit = {},
)

/**
 * One automation, as the block editor of the sketch lays it out (docs/design/screens.md §7): its name, whether it is
 * on and when it runs, then its blocks under "כאשר", "אם" and "אז", and its latest runs. "הרצה עכשיו" runs its steps
 * by hand, and what they said comes in [messages] as a snackbar; "הוספה למסך הבית" pins a shortcut that runs it. The blocks are not edited here yet: an automation is
 * changed by saying it again and deleting the old one.
 */
@Composable
fun AutomationScreen(
    state: AutomationDetailUiState,
    actions: AutomationActions,
    modifier: Modifier = Modifier,
    messages: Flow<String> = emptyFlow(),
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(messages) { messages.collect { snackbar.showSnackbar(it) } }
    var confirmDelete by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = {
            OzerTopBar(title = stringResource(R.string.automation_title), onBack = actions.onBack) {
                if (!state.gone && !state.loading) {
                    if (state.canPin) {
                        ActionIcon(OzerIcons.Pin, stringResource(R.string.automation_add_to_home), actions.onPin)
                    }
                    ActionIcon(OzerIcons.Delete, stringResource(R.string.action_delete), { confirmDelete = true })
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!state.gone && !state.loading) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    FilledTonalButton(
                        onClick = actions.onRunNow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = OzerTheme.spacing.screen, vertical = 12.dp)
                            .heightIn(min = 56.dp),
                    ) {
                        Icon(painterResource(OzerIcons.Play), contentDescription = null)
                        Text(stringResource(R.string.automation_run_now), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
    ) { padding ->
        when {
            state.loading -> Unit

            state.gone -> EmptyState(
                icon = OzerIcons.Delete,
                title = stringResource(R.string.automation_gone),
                body = "",
                modifier = Modifier.padding(padding),
            )

            else -> AutomationContent(state, actions, PaddingValues(bottom = 24.dp), Modifier.padding(padding))
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.automation_delete_title)) },
            text = { Text(stringResource(R.string.automation_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    actions.onDelete()
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun AutomationContent(
    state: AutomationDetailUiState,
    actions: AutomationActions,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item("name") { NameField(state.name.orEmpty(), state.whenText, actions.onRename) }
        item("enabled") { EnabledRow(state, actions.onEnabled) }
        if (state.whenText == null) {
            // Saved before its parts were kept: all of it in one block.
            item("all") { Block(FlowStep.WHEN, state.icon, state.title, shape = 0) }
        } else {
            item("when") { BlockHeader(FlowStep.WHEN, R.string.automation_when_title) }
            item("when-block") {
                // An event says itself again as what it waits for ("כשמחברים אוזניות"); a time says when it runs next.
                val detail = (state.waitsFor ?: state.nextRun)?.takeIf { it != state.whenText }
                Block(FlowStep.WHEN, state.icon, state.whenText, detail, shape = 0)
            }
            state.ifText?.let { conditions ->
                item("if") { BlockHeader(FlowStep.IF, R.string.automation_if_title) }
                item("if-block") { Block(FlowStep.IF, OzerIcons.Help, conditions, shape = 1) }
            }
            if (state.steps.isNotEmpty()) {
                item("then") { BlockHeader(FlowStep.THEN, R.string.automation_then_title) }
                itemsIndexed(state.steps, key = { i, _ -> "step-$i" }) { i, step ->
                    Block(FlowStep.THEN, OzerIcons.Play, step, shape = 2 + i, index = i, count = state.steps.size)
                }
            }
        }
        item("runs") {
            Text(
                text = stringResource(R.string.automation_runs_title),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(horizontal = OzerTheme.spacing.screen)
                    .padding(top = 16.dp, bottom = 4.dp)
                    .semantics { heading() },
            )
        }
        if (state.runs.isEmpty()) {
            item("no-runs") {
                Text(
                    text = stringResource(R.string.automation_not_yet),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
                )
            }
        } else {
            itemsIndexed(state.runs, key = { _, run -> "run-${run.id}" }) { index, run ->
                RunRowItem(run, index, state.runs.size)
            }
        }
    }
}

/** The name, saved when the keyboard is done, when the field loses focus, and when the screen closes. */
@Composable
private fun NameField(saved: String, placeholder: String?, onRename: (String) -> Unit) {
    var name by rememberSaveable(saved) { mutableStateOf(saved) }
    val latest by rememberUpdatedState(name)
    val focus = LocalFocusManager.current
    DisposableEffect(Unit) {
        onDispose { if (latest != saved) onRename(latest) }
    }
    TextField(
        value = name,
        onValueChange = { name = it },
        label = { Text(stringResource(R.string.automation_name)) },
        placeholder = { Text(placeholder ?: stringResource(R.string.automation_name_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .onFocusChanged { if (!it.isFocused && name != saved) onRename(name) },
    )
}

/** "פעילה" with its switch, and when it last ran and runs next. */
@Composable
private fun EnabledRow(state: AutomationDetailUiState, onEnabled: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.automation_enabled), style = MaterialTheme.typography.titleMedium)
            val status = if (state.enabled) {
                listOfNotNull(state.lastRun ?: stringResource(R.string.automation_not_yet), state.nextRun)
            } else {
                listOf(stringResource(R.string.automation_off))
            }
            Text(
                text = status.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = state.enabled, onCheckedChange = onEnabled)
    }
}

/** "כאשר · מה מפעיל": the key chip of a part, and what its blocks are. */
@Composable
private fun BlockHeader(step: FlowStep, @StringRes title: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(top = 12.dp)
            .semantics(mergeDescendants = true) { heading() },
    ) {
        FlowKey(step)
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
    }
}

/**
 * A block: a shaped icon in its part's color (as the sketch's editor: "כאשר" on primary, "אם" on tertiary, "אז" on
 * secondary), what it says, and a detail line under it. [shape] picks the icon's shape, so that blocks next to each
 * other differ; [index] and [count] place it in its part's group.
 */
@Composable
private fun Block(
    step: FlowStep,
    @DrawableRes icon: Int,
    text: String,
    detail: String? = null,
    shape: Int,
    index: Int = 0,
    count: Int = 1,
) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (step) {
        FlowStep.WHEN -> colors.primaryContainer to colors.onPrimaryContainer
        FlowStep.IF -> colors.tertiaryContainer to colors.onTertiaryContainer
        FlowStep.THEN -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    Surface(
        shape = segmentShape(index, count),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconContainer(icon = icon, index = shape, containerColor = container, contentColor = content)
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            ) {
                Text(text, style = MaterialTheme.typography.bodyLarge)
                detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
