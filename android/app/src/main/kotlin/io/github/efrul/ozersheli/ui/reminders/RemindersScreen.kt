@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.reminders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.NoticeCard
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * Reminders (docs/design/screens.md §5): today, planned and done tabs, and a swipe to the side goes between them; a
 * dialog creates and edits.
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
) {
    val pages = rememberPagerState { ReminderTab.entries.size }
    val scope = rememberCoroutineScope()
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.reminders_title), onBack = onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew,
                icon = { Icon(painterResource(OzerIcons.Add), contentDescription = null) },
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
                        text = { Text(stringResource(tab.label)) },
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
        icon = if (tab == ReminderTab.DONE) OzerIcons.CheckCircle else OzerIcons.Alarm,
        title = stringResource(
            when (tab) {
                ReminderTab.TODAY -> R.string.reminders_empty_today
                ReminderTab.PLANNED -> R.string.reminders_empty_planned
                ReminderTab.DONE -> R.string.reminders_empty_done
            },
        ),
        body = stringResource(R.string.reminders_empty_body),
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
        contentPadding = PaddingValues(bottom = 96.dp, top = 8.dp),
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

fun repeatLabel(repeat: ReminderRepeat): Int = when (repeat) {
    ReminderRepeat.NONE -> R.string.repeat_none
    ReminderRepeat.DAILY -> R.string.repeat_daily
    ReminderRepeat.WEEKDAYS -> R.string.repeat_weekdays
    ReminderRepeat.WEEKLY -> R.string.repeat_weekly
    ReminderRepeat.MONTHLY -> R.string.repeat_monthly
    ReminderRepeat.HEBREW_YEARLY -> R.string.repeat_hebrew_yearly
}

/** "נמוכה", "רגילה", "גבוהה": the reminder's priority (docs/design/screens.md §5). */
fun priorityLabel(priority: Int): Int = when {
    priority > Reminder.PRIORITY_NORMAL -> R.string.priority_high
    priority < Reminder.PRIORITY_NORMAL -> R.string.priority_low
    else -> R.string.priority_normal
}

/** What the reminder dialog edits. */
@Immutable
data class ReminderDraft(
    val id: Long = 0,
    val text: String = "",
    val date: LocalDate,
    val time: LocalTime,
    val repeat: ReminderRepeat = ReminderRepeat.NONE,
    val priority: Int = Reminder.PRIORITY_NORMAL,
    /** The answer about Adar or a short month, for a yearly Hebrew reminder that needs one (`HebrewDateRule`). */
    val hebrewRule: String? = null,
    /**
     * The Hebrew day and month a saved yearly Hebrew reminder repeats on. [date] is its next time, which its rule may
     * have moved (14 Adar II with "both", the 29th of a short Kislev).
     */
    val hebrewDay: Int? = null,
    val hebrewMonth: Int? = null,
) {
    val at: LocalDateTime get() = date.atTime(time)

    /**
     * The saved Hebrew day and month, while this draft is still on the date it was opened with ([initial]): what the
     * editor shows and asks about, rather than the Hebrew date of [date].
     */
    fun storedHebrewDate(initial: ReminderDraft?): Pair<Int, Int>? {
        if (initial == null || initial.id == 0L || initial.repeat != ReminderRepeat.HEBREW_YEARLY) return null
        if (repeat != ReminderRepeat.HEBREW_YEARLY || date != initial.date) return null
        val day = initial.hebrewDay ?: return null
        val month = initial.hebrewMonth ?: return null
        return day to month
    }

    companion object {
        /** A new reminder: the next round hour. */
        fun new(now: LocalDateTime): ReminderDraft {
            val next = now.plusHours(1).withMinute(0).withSecond(0).withNano(0)
            return ReminderDraft(date = next.toLocalDate(), time = next.toLocalTime())
        }
    }
}

/**
 * Create or edit a reminder: text, day, time (quick choices or a picker), repeat and priority. A yearly Hebrew repeat
 * shows the Hebrew date, and asks the one question that date needs, if any: which Adar of a leap year a date in Adar
 * falls in, or what the 30th of a month is in a year that has only 29 days (ADR-0020).
 */
