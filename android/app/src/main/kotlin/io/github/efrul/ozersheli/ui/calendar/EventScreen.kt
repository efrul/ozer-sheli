@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.HebrewDateParts
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * An event being written. [date] is its (first) Gregorian day whichever calendar it is chosen by ([hebrew]); the
 * Hebrew date comes from it. [repeat] is an `EventRepeat` name and [rule] the answer to the question on a date not
 * every year has (`HebrewDateRule`).
 */
data class EventDraft(
    val id: Long = 0,
    val title: String = "",
    val hebrew: Boolean = false,
    val date: LocalDate,
    val allDay: Boolean = false,
    val start: LocalTime = LocalTime.of(19, 0),
    val end: LocalTime? = null,
    val repeat: String = "NONE",
    val rule: String? = null,
    val savedDate: LocalDate? = null,
)

/**
 * What the new event screen knows about [EventDraft.date]: [today], the [sunset] of that day (null when unknown),
 * and the Hebrew calendar of the place ([dates]).
 */
data class EventContext(val today: LocalDate, val sunset: LocalTime?, val dates: HebrewDates)

/**
 * A new event, or one to change (docs/design/screens.md §14, sketches `cal-add` and `cal-add-2`, U22): a name, which
 * calendar the date is chosen by, the date, the time or all day, and the repeat. By a Hebrew date the Gregorian day
 * shows at once, with how long until it, and a time after sunset says that the Hebrew date has already turned. A date
 * not in every year (Adar, the 30th of a short month) asks once, when it is saved, what happens in other years.
 */
@Composable
fun EventScreen(
    draft: EventDraft,
    context: EventContext,
    onChange: (EventDraft) -> Unit,
    onSave: (EventDraft) -> Unit,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var question by remember { mutableStateOf<RuleQuestion?>(null) }
    Scaffold(
        modifier = modifier,
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = {
                    Text(
                        stringResource(if (draft.id == 0L) R.string.event_new else R.string.event_edit),
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        maxLines = 1,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(OzerIcons.Close), stringResource(R.string.event_close))
                    }
                },
                actions = {
                    if (onDelete != null) {
                        IconButton(onClick = onDelete) {
                            Icon(painterResource(OzerIcons.Delete), stringResource(R.string.event_delete))
                        }
                    }
                    Button(
                        onClick = {
                            val asked = questionFor(draft)
                            when {
                                asked != null -> question = asked
                                keepsRule(draft) -> onSave(draft)
                                else -> onSave(draft.copy(rule = ruleFor(draft)))
                            }
                        },
                        enabled = draft.title.isNotBlank(),
                        modifier = Modifier.padding(end = OzerTheme.spacing.item),
                    ) { Text(stringResource(R.string.event_save)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(OzerTheme.spacing.screen),
            verticalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
        ) {
            item(key = "title") {
                OutlinedTextField(
                    value = draft.title,
                    onValueChange = { onChange(draft.copy(title = it)) },
                    label = { Text(stringResource(R.string.event_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item(key = "basis") {
                Label(R.string.event_basis)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(false, true).forEachIndexed { index, hebrew ->
                        SegmentedButton(
                            selected = draft.hebrew == hebrew,
                            onClick = { onChange(withBasis(draft, hebrew)) },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                            label = {
                                Text(stringResource(if (hebrew) R.string.event_hebrew else R.string.event_gregorian))
                            },
                        )
                    }
                }
            }
            item(key = "date") {
                if (draft.hebrew) {
                    HebrewDatePicker(
                        draft,
                        context.dates,
                        onChange,
                    )
                } else {
                    GregorianDateButton(draft, onChange)
                }
            }
            item(key = "when") { WhenCard(draft, context) }
            item(key = "time") { TimeRow(draft, context, onChange) }
            item(key = "repeat") {
                Label(R.string.event_repeat)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
                    verticalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
                ) {
                    REPEATS.forEach { repeat ->
                        FilterChip(
                            selected = draft.repeat == repeat,
                            onClick = { onChange(draft.copy(repeat = repeat)) },
                            label = { Text(repeatLabel(repeat) ?: stringResource(R.string.event_repeat_once)) },
                        )
                    }
                }
            }
            item(key = "saved") {
                Text(
                    stringResource(R.string.event_saved_in),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    question?.let { asked ->
        RuleDialog(asked, onDismiss = { question = null }) { rule ->
            question = null
            onSave(draft.copy(rule = rule))
        }
    }
}

@Composable
private fun Label(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = OzerTheme.spacing.item, bottom = OzerTheme.spacing.item / 2),
    )
}

@Composable
private fun GregorianDateButton(draft: EventDraft, onChange: (EventDraft) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Icon(painterResource(OzerIcons.Event), contentDescription = null)
        Text(
            gregorianDate(draft.date),
            modifier = Modifier.padding(start = OzerTheme.spacing.item),
            maxLines = 1,
        )
    }
    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = draft.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        onChange(draft.copy(date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()))
                    }
                    open = false
                }) { Text(stringResource(R.string.event_ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.event_cancel)) } },
        ) { DatePicker(state) }
    }
}

