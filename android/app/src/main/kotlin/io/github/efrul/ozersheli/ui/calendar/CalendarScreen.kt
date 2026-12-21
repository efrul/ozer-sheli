@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * What the calendar screen shows: [month], the [selected] day with its Hebrew date ([selectedHebrew]) and its
 * [entries], and [today].
 */
data class CalendarView(
    val month: CalendarMonth,
    val selected: LocalDate,
    val selectedHebrew: String,
    val today: LocalDate,
    val entries: List<DayEntry>,
)

/** What the calendar screen does; each is one tap. */
interface CalendarActions {
    /** Moves [months] months forward (or back) in the calendar of the month view. */
    fun move(months: Int)

    /** Back to the month of today, with today selected. */
    fun today()

    fun basis(basis: MonthBasis)

    fun select(date: LocalDate)

    /** A new event on the selected day. */
    fun add()

    /** Opens a line of the day list: our event in the editor, the phone's in its calendar app, a reminder in its own screen. */
    fun open(entry: DayEntry)
}

/**
 * The calendar (docs/design/screens.md §14, sketch `cal-month`, U21): a month with both dates on every day, by the
 * Gregorian or the Hebrew month, and under it what the selected day has, by time: our events, the phone's calendar,
 * reminders, holidays and fasts, and the start and end of Shabbat.
 */
