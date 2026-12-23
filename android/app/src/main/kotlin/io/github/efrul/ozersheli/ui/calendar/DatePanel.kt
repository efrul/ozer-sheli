package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.PanelButtons
import io.github.efrul.ozersheli.ui.common.StepLabels
import io.github.efrul.ozersheli.ui.common.StepPill
import java.time.LocalDate
import kotlin.math.abs

/** How the app asks for a date: the Hebrew calendar of the place ([dates]), and whether it is the one to choose by first. */
data class DateAsking(val dates: HebrewDates = HebrewDates(), val hebrew: Boolean = true)

/** What the settings say of it, for every screen of the app ([rememberDateAsking]). */
val LocalDateAsking = compositionLocalOf { DateAsking() }

/** The calendar that the settings say to choose a date by, at the place of the zmanim. */
@Composable
internal fun rememberDateAsking(graph: AppGraph): DateAsking {
    val asking by produceState(DateAsking()) {
        val dates = HebrewDates(graph.zmanimPlace().inIsrael)
        graph.settings.calendar.collect { value = DateAsking(dates, it.pickHebrew) }
    }
    return asking
}

/**
 * The choice of a date, the same one wherever the app asks for a date (docs/design/screens.md §14.1): the date chosen in
 * both calendars, the calendar it is chosen by, and its month with both dates on every day. The month's title goes a
 * month back and forward, and a tap on it turns the days into a day, a month and a year, for a date far away.
 *
 * It opens on [start], by the calendar that [asking] says. [onBasis] hears of a change of the calendar, for a screen
 * that keeps it; the date itself is only given to [onDate] by "אישור". Nothing before [earliest] can be chosen.
 */
@Composable
internal fun DatePanel(
    start: LocalDate,
    today: LocalDate,
    onDate: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    asking: DateAsking = LocalDateAsking.current,
    onBasis: (hebrew: Boolean) -> Unit = {},
    earliest: LocalDate? = null,
) {
    val dates = asking.dates
    var basis by rememberSaveable { mutableStateOf(if (asking.hebrew) MonthBasis.HEBREW else MonthBasis.GREGORIAN) }
    var date by rememberSaveable { mutableStateOf(start) }
    var anchor by rememberSaveable { mutableStateOf(start) }
    var byParts by rememberSaveable { mutableStateOf(false) }
    val month = remember(basis, anchor, dates) { CalendarModel.month(basis, anchor, dates) }
    val inHebrew = stringResource(
        R.string.calendar_hebrew_day,
        HebrewText.weekday(date),
        dates.format(date, withYear = true),
    )
    val byHebrew = basis == MonthBasis.HEBREW
    val other = if (byHebrew) "${HebrewText.date(date)} ${date.year}" else dates.format(date, withYear = true)
    val pane = stringResource(R.string.calendar_go_to_date_title)
    Panel(
        onDismiss = onDismiss,
        modifier = Modifier.semantics { paneTitle = pane },
        full = true,
        title = if (byHebrew) inHebrew else gregorianDate(date),
        detail = listOfNotNull(other, dates.holiday(date)).joinToString(" · "),
        footer = {
            PanelButtons(
                confirm = stringResource(R.string.event_ok),
                dismiss = stringResource(R.string.event_cancel),
                onConfirm = { onDate(date) },
                onDismiss = onDismiss,
                enabled = earliest == null || !date.isBefore(earliest),
            )
        },
    ) {
        val inset = Modifier.padding(horizontal = OzerTheme.spacing.screen)
        BasisChoice(
            basis = basis,
            onBasis = {
                basis = it
                anchor = date
                onBasis(it == MonthBasis.HEBREW)
            },
            modifier = inset.fillMaxWidth(),
        )
        StepPill(
            title = month.title,
            subtitle = month.subtitle,
            labels = StepLabels(
                pick = stringResource(R.string.calendar_by_parts),
                previous = stringResource(R.string.calendar_previous),
                next = stringResource(R.string.calendar_next),
            ),
            onPick = {
                byParts = !byParts
                anchor = date
            },
            onStep = { forward ->
                anchor = CalendarModel.move(basis, anchor, if (forward) 1 else -1)
                // The parts always say the date that is chosen, so there a step changes it.
                if (byParts) date = anchor
            },
            modifier = inset.padding(vertical = 8.dp),
        )
        if (byParts) {
            DateParts(
                basis = basis,
                date = date,
                dates = dates,
                onDate = {
                    date = it
                    anchor = it
                },
                modifier = inset,
            )
        } else {
            MonthGrid(
                month = month,
                selected = date,
                today = today,
                onSelect = { date = it },
                modifier = Modifier.sideSwipe { forward ->
                    anchor = CalendarModel.move(basis, anchor, if (forward) 1 else -1)
                },
                size = GridSize.CHOICE,
                earliest = earliest,
            )
        }
    }
}

/** A sideways swipe goes on or back, as a page turns: toward the start of the line is forward. */
@Composable
private fun Modifier.sideSwipe(onStep: (forward: Boolean) -> Unit): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val step by rememberUpdatedState(onStep)
    return pointerInput(rtl) {
        var moved = 0f
        detectHorizontalDragGestures(
            onDragStart = { moved = 0f },
            onDragEnd = { if (abs(moved) > SIDE_SWIPE.toPx()) step(if (rtl) moved > 0 else moved < 0) },
            onHorizontalDrag = { _, amount -> moved += amount },
        )
    }
}

private val SIDE_SWIPE = 48.dp
