@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupSwitchRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.PanelButtons
import io.github.efrul.ozersheli.ui.common.TOP_BAR_HEIGHT
import io.github.efrul.ozersheli.ui.common.TimeDialog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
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
    var picking by remember { mutableStateOf<Picking?>(null) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(if (draft.id == 0L) R.string.event_new else R.string.event_edit),
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
                        maxLines = 1,
                    )
                },
                expandedHeight = TOP_BAR_HEIGHT,
                navigationIcon = { ActionIcon(OzerIcons.Close, stringResource(R.string.event_close), onClose) },
                actions = {
                    if (onDelete != null) {
                        ActionIcon(OzerIcons.Delete, stringResource(R.string.event_delete), onDelete)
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
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
        ) {
            item(key = "title") { TitleField(draft.title, focus = draft.id == 0L) { onChange(draft.copy(title = it)) } }
            item(key = "when") {
                GroupTitle(stringResource(R.string.event_when))
                BasisChoice(
                    basis = if (draft.hebrew) MonthBasis.HEBREW else MonthBasis.GREGORIAN,
                    onBasis = { onChange(withBasis(draft, it == MonthBasis.HEBREW)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = OzerTheme.spacing.screen)
                        .padding(bottom = 8.dp),
                )
                WhenGroup(draft, context, onChange, onPick = { picking = it })
            }
            item(key = "repeat") {
                GroupTitle(stringResource(R.string.event_repeat))
                FlowRow(
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    REPEATS.forEach { repeat ->
                        FilterPill(
                            label = repeatLabel(repeat) ?: stringResource(R.string.event_repeat_once),
                            selected = draft.repeat == repeat,
                            onClick = { onChange(draft.copy(repeat = repeat)) },
                        )
                    }
                }
            }
            item(key = "saved") { Note(stringResource(R.string.event_saved_in), Modifier.padding(top = 14.dp)) }
        }
    }
    when (picking) {
        Picking.DATE -> DateDialog(draft, context, onDismiss = { picking = null }) {
            picking = null
            onChange(draft.copy(date = it))
        }

        Picking.START -> TimeDialog(
            time = draft.start,
            onTime = {
                picking = null
                onChange(draft.copy(start = it))
            },
            onDismiss = { picking = null },
        )

        Picking.END -> TimeDialog(
            time = draft.end ?: draft.start.plusHours(1),
            onTime = {
                picking = null
                onChange(draft.copy(end = it))
            },
            onDismiss = { picking = null },
            clear = stringResource(R.string.event_no_end),
            onClear = {
                picking = null
                onChange(draft.copy(end = null))
            },
        )

        null -> Unit
    }
    question?.let { asked ->
        RuleDialog(asked, onDismiss = { question = null }) { rule ->
            question = null
            onSave(draft.copy(rule = rule))
        }
    }
}

private enum class Picking { DATE, START, END }

/** The name of the event, in the large field on top; a new event opens with the keyboard on it. */
@Composable
private fun TitleField(title: String, focus: Boolean, onChange: (String) -> Unit) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focus && title.isEmpty()) runCatching { requester.requestFocus() } }
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.event_title)
    val style = rowTitleStyle.copy(fontSize = 18.sp, lineHeight = 24.sp, color = colors.onSurface)
    BasicTextField(
        value = title,
        onValueChange = onChange,
        textStyle = style,
        singleLine = true,
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .focusRequester(requester)
            .semantics { contentDescription = label },
        decorationBox = { field ->
            Box(
                modifier = Modifier
                    .background(colors.surfaceContainerHigh, OzerTheme.shapes.card)
                    .heightIn(min = 60.dp)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (title.isEmpty()) {
                    Text(
                        label,
                        style = style,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics {
                        },
                    )
                }
                field()
            }
        },
    )
}

/** The date in both calendars and how long until it, and the hours, or the whole day. */
@Composable
private fun WhenGroup(
    draft: EventDraft,
    context: EventContext,
    onChange: (EventDraft) -> Unit,
    onPick: (Picking) -> Unit,
) {
    val gregorian = gregorianDate(draft.date)
    val hebrew = stringResource(
        R.string.calendar_hebrew_day,
        HebrewText.weekday(draft.date),
        context.dates.format(draft.date, withYear = true),
    )
    val days = ChronoUnit.DAYS.between(context.today, draft.date).toInt()
    val away = when {
        days == 0 -> stringResource(R.string.event_today)
        days > 0 -> pluralStringResource(R.plurals.event_in_days, days, days)
        else -> pluralStringResource(R.plurals.event_days_ago, -days, -days)
    }
    RowGroup {
        GroupRow(
            title = if (draft.hebrew) hebrew else gregorian,
            detail = "${if (draft.hebrew) gregorian else hebrew} · $away",
            icon = OzerIcons.Month,
            onClick = { onPick(Picking.DATE) },
        )
        GroupSwitchRow(
            title = stringResource(R.string.event_all_day),
            checked = draft.allDay,
            onChange = { onChange(draft.copy(allDay = it)) },
            plainIcon = OzerIcons.Sun,
        )
        if (!draft.allDay) {
            GroupRow(
                title = stringResource(R.string.event_start),
                plainIcon = OzerIcons.Schedule,
                trailing = { Time(hm(draft.start)) },
                onClick = { onPick(Picking.START) },
            )
            GroupRow(
                title = stringResource(R.string.event_end),
                plainIcon = OzerIcons.Schedule,
                trailing = { Time(draft.end?.let(::hm) ?: stringResource(R.string.event_no_end)) },
                onClick = { onPick(Picking.END) },
            )
        }
    }
    val sunset = context.sunset
    if (!draft.allDay && sunset != null && !draft.start.isBefore(sunset)) {
        Note(
            stringResource(
                R.string.event_after_sunset,
                hm(sunset),
                context.dates.format(draft.date.plusDays(1), withYear = false),
                stringResource(R.string.calendar_weekday, HebrewText.weekday(draft.date)),
            ),
            Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun Time(text: String) {
    Text(text, style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = rowDetailStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp),
    )
}

/** Another date: from Android's calendar by a Gregorian date, or by the parts of a Hebrew one. */
@Composable
private fun DateDialog(draft: EventDraft, context: EventContext, onDismiss: () -> Unit, onDate: (LocalDate) -> Unit) {
    if (draft.hebrew) {
        var date by remember { mutableStateOf(draft.date) }
        Panel(
            onDismiss = onDismiss,
            full = true,
            title = stringResource(R.string.calendar_go_to_date_title),
            detail = gregorianDate(date),
            footer = {
                PanelButtons(
                    confirm = stringResource(R.string.event_ok),
                    dismiss = stringResource(R.string.event_cancel),
                    onConfirm = { onDate(date) },
                    onDismiss = onDismiss,
                )
            },
        ) {
            DateParts(
                basis = MonthBasis.HEBREW,
                date = date,
                dates = context.dates,
                onDate = { date = it },
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
            )
        }
        return
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = draft.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val picked = state.selectedDateMillis
                if (picked ==
                    null
                ) {
                    onDismiss()
                } else {
                    onDate(Instant.ofEpochMilli(picked).atZone(ZoneOffset.UTC).toLocalDate())
                }
            }) { Text(stringResource(R.string.event_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.event_cancel)) } },
    ) { DatePicker(state) }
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

private val REPEATS = listOf("NONE", "HEBREW_YEARLY", "YEARLY", "WEEKLY")