@Composable
fun CalendarScreen(view: CalendarView, actions: CalendarActions, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val month = view.month
    Scaffold(
        modifier = modifier,
        topBar = {
            OzerTopBar(title = month.title, onBack = onBack, actions = {
                IconButton(onClick = { actions.move(-1) }) {
                    Icon(painterResource(OzerIcons.ChevronStart), stringResource(R.string.calendar_previous))
                }
                IconButton(onClick = { actions.move(1) }) {
                    Icon(painterResource(OzerIcons.Forward), stringResource(R.string.calendar_next))
                }
                IconButton(onClick = actions::today) {
                    Icon(painterResource(OzerIcons.Today), stringResource(R.string.calendar_today))
                }
            })
        },
        floatingActionButton = {
            FloatingActionButton(onClick = actions::add) {
                Icon(painterResource(OzerIcons.Add), stringResource(R.string.calendar_add))
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(
                start = OzerTheme.spacing.screen,
                end = OzerTheme.spacing.screen,
                bottom = FAB_SPACE,
            ),
            verticalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
        ) {
            item(key = "subtitle") {
                Text(
                    month.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item(key = "basis") { BasisRow(month.basis, actions) }
            item(key = "month") { MonthGrid(view, actions) }
            item(key = "day") { DayHeading(view.selected, view.selectedHebrew) }
            if (view.entries.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.calendar_day_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(view.entries, key = { "${it.source}-${it.id}-${it.title}-${it.time}" }) { entry ->
                EntryRow(entry) { actions.open(entry) }
            }
        }
    }
}

@Composable
private fun BasisRow(basis: MonthBasis, actions: CalendarActions) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        MonthBasis.entries.forEachIndexed { index, it ->
            SegmentedButton(
                selected = basis == it,
                onClick = { actions.basis(it) },
                shape = SegmentedButtonDefaults.itemShape(index, MonthBasis.entries.size),
                label = {
                    Text(
                        stringResource(
                            if (it == MonthBasis.GREGORIAN) R.string.calendar_gregorian else R.string.calendar_hebrew,
                        ),
                        maxLines = 1,
                    )
                },
            )
        }
    }
}

@Composable
private fun MonthGrid(view: CalendarView, actions: CalendarActions) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var dragged = 0f
    Column(
        modifier = Modifier.pointerInput(view.month.anchor) {
            detectHorizontalDragGestures(
                onDragStart = { dragged = 0f },
                onDragEnd = {
                    // Swiping toward the start of the line goes on to the next month, as a page turns.
                    val towardEnd = if (rtl) dragged < 0 else dragged > 0
                    if (kotlin.math.abs(dragged) > SWIPE.toPx()) actions.move(if (towardEnd) -1 else 1)
                },
                onHorizontalDrag = { _, amount -> dragged += amount },
            )
        },
        verticalArrangement = Arrangement.spacedBy(DAY_GAP),
    ) {
        Row(Modifier.fillMaxWidth()) {
            view.month.weeks.first().forEach { day ->
                Text(
                    WEEKDAY_LETTERS[day.date.dayOfWeek.value % 7],
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        view.month.weeks.forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DAY_GAP)) {
                week.forEach { day ->
                    DayCell(
                        day = day,
                        basis = view.month.basis,
                        today = day.date == view.today,
                        selected = day.date == view.selected,
                        modifier = Modifier.weight(1f),
                    ) { actions.select(day.date) }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    day: CalendarDay,
    basis: MonthBasis,
    today: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val background = when {
        selected -> colors.primary
        day.isShabbat -> colors.surfaceContainerHigh
        else -> Color.Transparent
    }
    val content = if (selected) colors.onPrimary else colors.onSurface
    val (large, small) = if (basis == MonthBasis.GREGORIAN) day.gregorian to day.hebrew else day.hebrew to day.gregorian
    val description = dayDescription(day)
    Box(
        modifier = modifier
            .heightIn(min = DAY_HEIGHT)
            .background(background, MaterialTheme.shapes.medium)
            .then(
                if (today &&
                    !selected
                ) {
                    Modifier.border(BorderStroke(2.dp, colors.primary), MaterialTheme.shapes.medium)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .alpha(if (day.inMonth) 1f else OUTSIDE_ALPHA)
            .clearAndSetSemantics {
                contentDescription = description
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(large, style = MaterialTheme.typography.titleMedium, color = content, maxLines = 1)
            Text(
                small,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                maxLines = 1,
            )
            Row(Modifier.height(DOT_ROW), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                day.marks.forEach { mark ->
                    val color = when {
                        selected -> colors.onPrimary
                        mark == DayMark.HEBREW -> colors.tertiary
                        else -> colors.primary
                    }
                    Box(
                        Modifier
                            .padding(top = 2.dp)
                            .size(DOT)
                            .background(color, CircleShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun dayDescription(day: CalendarDay): String {
    val date = stringResource(R.string.calendar_day_description, gregorianDay(day.date), day.hebrew)
    if (day.marks.isEmpty()) return date
    return date + ", " + pluralStringResource(R.plurals.calendar_marks, day.marks.size, day.marks.size)
}

@Composable
private fun DayHeading(date: LocalDate, hebrew: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = OzerTheme.spacing.item)
            .semantics(mergeDescendants = true) { heading() },
    ) {
        Text(
            gregorianDay(date),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            hebrew,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EntryRow(entry: DayEntry, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bar = if (entry.hebrew || entry.source == EntrySource.HOLIDAY) colors.tertiary else colors.primary
    Surface(
        onClick = onClick,
        enabled = entry.source != EntrySource.HOLIDAY && entry.source != EntrySource.SHABBAT,
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = ROW_HEIGHT)
                .padding(OzerTheme.spacing.item),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .heightIn(min = 40.dp)
                    .background(bar, MaterialTheme.shapes.small),
            )
            Text(
                entry.time?.let(::hm) ?: stringResource(R.string.calendar_all_day),
                style = if (entry.time !=
                    null
                ) {
                    MaterialTheme.typography.titleMedium
                } else {
                    MaterialTheme.typography.bodyMedium
                },
                fontWeight = if (entry.time != null) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
            )
            Column(Modifier.weight(1f)) {
                Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                Text(
                    sourceLine(entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** "היומן שלי · כל שנה, בעברי", "עד 17:09", "יומן המכשיר". */
@Composable
private fun sourceLine(entry: DayEntry): String {
    val source = when (entry.source) {
        EntrySource.OURS -> stringResource(R.string.calendar_source_ours)
        EntrySource.DEVICE -> stringResource(R.string.calendar_source_device)
        EntrySource.REMINDER -> stringResource(R.string.calendar_source_reminder)
        EntrySource.HOLIDAY -> stringResource(R.string.calendar_source_holiday)
        EntrySource.SHABBAT -> null
    }
    val repeat = entry.repeat?.let { repeatLabel(it) }
    val until = entry.until?.let { stringResource(R.string.calendar_until, hm(it)) }
    return listOfNotNull(until, source, repeat).joinToString(" · ")
}

@Composable
internal fun repeatLabel(repeat: String): String? = when (repeat) {
    "DAILY" -> stringResource(R.string.calendar_repeat_daily)
    "WEEKLY" -> stringResource(R.string.calendar_repeat_weekly)
    "MONTHLY" -> stringResource(R.string.calendar_repeat_monthly)
    "YEARLY" -> stringResource(R.string.calendar_repeat_yearly)
    "HEBREW_YEARLY" -> stringResource(R.string.calendar_repeat_hebrew_yearly)
    else -> null
}

/** "יום ראשון, 20 בדצמבר". */
@Composable
internal fun gregorianDay(date: LocalDate): String =
    stringResource(R.string.calendar_day, HebrewText.weekday(date), date.dayOfMonth, monthName(date))

/** "יום ראשון, 20 בדצמבר 2026". */
@Composable
internal fun gregorianDate(date: LocalDate): String =
    stringResource(R.string.calendar_date, HebrewText.weekday(date), date.dayOfMonth, monthName(date), date.year)

internal fun monthName(date: LocalDate): String = date.month.getDisplayName(TextStyle.FULL_STANDALONE, HEBREW)

private fun hm(time: LocalTime): String = time.format(HM)

private val HEBREW = Locale.forLanguageTag("he")
private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val WEEKDAY_LETTERS = listOf("א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "ש׳")
private val DAY_HEIGHT = 56.dp
private val DAY_GAP = 4.dp
private val DOT = 5.dp
private val DOT_ROW = 7.dp
private val ROW_HEIGHT = 64.dp
private val SWIPE = 48.dp
private val FAB_SPACE = 96.dp
private const val OUTSIDE_ALPHA = 0.45f
