@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.reminders

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.builtins.MonthDays
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.calendar.DatePanel
import io.github.efrul.ozersheli.ui.calendar.LocalDateAsking
import io.github.efrul.ozersheli.ui.calendar.gregorianDate
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.AlertStylePanel
import io.github.efrul.ozersheli.ui.common.AlertStyleRow
import io.github.efrul.ozersheli.ui.common.BarTitle
import io.github.efrul.ozersheli.ui.common.FreeTitleField
import io.github.efrul.ozersheli.ui.common.LeaveDialog
import io.github.efrul.ozersheli.ui.common.LocalAlertStyle
import io.github.efrul.ozersheli.ui.common.TOP_BAR_HEIGHT
import io.github.efrul.ozersheli.ui.common.TimeDialog
import io.github.efrul.ozersheli.ui.common.rememberFreeLine
import io.github.efrul.ozersheli.ui.common.typingArea
import java.io.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What the reminder editor edits. */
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
    /** How it alerts; null for what the settings say. */
    val alertStyle: AlertStyle? = null,
) : Serializable {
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

        /** A new reminder on [date]: today at the next round hour, and on another day in the morning. */
        fun on(date: LocalDate, now: LocalDateTime): ReminderDraft =
            if (date > now.toLocalDate()) ReminderDraft(date = date, time = MORNING) else new(now)

        /** [reminder] as it is, to be changed. */
        fun of(reminder: Reminder, zone: ZoneId): ReminderDraft {
            val at = Instant.ofEpochMilli(reminder.triggerAt).atZone(zone)
            return ReminderDraft(
                id = reminder.id,
                text = reminder.text,
                date = at.toLocalDate(),
                time = at.toLocalTime(),
                repeat = reminder.repeat,
                priority = reminder.priority,
                hebrewRule = reminder.hebrewRule,
                hebrewDay = reminder.hebrewDay,
                hebrewMonth = reminder.hebrewMonth,
                alertStyle = reminder.alertStyle,
            )
        }

        private val MORNING = LocalTime.of(9, 0)
    }
}

/**
 * A reminder to create or to change, over the whole screen, like the editor of an event (docs/design/screens.md §5): what
 * to remind of, the day and the time with the usual choices as pills, the repeat, how it alerts, and the priority. What
 * a new one is of may say when, too, typed or dictated ("לקנות חלב מחר בשמונה"). A
 * yearly Hebrew repeat shows the Hebrew date, and asks the one question that date needs, if any: which Adar of a leap
 * year a date in Adar falls in, or what the 30th of a month is in a year that has only 29 days (ADR-0020). The time is
 * asked for right after another date.
 */
@Composable
fun ReminderEditorDialog(
    initial: ReminderDraft,
    now: LocalDateTime,
    onSave: (ReminderDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        // It fills the screen, and what is left beside it on some phones (a cutout) is no way to lose what was written.
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        SystemBarsOverSurface()
        ReminderEditor(initial, now, onSave, onDismiss)
    }
}

/**
 * The clock and the icons of the system bars, in a color that is seen over this dialog's surface. A dialog is a window
 * of its own, whose bars are white unless it says otherwise.
 */
@Composable
private fun SystemBarsOverSurface() {
    val view = LocalView.current
    val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}

