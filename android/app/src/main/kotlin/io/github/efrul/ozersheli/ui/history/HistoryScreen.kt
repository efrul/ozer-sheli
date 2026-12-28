@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.OzerTopBar

/** What the history screen can do; the host runs requests in the assistant and shares the export. */
data class HistoryActions(
    val onRunAgain: (HistoryRow) -> Unit = {},
    val onFix: (HistoryRow) -> Unit = {},
    val onDelete: (HistoryRow) -> Unit = {},
    val onExport: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onBack: () -> Unit = {},
)

/**
 * History (docs/design/screens.md §13): the requests by day, newest first, each with how it was understood and what
 * the assistant answered. A tap opens the row's actions: run it again, fix it in the command bar, or delete it. The
 * top bar exports the log ("ייצוא היומן") and clears it.
 */
@Composable
fun HistoryScreen(
    state: HistoryUiState,
    actions: HistoryActions,
    modifier: Modifier = Modifier,
    initiallyOpen: Long? = null,
) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val empty = !state.loading && state.groups.isEmpty()
    Scaffold(
        modifier = modifier,
        topBar = {
            OzerTopBar(title = stringResource(R.string.history_title), onBack = actions.onBack) {
                if (state.groups.isNotEmpty()) {
                    ActionIcon(OzerIcons.Share, stringResource(R.string.history_export), actions.onExport)
                    ActionIcon(OzerIcons.Delete, stringResource(R.string.history_clear), { confirmClear = true })
                }
            }
        },
    ) { padding ->
        if (empty) {
            EmptyState(
                icon = OzerIcons.History,
                title = stringResource(if (state.enabled) R.string.history_empty else R.string.history_off),
                body = stringResource(if (state.enabled) R.string.history_empty_body else R.string.history_off_body),
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                state.groups.forEach { group ->
                    item(key = "h-${group.title}") {
                        Text(
                            text = group.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(horizontal = OzerTheme.spacing.screen, vertical = 12.dp)
                                .semantics { heading() },
                        )
                    }
                    itemsIndexed(group.rows, key = { _, row -> row.id }) { index, row ->
                        HistoryRowItem(
                            row = row,
                            index = index,
                            count = group.rows.size,
                            open = open == row.id,
                            onClick = { open = if (open == row.id) null else row.id },
                            actions = actions,
                        )
                    }
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.history_clear_title)) },
            text = { Text(stringResource(R.string.history_clear_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    actions.onClear()
                }) { Text(stringResource(R.string.history_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun HistoryRowItem(
    row: HistoryRow,
    index: Int,
    count: Int,
    open: Boolean,
    onClick: () -> Unit,
    actions: HistoryActions,
) {
    val colors = MaterialTheme.colorScheme
    val said = stringResource(if (open) R.string.changelog_opened else R.string.changelog_folded)
    Surface(
        onClick = onClick,
        shape = segmentShape(index, count),
        color = if (open) colors.surfaceContainerHigh else colors.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 1.dp)
            .heightIn(min = 64.dp)
            .semantics { stateDescription = said },
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = if (open) 4.dp else 12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                val (icon, tint, label) = when (row.outcome) {
                    HistoryOutcome.DONE -> Triple(OzerIcons.Done, colors.primary, R.string.history_outcome_done)

                    HistoryOutcome.ASKED -> Triple(OzerIcons.Help, colors.tertiary, R.string.history_outcome_asked)

                    HistoryOutcome.NOT_UNDERSTOOD ->
                        Triple(OzerIcons.Help, colors.onSurfaceVariant, R.string.history_outcome_not_understood)

                    HistoryOutcome.FAILED -> Triple(OzerIcons.Report, colors.error, R.string.history_outcome_failed)
                }
                Icon(
                    painterResource(icon),
                    contentDescription = stringResource(label),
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
                    Text(
                        text = row.text,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = if (open) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = row.understood ?: stringResource(R.string.history_not_understood),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        maxLines = if (open) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    row.said?.takeIf { it.isNotBlank() }?.let { said ->
                        Text(
                            text = said,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = if (open) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(row.time, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            if (open) {
                // With large letters on a small phone the three do not fit in one line.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(start = 20.dp),
                ) {
                    TextButton(onClick = {
                        actions.onRunAgain(row)
                    }) { Text(stringResource(R.string.history_run_again)) }
                    TextButton(onClick = { actions.onFix(row) }) { Text(stringResource(R.string.history_fix)) }
                    TextButton(onClick = { actions.onDelete(row) }) { Text(stringResource(R.string.history_delete)) }
                }
            }
        }
    }
}