@Composable
private fun HebrewDatePicker(draft: EventDraft, dates: HebrewDates, onChange: (EventDraft) -> Unit) {
    val parts = HebrewDateParts.of(draft.date)
    fun set(next: HebrewDateParts) = onChange(draft.copy(date = next.date))
    Row(horizontalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item)) {
        Choice(
            value = dates.number(parts.day),
            options = (1..HebrewDateParts.daysIn(parts.year, parts.month)).map { it to dates.number(it) },
            label = stringResource(R.string.event_day),
            modifier = Modifier.weight(1f),
        ) { set(parts.copy(day = it)) }
        Choice(
            value = HebrewDateParts.monthName(parts.year, parts.month, dates),
            options = HebrewDateParts.months(parts.year).map { it to HebrewDateParts.monthName(parts.year, it, dates) },
            label = stringResource(R.string.event_month),
            modifier = Modifier.weight(1.4f),
        ) { set(parts.copy(month = it)) }
        Choice(
            value = dates.year(parts.year),
            options = (parts.year - 1..parts.year + YEARS_AHEAD).map { it to dates.year(it) },
            label = stringResource(R.string.event_year),
            modifier = Modifier.weight(1.2f),
        ) { year ->
            // A month that the other year lacks (Adar II) becomes its Adar.
            val month = if (parts.month in HebrewDateParts.months(year)) parts.month else HebrewYearly.ADAR
            set(parts.copy(month = month, year = year))
        }
    }
}

@Composable
private fun Choice(
    value: String,
    options: List<Pair<Int, String>>,
    label: String,
    modifier: Modifier = Modifier,
    onPick: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "$label: $value" },
            contentPadding = PaddingValues(horizontal = OzerTheme.spacing.item),
        ) {
            Text(value, maxLines = 1, modifier = Modifier.weight(1f))
            Icon(painterResource(OzerIcons.ExpandMore), contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (key, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = {
                    open = false
                    onPick(key)
                })
            }
        }
    }
}

