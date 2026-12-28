@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.reminders

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.NoticeCard
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import kotlinx.coroutines.launch

/**
 * Reminders (docs/design/screens.md §5): today, planned and done tabs, and a swipe to the side goes between them. An
 * editor over the screen creates and changes one, and [onSettings] opens how reminders alert.
 */
@Composable
fun RemindersScreen(
    state: RemindersUiState,
    onToggle: (ReminderRow) -> Unit,
    onEdit: (ReminderRow) -> Unit,
    onDelete: (ReminderRow) -> Unit,
    onNew: () -> Unit,
    onAllowNotifications: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSettings: () -> Unit = {},
) {
    val pages = rememberPagerState { ReminderTab.entries.size }
    val scope = rememberCoroutineScope()
    Scaffold(
        modifier = modifier,
        topBar = {
            OzerTopBar(title = stringResource(R.string.reminders_title), onBack = onBack) {
                ActionIcon(OzerIcons.Settings, stringResource(R.string.reminders_settings), onSettings)
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew,
                // The button hides its text from TalkBack, so the icon says it.
                icon = {
                    Icon(painterResource(OzerIcons.Add), contentDescription = stringResource(R.string.reminders_new))
                },
                text = { Text(stringResource(R.string.reminders_new)) },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // The tabs and the swipes move the same pages.
            PrimaryTabRow(selectedTabIndex = pages.targetPage) {
                ReminderTab.entries.forEach { tab ->
                    Tab(
                        selected = tab.ordinal == pages.targetPage,
                        onClick = { scope.launch { pages.animateScrollToPage(tab.ordinal) } },
                        text = {
                            // A word that is a little wider than its tab goes over the sides, and is not broken.
                            Text(
                                stringResource(tab.label),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Visible,
                            )
                        },
                    )
                }
            }
            if (!state.notificationsAllowed) {
                NoticeCard(
                    icon = OzerIcons.Notifications,
                    title = stringResource(R.string.reminders_notifications_title),
                    body = stringResource(R.string.reminders_notifications_body),
                    actionLabel = stringResource(R.string.reminders_notifications_action),
                    onAction = onAllowNotifications,
                    modifier = Modifier.padding(OzerTheme.spacing.screen),
                )
            }
            HorizontalPager(pages, Modifier.weight(1f), verticalAlignment = Alignment.Top) { page ->
                val tab = ReminderTab.entries[page]
                val groups = state.groups[tab].orEmpty()
                if (groups.isEmpty()) {
                    if (!state.loading) NoReminders(tab)
                } else {
                    ReminderGroups(groups, onToggle, onEdit, onDelete)
                }
            }
        }
    }
}

@Composable
private fun NoReminders(tab: ReminderTab) {
    EmptyState(
        icon = if (tab == ReminderTab.DONE) OzerIcons.CheckCircle else OzerIcons.Reminder,
        title = stringResource(
            when (tab) {
                ReminderTab.TODAY -> R.string.reminders_empty_today
                ReminderTab.PLANNED -> R.string.reminders_empty_planned
                ReminderTab.DONE -> R.string.reminders_empty_done
            },
        ),
        body = stringResource(R.string.reminders_empty_body),
        // Under the card about notifications, on a small phone, it goes on below the button.
        modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom = ABOVE_BUTTON),
    )
}

@Composable
private fun ReminderGroups(
    groups: List<ReminderGroup>,
    onToggle: (ReminderRow) -> Unit,
    onEdit: (ReminderRow) -> Unit,
    onDelete: (ReminderRow) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = ABOVE_BUTTON, top = 8.dp),
    ) {
        groups.forEach { group ->
            if (group.title.isNotEmpty()) {
                item(key = "h-${group.title}") {
                    Text(
                        text = group.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 12.dp),
                    )
                }
            }
            itemsIndexed(group.items, key = { _, r -> r.id }) { index, row ->
                ReminderRowItem(
                    row = row,
                    shapeIndex = index,
                    count = group.items.size,
                    onToggle = { onToggle(row) },
                    onEdit = { onEdit(row) },
                    onDelete = { onDelete(row) },
                )
            }
        }
    }
}

@Composable
private fun ReminderRowItem(
    row: ReminderRow,
    shapeIndex: Int,
    count: Int,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onEdit,
        shape = segmentShape(shapeIndex, count),
        color = colors.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 1.dp)
            .heightIn(min = 64.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            IconButton(onClick = onToggle) {
                Icon(
                    painter = painterResource(if (row.done) OzerIcons.CheckCircle else OzerIcons.Unchecked),
                    contentDescription = stringResource(
                        if (row.done) R.string.reminder_mark_open else R.string.reminder_mark_done,
                        row.text,
                    ),
                    tint = if (row.done) colors.primary else colors.onSurfaceVariant,
                )
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(vertical = 10.dp),
            ) {
                Text(
                    text = row.text,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        textDecoration = if (row.done) TextDecoration.LineThrough else null,
                    ),
                    color = if (row.done) colors.onSurfaceVariant else colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = row.time,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (row.overdue) colors.error else colors.primary,
                    )
                    if (row.repeat != ReminderRepeat.NONE) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(repeatLabel(row.repeat)),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    if (row.priority > Reminder.PRIORITY_NORMAL) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.reminder_important),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.error,
                        )
                    }
                }
            }
            ActionIcon(OzerIcons.Delete, stringResource(R.string.reminder_delete, row.text), onDelete)
        }
    }
}

/** The room at the end of a page, so that its last line comes out from under "תזכורת חדשה". */
private val ABOVE_BUTTON = 96.dp
