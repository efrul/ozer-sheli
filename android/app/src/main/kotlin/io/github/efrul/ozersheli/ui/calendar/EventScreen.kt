@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupFieldRow
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupSwitchRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.AlertPanel
import io.github.efrul.ozersheli.ui.common.AlertStylePanel
import io.github.efrul.ozersheli.ui.common.AlertStyleRow
import io.github.efrul.ozersheli.ui.common.BarTitle
import io.github.efrul.ozersheli.ui.common.FreeLine
import io.github.efrul.ozersheli.ui.common.FreeTitleField
import io.github.efrul.ozersheli.ui.common.HoursDialog
import io.github.efrul.ozersheli.ui.common.LeaveDialog
import io.github.efrul.ozersheli.ui.common.LocalAlertStyle
import io.github.efrul.ozersheli.ui.common.TOP_BAR_HEIGHT
import io.github.efrul.ozersheli.ui.common.alertText
import io.github.efrul.ozersheli.ui.common.dayAlertText
import io.github.efrul.ozersheli.ui.common.typingArea
import io.github.efrul.ozersheli.ui.navigation.rememberLinkWaits
import java.io.Serializable
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * What the new event screen knows about [EventDraft.date]: [today], the [sunset] of that day (null when unknown), and
 * the Hebrew calendar of the place ([dates]). And when the settings say that a new event alerts ([usual], in minutes
 * before it; null for never).
 */
data class EventContext(
    val today: LocalDate,
    val sunset: LocalTime?,
    val dates: HebrewDates,
    val usual: Int? = CalendarSettings.DEFAULT_ALERT,
)

