package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.HebrewDateParts
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.ui.common.OzerMenu
import io.github.efrul.ozersheli.ui.common.PanelButtons
import java.time.LocalDate
import java.time.YearMonth

/**
 * The choice that the calendar's title opens, right under it: by the Hebrew or the Gregorian month, the year, one of
 * its months, or a date ([DateChoice]). [onPick] gets the day to go to: the first of the month, or today when it is in
 * it.
 */
@Composable
internal fun MonthPicker(
    view: CalendarView,
    onBasis: (MonthBasis) -> Unit,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val basis = view.month.basis
    val dates = view.dates
    var year by rememberSaveable(basis, view.month.anchor) {
        mutableIntStateOf(CalendarModel.year(basis, view.month.anchor))
    }
    var byDate by rememberSaveable { mutableStateOf(false) }
    TopPanel(onDismiss, stringResource(R.string.calendar_pick)) {
        if (byDate) {
            DateChoice(basis, view.selected, dates, onBasis, onPick, onCancel = onDismiss)
            return@TopPanel
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasisChoice(basis, onBasis, Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .weight(1.05f)
                    .height(CHOICE_HEIGHT)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { year-- }, modifier = Modifier.width(38.dp)) {
                    Icon(painterResource(OzerIcons.ChevronStart), stringResource(R.string.calendar_previous_year))
                }
                Text(
                    CalendarModel.yearTitle(basis, year, dates),
                    style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { year++ }, modifier = Modifier.width(38.dp)) {
                    Icon(painterResource(OzerIcons.Forward), stringResource(R.string.calendar_next_year))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            CalendarModel.months(basis, year, dates).chunked(MONTHS_IN_ROW).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    row.forEach { month ->
                        MonthTile(month, chosen = month.first == view.month.anchor, Modifier.weight(1f)) {
                            val holdsToday = view.today in CalendarModel.range(basis, month.first)
                            onPick(if (holdsToday) view.today else month.first)
                        }
                    }
                    // The thirteenth month of a leap year stands alone in its row.
                    repeat(MONTHS_IN_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Surface(
            onClick = { byDate = true },
            shape = OzerTheme.shapes.button,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .semantics { role = Role.Button },
        ) {
            Row(
                modifier = Modifier.heightIn(min = 50.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
            ) {
                Icon(painterResource(OzerIcons.Month), contentDescription = null, modifier = Modifier.size(20.dp))
                Text(
                    stringResource(R.string.calendar_go_to_date),
                    style = rowTitleStyle.copy(fontWeight = FontWeight.Medium),
                )
            }
        }
    }
}

/** A panel that opens under the top bar, over a dimmed screen; a tap outside it closes it. */
@Composable
private fun TopPanel(onDismiss: () -> Unit, title: String, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = null, indication = null, onClick = onDismiss)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp)
                .padding(top = 56.dp, bottom = 10.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    // A tap between the buttons stays in the panel.
                    .clickable(interactionSource = null, indication = null, enabled = true, onClick = {})
                    .semantics { paneTitle = title },
            ) {
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                ) { content() }
            }
        }
    }
}