/** The other calendar's date of the day, and how long until it. */
@Composable
private fun WhenCard(draft: EventDraft, context: EventContext) {
    val days = ChronoUnit.DAYS.between(context.today, draft.date).toInt()
    val other = if (draft.hebrew) {
        gregorianDate(draft.date)
    } else {
        stringResource(
            R.string.calendar_hebrew_day,
            HebrewText.weekday(draft.date),
            context.dates.format(draft.date, withYear = true),
        )
    }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(OzerTheme.spacing.screen),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
        ) {
            Icon(painterResource(OzerIcons.Event), contentDescription = null)
            Column {
                Text(
                    other,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        days == 0 -> stringResource(R.string.event_today)
                        days > 0 -> pluralStringResource(R.plurals.event_in_days, days, days)
                        else -> pluralStringResource(R.plurals.event_days_ago, -days, -days)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun TimeRow(draft: EventDraft, context: EventContext, onChange: (EventDraft) -> Unit) {
    var picking by remember { mutableStateOf<Boolean?>(null) } // true: the start, false: the end
    Column(verticalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.event_all_day),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = draft.allDay, onCheckedChange = { onChange(draft.copy(allDay = it)) })
        }
        if (!draft.allDay) {
            Row(horizontalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item)) {
                OutlinedButton(onClick = { picking = true }, modifier = Modifier.weight(1f)) {
                    Icon(painterResource(OzerIcons.Schedule), contentDescription = null)
                    Text(hm(draft.start), modifier = Modifier.padding(start = OzerTheme.spacing.item))
                }
                OutlinedButton(onClick = { picking = false }, modifier = Modifier.weight(1f)) {
                    Text(
                        draft.end?.let { stringResource(R.string.calendar_until, hm(it)) }
                            ?: stringResource(R.string.event_end),
                    )
                }
            }
            val sunset = context.sunset
            if (sunset != null && !draft.start.isBefore(sunset)) {
                val next = context.dates.format(draft.date.plusDays(1), withYear = false)
                Text(
                    stringResource(
                        R.string.event_after_sunset,
                        hm(sunset),
                        next,
                        stringResource(R.string.calendar_weekday, HebrewText.weekday(draft.date)),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    picking?.let { start ->
        val initial = if (start) draft.start else draft.end ?: draft.start.plusHours(1)
        val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = null },
            confirmButton = {
                TextButton(onClick = {
                    val time = LocalTime.of(state.hour, state.minute)
                    onChange(if (start) draft.copy(start = time) else draft.copy(end = time))
                    picking = null
                }) { Text(stringResource(R.string.event_ok)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (!start) onChange(draft.copy(end = null))
                    picking = null
                }) { Text(stringResource(if (start) R.string.event_cancel else R.string.event_no_end)) }
            },
            text = { TimePicker(state) },
        )
    }
}

/** The question asked once on save, for a date that not every year has (ADR-0020). */
internal enum class RuleQuestion { ADAR, SHORT_MONTH }

/** The question [draft] needs before it is saved, or null. Only an event that repeats by the Hebrew date asks. */
internal fun questionFor(draft: EventDraft): RuleQuestion? = when {
    draft.repeat != "HEBREW_YEARLY" || keepsRule(draft) -> null
    HebrewYearly.asksAdar(draft.date) -> RuleQuestion.ADAR
    HebrewYearly.asksShortMonth(draft.date) -> RuleQuestion.SHORT_MONTH
    else -> null
}

/** Whether [draft] keeps the answer given when it was saved: its date has not changed since. */
internal fun keepsRule(draft: EventDraft): Boolean =
    draft.repeat == "HEBREW_YEARLY" && draft.rule != null && draft.date == draft.savedDate

/** The rule a date needs without a question (Adar I of a leap year), or null. */
internal fun ruleFor(draft: EventDraft): String? =
    if (draft.repeat == "HEBREW_YEARLY") HebrewYearly.ruleOf(draft.date) else null

@Composable
private fun RuleDialog(question: RuleQuestion, onDismiss: () -> Unit, onRule: (String) -> Unit) {
    val options = when (question) {
        RuleQuestion.ADAR -> listOf(
            HebrewYearly.ADAR_I to R.string.event_rule_adar_1,
            HebrewYearly.ADAR_II to R.string.event_rule_adar_2,
            HebrewYearly.BOTH_ADARS to R.string.event_rule_both,
        )

        RuleQuestion.SHORT_MONTH -> listOf(
            HebrewYearly.DAY_29 to R.string.event_rule_29,
            HebrewYearly.NEXT_DAY to R.string.event_rule_next,
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (question ==
                        RuleQuestion.ADAR
                    ) {
                        R.string.event_rule_adar_title
                    } else {
                        R.string.event_rule_short_title
                    },
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item)) {
                options.forEach { (rule, text) ->
                    OutlinedButton(onClick = { onRule(rule) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(text))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.event_cancel)) } },
    )
}

/** The draft by the other calendar: an event by a Hebrew date repeats by it, and one by a Gregorian date by that. */
private fun withBasis(draft: EventDraft, hebrew: Boolean): EventDraft = draft.copy(
    hebrew = hebrew,
    repeat = when {
        hebrew && draft.repeat == "YEARLY" -> "HEBREW_YEARLY"
        !hebrew && draft.repeat == "HEBREW_YEARLY" -> "YEARLY"
        else -> draft.repeat
    },
)

private fun hm(time: LocalTime): String = time.format(HM)

private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val REPEATS = listOf("NONE", "HEBREW_YEARLY", "YEARLY", "WEEKLY")
private const val YEARS_AHEAD = 5