@Composable
fun ReminderEditorDialog(
    initial: ReminderDraft,
    now: LocalDateTime,
    onSave: (ReminderDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    var pickTime by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    val today = now.toLocalDate()
    val valid = draft.text.isNotBlank() && draft.at.isAfter(now)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial.id ==
                        0L
                    ) {
                        R.string.reminder_new_title
                    } else {
                        R.string.reminder_edit_title
                    },
                ),
            )
        },
        text = {
            // On a small screen, or with large text, not all of it fits.
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = draft.text,
                    onValueChange = { v -> draft = draft.copy(text = v) },
                    label = { Text(stringResource(R.string.reminder_text_label)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.reminder_when), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = draft.date == today,
                        onClick = { draft = draft.copy(date = today) },
                        label = { Text(stringResource(R.string.reminder_today)) },
                    )
                    FilterChip(
                        selected = draft.date == today.plusDays(1),
                        onClick = { draft = draft.copy(date = today.plusDays(1)) },
                        label = { Text(stringResource(R.string.time_tomorrow)) },
                    )
                    val otherDate = draft.date.isAfter(today.plusDays(1))
                    PickerChip(
                        chosen = HebrewDates.dayMonth(draft.date).takeIf { otherDate },
                        label = stringResource(R.string.reminder_pick_date),
                        onClick = { pickDate = true },
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            val inHour = now.plusHours(1).withSecond(0).withNano(0)
                            draft = draft.copy(date = inHour.toLocalDate(), time = inHour.toLocalTime())
                        },
                        label = { Text(stringResource(R.string.reminder_in_hour)) },
                    )
                    READY_TIMES.forEach { t ->
                        FilterChip(
                            selected = draft.time == t,
                            onClick = { draft = draft.copy(time = t) },
                            label = { Text(HebrewDates.time(t)) },
                        )
                    }
                    PickerChip(
                        chosen = HebrewDates.time(draft.time).takeIf { draft.time !in READY_TIMES },
                        label = stringResource(R.string.reminder_pick_time),
                        onClick = { pickTime = true },
                    )
                }
                Text(stringResource(R.string.reminder_repeat), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReminderRepeat.entries.forEach { repeat ->
                        FilterChip(
                            selected = draft.repeat == repeat,
                            onClick = { draft = draft.copy(repeat = repeat) },
                            label = { Text(stringResource(repeatLabel(repeat))) },
                        )
                    }
                }
                if (draft.repeat == ReminderRepeat.HEBREW_YEARLY) HebrewYearlyChoice(draft, initial) { draft = it }
                Text(stringResource(R.string.reminder_priority), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Reminder.PRIORITY_LOW, Reminder.PRIORITY_NORMAL, Reminder.PRIORITY_HIGH).forEach { p ->
                        FilterChip(
                            selected = draft.priority == p,
                            onClick = { draft = draft.copy(priority = p) },
                            label = { Text(stringResource(priorityLabel(p))) },
                        )
                    }
                }
                if (draft.text.isNotBlank() && !draft.at.isAfter(now)) {
                    Text(
                        stringResource(R.string.reminder_past),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft.withHebrewRule(initial)) }, enabled = valid) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
    if (pickTime) {
        val timeState = rememberTimePickerState(draft.time.hour, draft.time.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = {
                    draft = draft.copy(time = LocalTime.of(timeState.hour, timeState.minute))
                    pickTime = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickTime = false }) { Text(stringResource(R.string.action_cancel)) }
            },
            text = { TimePicker(state = timeState) },
        )
    }
    if (pickDate) {
        val dateState = rememberDatePickerState(
            initialSelectedDateMillis = draft.date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    dateState.selectedDateMillis?.let { millis ->
                        draft = draft.copy(date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    pickDate = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickDate = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        ) {
            DatePicker(state = dateState, modifier = Modifier.verticalScroll(rememberScrollState()))
        }
    }
}

/** The last chip of a row of ready ones: opens a picker for any other value, and then says the [chosen] one. */
@Composable
private fun PickerChip(chosen: String?, label: String, onClick: () -> Unit) {
    FilterChip(
        selected = chosen != null,
        onClick = onClick,
        label = { Text(chosen ?: label) },
        trailingIcon = {
            Icon(painterResource(OzerIcons.ExpandMore), contentDescription = null, modifier = Modifier.size(18.dp))
        },
    )
}

private val READY_TIMES = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))

/**
 * The rule the saved draft keeps: what was chosen for the question its date asks, the rule its date needs without one
 * (Adar I of a leap year), or none. A rule chosen for another date, before the date changed, is dropped. A reminder
 * opened from [initial] and saved on the same date with no question keeps its rule: that date may be an occurrence the
 * rule moved (Adar II with "both", the 29th of a short Kislev), which says nothing of the date it was set on. When it
 * knows the day and month it was saved on, the question is that date's ([storedRules]).
 */