/**
 * A new event, or one to change (docs/design/screens.md §14, sketches `cal-add` and `cal-add-2`, U22): a name, which
 * calendar the date is chosen by, the date, the time or all day, the repeat, the alerts, a place and a note. The name
 * of a new one may say the rest too, typed or dictated ([line]), and [draft] is then with what it said. By a Hebrew date the
 * Gregorian day shows at once, with how long until it, and a time after sunset says that the Hebrew date has already
 * turned. A date not in every year (Adar, the 30th of a short month) asks once, when it is saved, what happens in other
 * years. Leaving it when it is [changed] asks first, also for a screen that is opened from outside.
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
    changed: Boolean = false,
    line: FreeLine = FreeLine(draft.title),
) {
    var question by rememberSaveable { mutableStateOf<RuleQuestion?>(null) }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    // The alert being chosen: one that is there, or a new one (null).
    var alerting by rememberSaveable { mutableStateOf<Alerting?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val complete = draft.title.isNotBlank()
    val save: () -> Unit = {
        val asked = questionFor(draft)
        when {
            asked != null -> question = asked
            keepsRule(draft) -> onSave(draft)
            else -> onSave(draft.copy(rule = ruleFor(draft)))
        }
    }
    val forgetLink = rememberLinkWaits(changed) { leaving = true }
    val close: () -> Unit = {
        forgetLink()
        if (changed) leaving = true else onClose()
    }
    BackHandler(enabled = changed, onBack = close)
    if (leaving) {
        LeaveDialog(
            title = stringResource(R.string.event_leave_title),
            onSave = {
                leaving = false
                save()
            },
            onDiscard = {
                leaving = false
                onClose()
            },
            onDismiss = {
                leaving = false
                forgetLink()
            },
            canSave = complete,
        )
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    BarTitle(
                        stringResource(if (draft.id == 0L) R.string.event_new else R.string.event_edit),
                        crowded = onDelete != null,
                    )
                },
                expandedHeight = TOP_BAR_HEIGHT,
                navigationIcon = { ActionIcon(OzerIcons.Close, stringResource(R.string.event_close), close) },
                actions = {
                    if (onDelete != null) {
                        ActionIcon(OzerIcons.Delete, stringResource(R.string.event_delete), onDelete)
                    }
                    Button(
                        onClick = save,
                        enabled = complete,
                        modifier = Modifier.padding(end = OzerTheme.spacing.item),
                    ) { Text(stringResource(R.string.event_save)) }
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
            item(key = "title") {
                FreeTitleField(
                    line = line,
                    label = stringResource(R.string.event_title),
                    onChange = { onChange(draft.copy(title = it)) },
                    focus = draft.id == 0L,
                    hint = stringResource(R.string.event_free_text).takeIf { draft.id == 0L },
                )
            }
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
            item(key = "alerts") {
                GroupTitle(stringResource(R.string.alerts_title))
                AlertsGroup(
                    draft = draft,
                    onAlert = { alerting = Alerting(it) },
                    onStyle = { picking = Picking.STYLE },
                )
            }
            item(key = "details") {
                GroupTitle(stringResource(R.string.event_details))
                RowGroup {
                    GroupFieldRow(
                        value = draft.place,
                        label = stringResource(R.string.event_place),
                        onChange = { onChange(draft.copy(place = it)) },
                        plainIcon = OzerIcons.Place,
                        singleLine = true,
                    )
                    GroupFieldRow(
                        value = draft.note,
                        label = stringResource(R.string.event_note),
                        onChange = { onChange(draft.copy(note = it)) },
                        plainIcon = OzerIcons.Text,
                    )
                }
            }
            item(key = "saved") { Note(stringResource(R.string.event_saved_in), Modifier.padding(top = 14.dp)) }
        }
    }
    when (picking) {
        Picking.DATE -> DatePanel(
            start = draft.date,
            today = context.today,
            asking = DateAsking(context.dates, draft.hebrew),
            onDate = {
                picking = null
                onChange(draft.copy(date = it))
            },
            onDismiss = { picking = null },
            onBasis = { onChange(withBasis(draft, it)) },
        )

        Picking.START, Picking.END -> HoursDialog(
            start = picking == Picking.START,
            from = draft.start,
            to = draft.end ?: draft.start.plusHours(1),
            onFrom = { onChange(startingAt(draft, it)) },
            onTo = {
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

        Picking.STYLE -> AlertStylePanel(
            chosen = draft.alertStyle,
            usual = LocalAlertStyle.current,
            onPick = {
                picking = null
                onChange(draft.copy(alertStyle = it))
            },
            onDismiss = { picking = null },
        )

        null -> Unit
    }
    alerting?.let { alert ->
        AlertPanel(
            title = stringResource(if (alert.old == null) R.string.alert_add else R.string.alert_when),
            chosen = alert.old,
            onPick = {
                alerting = null
                onChange(draft.copy(alerts = draft.alerts.withAlert(alert.old, it)))
            },
            onDismiss = { alerting = null },
            allDay = draft.allDay,
            beside = draft.alerts.filter { it != alert.old }.takeIf { alert.old == null },
        )
    }
    question?.let { asked ->
        val stay = {
            question = null
            forgetLink()
        }
        RuleDialog(asked, onDismiss = stay) { rule ->
            question = null
            onSave(draft.copy(rule = rule))
        }
    }
}

private enum class Picking { DATE, START, END, STYLE }

/** The alert whose time is being chosen: [old] is the one that changes, or null for one more. */
private data class Alerting(val old: Int?) : Serializable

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
            onChange = { onChange(forWholeDay(draft, it, context.usual)) },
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

/** The alerts of the event, each a row that changes it, one more, and how they come. */
@Composable
private fun AlertsGroup(draft: EventDraft, onAlert: (Int?) -> Unit, onStyle: () -> Unit) {
    RowGroup {
        draft.alerts.forEach { minutes ->
            GroupRow(
                title = if (draft.allDay) dayAlertText(minutes) else alertText(minutes),
                plainIcon = OzerIcons.Notifications,
                onClick = { onAlert(minutes) },
            )
        }
        if (draft.alerts.size < MOST_ALERTS) {
            GroupRow(
                title = stringResource(if (draft.alerts.isEmpty()) R.string.alert_add else R.string.alert_add_more),
                plainIcon = OzerIcons.Add,
                tone = RowTone.ACTION,
                onClick = { onAlert(null) },
            )
        }
        if (draft.alerts.isNotEmpty()) AlertStyleRow(draft.alertStyle, onStyle)
    }
}

/** More alerts than these before one event only fill the shade. */
private const val MOST_ALERTS = 5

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

private val REPEATS = listOf(
    "NONE",
    "DAILY",
    "WEEKLY",
    "MONTHLY",
    "MONTH_END",
    "HEBREW_MONTHLY",
    "HEBREW_MONTH_END",
    "HEBREW_YEARLY",
    "YEARLY",
)