/** Hebrew or Gregorian, side by side. */
@Composable
internal fun BasisChoice(basis: MonthBasis, onBasis: (MonthBasis) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .height(CHOICE_HEIGHT)
            .background(colors.surfaceContainerHigh, CircleShape)
            .padding(4.dp),
    ) {
        listOf(
            MonthBasis.HEBREW to R.string.event_hebrew,
            MonthBasis.GREGORIAN to R.string.event_gregorian,
        ).forEach { (value, label) ->
            val chosen = value == basis
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(if (chosen) colors.primary else colors.primary.copy(alpha = 0f))
                    .clickable(role = Role.Tab) { onBasis(value) }
                    .semantics { selected = chosen },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(label),
                    style = rowTitleStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    color = if (chosen) colors.onPrimary else colors.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MonthTile(month: MonthOption, chosen: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = if (chosen) CircleShape else RoundedCornerShape(16.dp),
        color = if (chosen) colors.primary else colors.surfaceContainer,
        contentColor = if (chosen) colors.onPrimary else colors.onSurface,
        modifier = modifier.semantics {
            role = Role.Button
            selected = chosen
        },
    ) {
        Column(
            modifier = Modifier
                .heightIn(min = 52.dp)
                .padding(horizontal = 4.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(month.name, style = rowTitleStyle.copy(fontSize = 14.sp, lineHeight = 17.sp), maxLines = 1)
            Text(
                month.other,
                style = rowDetailStyle.copy(fontSize = 11.sp, lineHeight = 14.sp),
                color = if (chosen) colors.onPrimary else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Goes to a date, by its day, month and year in either calendar; the date in the other calendar shows under them. */
@Composable
private fun DateChoice(
    basis: MonthBasis,
    start: LocalDate,
    dates: HebrewDates,
    onBasis: (MonthBasis) -> Unit,
    onPick: (LocalDate) -> Unit,
    onCancel: () -> Unit,
) {
    var date by rememberSaveable { mutableStateOf(start) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.calendar_go_to_date),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
            modifier = Modifier
                .padding(start = 6.dp, top = 4.dp)
                .semantics { heading() },
        )
        BasisChoice(basis, onBasis, Modifier.fillMaxWidth())
        DateParts(basis, date, dates, onDate = { date = it })
        Column(Modifier.padding(horizontal = 6.dp)) {
            Text(
                if (basis == MonthBasis.HEBREW) {
                    gregorianDate(date)
                } else {
                    stringResource(
                        R.string.calendar_hebrew_day,
                        HebrewText.weekday(date),
                        dates.format(date, withYear = true),
                    )
                },
                style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold),
            )
            dates.holiday(date)?.let {
                Text(it, style = rowDetailStyle, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        PanelButtons(
            confirm = stringResource(R.string.calendar_go),
            dismiss = stringResource(R.string.event_cancel),
            onConfirm = { onPick(date) },
            onDismiss = onCancel,
            inset = false,
        )
    }
}

/** The day, the month and the year of [date] in the calendar of [basis], each a menu of its own. */
@Composable
internal fun DateParts(
    basis: MonthBasis,
    date: LocalDate,
    dates: HebrewDates,
    onDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val day = Modifier.weight(1f)
        val month = Modifier.weight(1.45f)
        val year = Modifier.weight(1.3f)
        if (basis == MonthBasis.HEBREW) {
            val parts = HebrewDateParts.of(date)
            PartMenu(
                label = stringResource(R.string.event_day),
                options = (1..HebrewDateParts.daysIn(parts.year, parts.month)).map { it to dates.number(it) },
                chosen = parts.day,
                modifier = day,
            ) { onDate(parts.copy(day = it).date) }
            PartMenu(
                label = stringResource(R.string.event_month),
                options = HebrewDateParts.months(parts.year).map {
                    it to HebrewDateParts.monthName(parts.year, it, dates)
                },
                chosen = parts.month,
                modifier = month,
            ) { onDate(parts.copy(month = it).date) }
            PartMenu(
                label = stringResource(R.string.event_year),
                options = years(parts.year).map { it to dates.year(it) },
                chosen = parts.year,
                modifier = year,
            ) { chosen ->
                // A month that the other year lacks (Adar II) becomes its Adar.
                val kept = if (parts.month in HebrewDateParts.months(chosen)) parts.month else HebrewYearly.ADAR
                onDate(parts.copy(month = kept, year = chosen).date)
            }
        } else {
            val of = YearMonth.from(date)
            PartMenu(
                label = stringResource(R.string.event_day),
                options = (1..of.lengthOfMonth()).map { it to it.toString() },
                chosen = date.dayOfMonth,
                modifier = day,
            ) { onDate(date.withDayOfMonth(it)) }
            PartMenu(
                label = stringResource(R.string.event_month),
                options = (1..12).map { it to monthName(LocalDate.of(date.year, it, 1)) },
                chosen = date.monthValue,
                modifier = month,
            ) { onDate(date.withMonth(it)) }
            PartMenu(
                label = stringResource(R.string.event_year),
                options = years(date.year).map { it to it.toString() },
                chosen = date.year,
                modifier = year,
            ) { onDate(date.withYear(it)) }
        }
    }
}

private fun years(year: Int) = (year - YEARS_BACK)..(year + YEARS_AHEAD)

@Composable
private fun PartMenu(
    label: String,
    options: List<Pair<Int, String>>,
    chosen: Int,
    modifier: Modifier = Modifier,
    onPick: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val value = options.firstOrNull { it.first == chosen }?.second.orEmpty()
    Box(modifier) {
        Surface(
            onClick = { open = true },
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.semantics {
                role = Role.DropdownList
                contentDescription = "$label: $value"
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    label,
                    style = rowDetailStyle.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(value, style = rowTitleStyle.copy(fontWeight = FontWeight.Medium), maxLines = 1)
            }
        }
        // Opens where the chosen one is, and not at the top of a hundred years.
        val item = with(LocalDensity.current) { MENU_ITEM.roundToPx() }
        val scroll = rememberScrollState()
        LaunchedEffect(open) {
            if (open) scroll.scrollTo((options.indexOfFirst { it.first == chosen } - 2).coerceAtLeast(0) * item)
        }
        OzerMenu(
            open = open,
            onDismiss = { open = false },
            modifier = Modifier.heightIn(max = 300.dp),
            scrollState = scroll,
        ) {
            options.forEach { (key, text) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text,
                            fontWeight = if (key == chosen) FontWeight.Bold else null,
                            color = if (key ==
                                chosen
                            ) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    },
                    onClick = {
                        open = false
                        onPick(key)
                    },
                    modifier = Modifier.height(MENU_ITEM),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                )
            }
        }
    }
}

private val CHOICE_HEIGHT = 46.dp
private val MENU_ITEM = 48.dp
private const val MONTHS_IN_ROW = 3
private const val YEARS_BACK = 60
private const val YEARS_AHEAD = 30