internal fun ReminderDraft.withHebrewRule(initial: ReminderDraft? = null): ReminderDraft {
    if (repeat != ReminderRepeat.HEBREW_YEARLY) return copy(hebrewRule = null)
    val stored = storedHebrewDate(initial)
    if (stored != null) {
        val rules = storedRules(stored) ?: return copy(hebrewRule = initial!!.hebrewRule)
        return copy(hebrewRule = hebrewRule.takeIf { it in rules } ?: rules.first())
    }
    val asks = HebrewYearly.asksAdar(date) || HebrewYearly.asksShortMonth(date)
    if (initial != null && initial.id != 0L && initial.repeat == ReminderRepeat.HEBREW_YEARLY &&
        initial.date == date && !asks
    ) {
        return copy(hebrewRule = initial.hebrewRule)
    }
    val asked = when {
        HebrewYearly.asksAdar(date) -> hebrewRule.takeIf { it in ADAR_RULES }
        HebrewYearly.asksShortMonth(date) -> hebrewRule.takeIf { it in SHORT_MONTH_RULES }
        else -> null
    }
    return copy(hebrewRule = asked ?: HebrewYearly.ruleOf(date))
}

private val ADAR_RULES = listOf(HebrewYearly.ADAR_II, HebrewYearly.ADAR_I, HebrewYearly.BOTH_ADARS)
private val SHORT_MONTH_RULES = listOf(HebrewYearly.DAY_29, HebrewYearly.NEXT_DAY)

/** The answers a saved Hebrew day and month ask for, the usual one first, or null when they ask nothing. */
private fun storedRules(stored: Pair<Int, Int>): List<String>? = when {
    HebrewYearly.asksAdar(stored.second) -> ADAR_RULES
    HebrewYearly.asksShortMonth(stored.first, stored.second) -> SHORT_MONTH_RULES
    else -> null
}

/**
 * The Hebrew date of a yearly Hebrew reminder, and the question it needs, if any, with the usual answer first. A saved
 * reminder still on its date shows the day and month it was saved on, with the answer ("כל שנה בי״ד באדר, בשני
 * האדרים"), and not the Hebrew date its next time falls on.
 */
@Composable
private fun HebrewYearlyChoice(draft: ReminderDraft, initial: ReminderDraft, onChange: (ReminderDraft) -> Unit) {
    val stored = draft.storedHebrewDate(initial)
    val rules = if (stored != null) {
        storedRules(stored)
    } else {
        when {
            HebrewYearly.asksAdar(draft.date) -> ADAR_RULES
            HebrewYearly.asksShortMonth(draft.date) -> SHORT_MONTH_RULES
            else -> null
        }
    }
    val chosen = rules?.let { draft.hebrewRule.takeIf { rule -> rule in it } ?: it.first() }
    val dateText = if (stored != null) {
        val date = HebrewYearly.dayMonth(stored.first, stored.second)
        val answer = chosen?.let { stringResource(rulePhrase(it)) }
        val withRule = answer?.let { stringResource(R.string.reminder_hebrew_with_rule, date, it) } ?: date
        stringResource(R.string.reminder_hebrew_stored, withRule)
    } else {
        stringResource(R.string.reminder_hebrew_every_year, HebrewDates.hebrewDate(draft.date))
    }
    Text(dateText, style = MaterialTheme.typography.bodyMedium)
    if (rules == null) return
    val question = when (rules) {
        ADAR_RULES -> R.string.reminder_hebrew_adar_question
        else -> R.string.reminder_hebrew_short_question
    }
    Text(stringResource(question), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        rules.forEach { rule ->
            FilterChip(
                selected = chosen == rule,
                onClick = { onChange(draft.copy(hebrewRule = rule)) },
                label = { Text(stringResource(ruleLabel(rule))) },
            )
        }
    }
}

/** The answer as it follows the saved date: "בשני האדרים", "ובחודש קצר בכ״ט". */
private fun rulePhrase(rule: String): Int = when (rule) {
    HebrewYearly.ADAR_I -> R.string.hebrew_rule_phrase_adar_1
    HebrewYearly.BOTH_ADARS -> R.string.hebrew_rule_phrase_both_adars
    HebrewYearly.DAY_29 -> R.string.hebrew_rule_phrase_day_29
    HebrewYearly.NEXT_DAY -> R.string.hebrew_rule_phrase_next_day
    else -> R.string.hebrew_rule_phrase_adar_2
}

private fun ruleLabel(rule: String): Int = when (rule) {
    HebrewYearly.ADAR_I -> R.string.hebrew_rule_adar_1
    HebrewYearly.BOTH_ADARS -> R.string.hebrew_rule_both_adars
    HebrewYearly.DAY_29 -> R.string.hebrew_rule_day_29
    HebrewYearly.NEXT_DAY -> R.string.hebrew_rule_next_day
    else -> R.string.hebrew_rule_adar_2
}