@Composable
internal fun ReminderEditor(
    initial: ReminderDraft,
    now: LocalDateTime,
    onSave: (ReminderDraft) -> Unit,
    onClose: () -> Unit,
) {
    var writing by rememberSaveable(initial, stateSaver = ReminderWriting.Saver) {
        mutableStateOf(ReminderWriting(initial, now))
    }
    // A reminder that is there already, and one that a note gave its name, have only a name.
    val free = initial.id == 0L && initial.text.isEmpty()
    val opened = rememberUpdatedState(now)
    val line = rememberFreeLine(
        written = writing.draft.text,
        free = free,
        now = { opened.value },
        onWritten = { writing = writing.copy(draft = writing.draft.copy(text = it)) },
        prefer = TimePreference.FUTURE,
    )
    val reminder = writing.copy(said = line.said)
    val draft = reminder.shown.copy(text = line.text)
    val change = { to: ReminderDraft -> writing = reminder.changed(to) }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val today = now.toLocalDate()
    val past = !draft.at.isAfter(now)
    val complete = draft.text.isNotBlank() && !past
    val save = { onSave(draft.copy(text = line.nameIn(draft.text)).withHebrewRule(initial)) }
    // A new one that nothing was written in is not worth asking about.
    val changed = if (free) draft.text.isNotBlank() else draft != initial
    val close = { if (changed) leaving = true else onClose() }
    BackHandler(onBack = close)
    if (leaving) {
        LeaveDialog(
            title = stringResource(R.string.reminder_leave_title),
            onSave = {
                leaving = false
                save()
            },
            onDiscard = onClose,
            onDismiss = { leaving = false },
            canSave = complete,
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val title = if (initial.id == 0L) R.string.reminder_new_title else R.string.reminder_edit_title
                    BarTitle(stringResource(title))
                },
                expandedHeight = TOP_BAR_HEIGHT,
                navigationIcon = { ActionIcon(OzerIcons.Close, stringResource(R.string.action_cancel), close) },
                actions = {
                    Button(
                        onClick = save,
                        enabled = complete,
                        modifier = Modifier.padding(end = OzerTheme.spacing.item),
                    ) { Text(stringResource(R.string.action_save)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .typingArea(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
        ) {
            item(key = "text") {
                FreeTitleField(
                    line = line,
                    label = stringResource(R.string.reminder_text_label),
                    onChange = { change(draft.copy(text = it)) },
                    focus = initial.id == 0L,
                    hint = stringResource(R.string.reminder_free_text).takeIf { free },
                )
            }
            item(key = "when") {
                GroupTitle(stringResource(R.string.reminder_when))
                ReadyTimes(draft, now, change)
                WhenGroup(draft, today, onPick = { picking = it })
                if (draft.text.isNotBlank() && past) {
                    Text(
                        stringResource(R.string.reminder_past),
                        style = rowDetailStyle,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
                            .padding(top = 8.dp),
                    )
                }
            }
            item(key = "repeat") {
                GroupTitle(stringResource(R.string.reminder_repeat))
                Pills(ReminderRepeat.entries, draft.repeat, { stringResource(repeatLabel(it)) }) {
                    change(draft.copy(repeat = it))
                }
                if (draft.repeat == ReminderRepeat.HEBREW_YEARLY) HebrewYearlyChoice(draft, initial, change)
            }
            item(key = "alert") {
                GroupTitle(stringResource(R.string.alerts_title))
                RowGroup { AlertStyleRow(draft.alertStyle) { picking = Picking.STYLE } }
            }
            item(key = "priority") {
                GroupTitle(stringResource(R.string.reminder_priority))
                Pills(PRIORITIES, draft.priority, { stringResource(priorityLabel(it)) }) {
                    change(draft.copy(priority = it))
                }
            }
        }
    }
    when (picking) {
        Picking.DATE -> DatePanel(
            start = draft.date,
            today = today,
            onDate = {
                change(draft.copy(date = it))
                picking = Picking.TIME
            },
            onDismiss = { picking = null },
            earliest = today,
        )

        Picking.TIME -> TimeDialog(
            time = draft.time,
            onTime = {
                change(draft.copy(time = it))
                picking = null
            },
            onDismiss = { picking = null },
            title = stringResource(R.string.reminder_time_title),
        )

        Picking.STYLE -> AlertStylePanel(
            chosen = draft.alertStyle,
            usual = LocalAlertStyle.current,
            onPick = {
                change(draft.copy(alertStyle = it))
                picking = null
            },
            onDismiss = { picking = null },
        )

        null -> Unit
    }
}

private enum class Picking { DATE, TIME, STYLE }

/** The times that are asked for most, a tap each: they set the rows under them. */
@Composable
private fun ReadyTimes(draft: ReminderDraft, now: LocalDateTime, onChange: (ReminderDraft) -> Unit) {
    val today = now.toLocalDate()
    PillFlow(Modifier.padding(bottom = 10.dp)) {
        FilterPill(
            label = stringResource(R.string.reminder_in_hour),
            selected = false,
            onClick = {
                val at = now.plusHours(1).withSecond(0).withNano(0)
                onChange(draft.copy(date = at.toLocalDate(), time = at.toLocalTime()))
            },
        )
        listOf(today to R.string.reminder_today, today.plusDays(1) to R.string.time_tomorrow).forEach { (day, label) ->
            FilterPill(
                label = stringResource(label),
                selected = draft.date == day,
                onClick = { onChange(draft.copy(date = day)) },
            )
        }
        READY_TIMES.forEach { time ->
            FilterPill(
                label = HebrewDates.time(time),
                selected = draft.time == time,
                onClick = { onChange(draft.copy(time = time)) },
            )
        }
    }
}

/** The day, by both calendars (first the one dates are chosen by) and in how long, and the time: each opens its choice. */
@Composable
private fun WhenGroup(draft: ReminderDraft, today: LocalDate, onPick: (Picking) -> Unit) {
    val days = ChronoUnit.DAYS.between(today, draft.date).toInt()
    val away = when {
        days == 0 -> stringResource(R.string.event_today)
        days > 0 -> pluralStringResource(R.plurals.event_in_days, days, days)
        else -> pluralStringResource(R.plurals.event_days_ago, -days, -days)
    }
    val asking = LocalDateAsking.current
    val gregorian = gregorianDate(draft.date)
    val hebrew = stringResource(
        R.string.calendar_hebrew_day,
        HebrewText.weekday(draft.date),
        asking.dates.format(draft.date, withYear = true),
    )
    RowGroup {
        GroupRow(
            title = if (asking.hebrew) hebrew else gregorian,
            detail = "${if (asking.hebrew) gregorian else hebrew} · $away",
            icon = OzerIcons.Month,
            onClick = { onPick(Picking.DATE) },
        )
        GroupRow(
            title = stringResource(R.string.reminder_time),
            plainIcon = OzerIcons.Schedule,
            trailing = {
                Text(HebrewDates.time(draft.time), style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold))
            },
            onClick = { onPick(Picking.TIME) },
        )
    }
}

@Composable
private fun PillFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier = modifier.padding(horizontal = OzerTheme.spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun <T> Pills(options: List<T>, chosen: T, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    PillFlow { options.forEach { FilterPill(label = label(it), selected = it == chosen, onClick = { onPick(it) }) } }
}

private val READY_TIMES = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
private val PRIORITIES = listOf(Reminder.PRIORITY_LOW, Reminder.PRIORITY_NORMAL, Reminder.PRIORITY_HIGH)

fun repeatLabel(repeat: ReminderRepeat): Int = when (repeat) {
    ReminderRepeat.NONE -> R.string.repeat_none
    ReminderRepeat.DAILY -> R.string.repeat_daily
    ReminderRepeat.WEEKDAYS -> R.string.repeat_weekdays
    ReminderRepeat.WEEKLY -> R.string.repeat_weekly
    ReminderRepeat.MONTHLY -> R.string.repeat_monthly
    ReminderRepeat.MONTH_END -> R.string.repeat_month_end
    ReminderRepeat.HEBREW_MONTHLY -> R.string.repeat_hebrew_monthly
    ReminderRepeat.HEBREW_MONTH_END -> R.string.repeat_hebrew_month_end
    ReminderRepeat.HEBREW_YEARLY -> R.string.repeat_hebrew_yearly
}

/**
 * The reminder on a day its repeat has: "בסוף כל חודש" is on the last day of the month of its date, and on that of the
 * next one when its hour of this one is not after [now].
 */
internal fun ReminderDraft.onMonthEnd(now: LocalDateTime): ReminderDraft {
    if (repeat != ReminderRepeat.MONTH_END && repeat != ReminderRepeat.HEBREW_MONTH_END) return this
    val end = MonthDays.next(repeat.name, date) ?: return this
    val coming = if (end.atTime(time) > now) end else MonthDays.next(repeat.name, end.plusDays(1)) ?: end
    return copy(date = coming)
}

/** "נמוכה", "רגילה", "גבוהה": the reminder's priority (docs/design/screens.md §5). */
fun priorityLabel(priority: Int): Int = when {
    priority > Reminder.PRIORITY_NORMAL -> R.string.priority_high
    priority < Reminder.PRIORITY_NORMAL -> R.string.priority_low
    else -> R.string.priority_normal
}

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
    val line = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp, vertical = 8.dp)
    Text(dateText, style = MaterialTheme.typography.bodyMedium, modifier = line)
    if (rules == null) return
    val question = when (rules) {
        ADAR_RULES -> R.string.reminder_hebrew_adar_question
        else -> R.string.reminder_hebrew_short_question
    }
    Text(stringResource(question), style = MaterialTheme.typography.labelLarge, modifier = line)
    Pills(rules, chosen, { stringResource(ruleLabel(it!!)) }) { onChange(draft.copy(hebrewRule = it)) }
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
