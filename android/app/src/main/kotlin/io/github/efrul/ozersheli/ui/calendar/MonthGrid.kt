package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import java.time.LocalDate

/** How high a week of a [MonthGrid] is. */
internal enum class GridSize(val week: Dp) {
    REGULAR(66.dp),

    /** On a low screen, so that the list under the month has room. */
    LOW(58.dp),

    /** In the choice of a date, whose days have no marks. */
    CHOICE(47.dp),
}

/**
 * A month from one edge of the screen to the other, for the calendar and for the choice of a date: the days of the week,
 * Shabbat in a column of its own shade, and a week in each row. Every day has the dates of [shown], the month's own
 * calendar in large. [folded] leaves only the week of the [selected] day, and days before [earliest] cannot be chosen.
 */
@Composable
internal fun MonthGrid(
    month: CalendarMonth,
    selected: LocalDate,
    today: LocalDate,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    shown: CalendarDates = CalendarDates.BOTH,
    size: GridSize = GridSize.REGULAR,
    folded: Boolean = false,
    earliest: LocalDate? = null,
) {
    val week = month.weeks.firstOrNull { days -> days.any { it.date == selected } } ?: month.weeks.first()
    WeekFrame(modifier) {
        month.weeks.forEach { days ->
            // Alone, a week has all of its days, also those of the month beside it.
            val alone = folded && days == week
            FoldingWeek(open = !folded || alone, height = size.week) {
                Row {
                    days.forEach { day ->
                        if (day.inMonth || alone) {
                            DayCell(
                                day = day,
                                basis = month.basis,
                                shown = shown,
                                today = day.date == today,
                                selected = day.date == selected,
                                size = size,
                                enabled = earliest == null || !day.date.isBefore(earliest),
                                modifier = Modifier.weight(1f),
                            ) { onSelect(day.date) }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** One week, all of whose [days] are shown, as a [MonthGrid] that is folded to it. */
@Composable
internal fun WeekGrid(
    days: List<CalendarDay>,
    basis: MonthBasis,
    selected: LocalDate,
    today: LocalDate,
    onSelect: (LocalDate) -> Unit,
    shown: CalendarDates,
    size: GridSize,
) = WeekFrame {
    Row(Modifier.height(size.week)) {
        days.forEach { day ->
            DayCell(
                day = day,
                basis = basis,
                shown = shown,
                today = day.date == today,
                selected = day.date == selected,
                size = size,
                enabled = true,
                modifier = Modifier.weight(1f),
            ) { onSelect(day.date) }
        }
    }
}

/** The days of the week over [weeks], and Shabbat in a column of its own shade behind them. */
@Composable
private fun WeekFrame(modifier: Modifier = Modifier, weeks: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shabbat = colors.surfaceContainer
    Column(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val width = (this.size.width - 2 * EDGE.toPx()) / DAYS
                drawRoundRect(
                    color = shabbat,
                    topLeft = Offset(if (rtl) EDGE.toPx() else this.size.width - EDGE.toPx() - width, 0f),
                    size = Size(width, this.size.height),
                    cornerRadius = CornerRadius(DAY_CORNER.toPx()),
                )
            }
            .padding(horizontal = EDGE),
    ) {
        Row(Modifier.height(WEEKDAYS_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
            WEEKDAYS.forEachIndexed { index, letter ->
                val isShabbat = index == WEEKDAYS.lastIndex
                Text(
                    letter,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = rowDetailStyle.copy(
                        fontSize = 14.dp.fixed(),
                        lineHeight = 20.dp.fixed(),
                        fontWeight = if (isShabbat) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (isShabbat) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        weeks()
    }
}

/**
 * A day: a tall tile with the date of the month's own calendar in large, the other one's under it, and small bars for
 * what the day has. The tile is filled strongly when the day is [selected], softly [today], and tinted on a holiday.
 */
@Composable
private fun DayCell(
    day: CalendarDay,
    basis: MonthBasis,
    shown: CalendarDates,
    today: Boolean,
    selected: Boolean,
    size: GridSize,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when {
        selected -> colors.primary to colors.onPrimary
        today -> colors.primaryContainer to colors.onPrimaryContainer
        day.isHoliday -> colors.tertiaryContainer to colors.onTertiaryContainer
        else -> Color.Transparent to colors.onSurface
    }
    val hebrewFirst = shown == CalendarDates.HEBREW || (shown.hasHebrew && basis == MonthBasis.HEBREW)
    val (large, small) = if (hebrewFirst) day.hebrew to day.gregorian else day.gregorian to day.hebrew
    val description = day.description(LocalResources.current)
    // The tile has one size, so the numbers in it do too, whatever the size of the text elsewhere.
    val height = size.week - DAY_GAP * 2
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(DAY_GAP)
            .clip(RoundedCornerShape(DAY_CORNER))
            .background(container)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                this.selected = selected
                if (enabled) {
                    onClick {
                        onClick()
                        true
                    }
                } else {
                    disabled()
                }
            },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            large,
            style = rowTitleStyle.copy(
                fontSize = (height * LARGE).fixed(),
                lineHeight = (height * LARGE * LINE).fixed(),
                fontWeight = FontWeight.Medium,
            ),
            color = content,
            maxLines = 1,
        )
        if (shown == CalendarDates.BOTH) {
            Text(
                small,
                style = rowDetailStyle.copy(
                    fontSize = (height * SMALL).fixed(),
                    lineHeight = (height * SMALL * LINE).fixed(),
                ),
                color = if (container != Color.Transparent) content else colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (size != GridSize.CHOICE) {
            // Kept also on a day with nothing, so that the dates of a week stand in one line.
            Row(
                modifier = Modifier
                    .padding(top = 3.dp)
                    .height(MARK_HEIGHT),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                day.marks.forEach { mark ->
                    Spacer(
                        Modifier
                            .size(width = 10.dp, height = MARK_HEIGHT)
                            .background(if (selected) colors.onPrimary else markColor(mark), CircleShape),
                    )
                }
            }
        }
    }
}

/** A size of text that does not follow the font size of the phone. */
@Composable
private fun Dp.fixed() = with(LocalDensity.current) { toSp() }

@Composable
internal fun markColor(mark: DayMark): Color = when (mark) {
    DayMark.EVENT, DayMark.HEBREW -> MaterialTheme.colorScheme.primary
    DayMark.DEVICE -> MaterialTheme.colorScheme.secondary
    DayMark.REMINDER -> MaterialTheme.colorScheme.tertiary
}

private val WEEKDAYS = listOf("א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "שבת")
private const val DAYS = 7

/** The letters of the days over the weeks. */
internal val WEEKDAYS_HEIGHT = 26.dp

/** The margin at the edges of the screen, which the month reaches. */
private val EDGE = 3.dp
private val DAY_GAP = 1.5.dp
private val DAY_CORNER = 12.dp
private val MARK_HEIGHT = 4.dp

/** The dates' sizes, as parts of the height of a day, and their lines. */
private const val LARGE = 0.36f
private const val SMALL = 0.235f
private const val LINE = 1.12f
