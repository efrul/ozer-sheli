package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.StepBar
import io.github.efrul.ozersheli.ui.common.StepLabels
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/**
 * What the calendar screen shows: [month], the [selected] day, what each day has ([entries]), and [today]. The months
 * beside it are [months], by their place ([CalendarModel.page]). [dates] is the Hebrew calendar of the place, in Israel
 * or abroad, and [shown] which of the two calendars the days have.
 */
data class CalendarView(
    val month: CalendarMonth,
    val selected: LocalDate,
    val today: LocalDate,
    val entries: (LocalDate) -> List<DayEntry>,
    val dates: HebrewDates = HebrewDates(),
    val shown: CalendarDates = CalendarDates.BOTH,
    val months: (page: Int) -> CalendarMonth = {
        CalendarModel.month(month.basis, CalendarModel.at(month.basis, it), dates)
    },
) {
    /** The place of [month] among the months. */
    val page: Int = CalendarModel.page(month.basis, month.anchor)

    fun monthAt(page: Int): CalendarMonth = if (page == this.page) month else months(page)

    /** The week that begins on [sunday], which may have days of two months. */
    fun week(sunday: LocalDate): List<CalendarDay> {
        val days = List(DAYS_IN_WEEK) { sunday.plusDays(it.toLong()) }
        val of = days.map { CalendarModel.page(month.basis, it) }.distinct().map { monthAt(it) }
        return days.map { date ->
            of.firstNotNullOf { month -> month.weeks.flatten().firstOrNull { it.date == date && it.inMonth } }
        }
    }

    private companion object {
        const val DAYS_IN_WEEK = 7
    }
}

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

    /** The zmanim of the selected day. */
    fun zmanim()

    /** What the calendar shows, in the settings. */
    fun settings()
}

/**
 * The calendar (docs/design/screens.md §14, U21): a month with both dates on every day, by the Hebrew or the Gregorian
 * month, and under it what the selected day has, by time: our events, the phone's calendar and reminders. The title
 * goes a month back and forward, and opens the choice of a year, a month or a date. The month folds into one week when
 * the list is scrolled, and the day's zmanim have a button of their own. "+" opens a new event on the selected day.
 *
 * The month, the week and the day under it turn with the finger, each to the one beside it.
 */
@Composable
fun CalendarScreen(view: CalendarView, actions: CalendarActions, onBack: () -> Unit, modifier: Modifier = Modifier) {
    var folded by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val months = rememberPages(view.month.basis, view.page) { actions.move(it - view.page) }
    val days = rememberPages(null, dayPage(view.selected)) { actions.select(dayAt(it)) }
    Scaffold(
        modifier = modifier,
        topBar = { MonthBar(view, months, actions, onBack, onPick = { picking = true }) },
        floatingActionButton = {
            FloatingActionButton(onClick = actions::add, shape = RoundedCornerShape(18.dp)) {
                Icon(painterResource(OzerIcons.Add), contentDescription = stringResource(R.string.calendar_add))
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            MonthCard(view, months, actions, folded, onFold = { folded = it })
            HorizontalPager(days, Modifier.fillMaxSize(), verticalAlignment = Alignment.Top) { page ->
                DayPage(remember(page) { dayAt(page) }, view, actions, folded, onFold = { folded = it })
            }
        }
    }
    if (picking) {
        MonthPicker(
            view = view,
            onBasis = actions::basis,
            onPick = {
                picking = false
                folded = false
                actions.select(it)
            },
            onSettings = {
                picking = false
                actions.settings()
            },
            onDismiss = { picking = false },
        )
    }
}

/** What [day] has, under its dates; the month over it folds when this is scrolled. */
@Composable
private fun DayPage(
    day: LocalDate,
    view: CalendarView,
    actions: CalendarActions,
    folded: Boolean,
    onFold: (Boolean) -> Unit,
) {
    val list = rememberLazyListState()
    val fold = rememberFoldConnection(folded, { list.canScrollBackward }, onFold)
    val entries = remember(day, view.entries) { view.entries(day) }
    LazyColumn(
        state = list,
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(fold),
        // The last row can be scrolled above the button.
        contentPadding = PaddingValues(bottom = 88.dp),
    ) {
        item(key = "day") { DayLine(day, view, actions) }
        item(key = "entries") {
            RowGroup {
                if (entries.isEmpty()) {
                    GroupRow(
                        title = stringResource(R.string.calendar_day_empty),
                        icon = OzerIcons.Event,
                        faded = true,
                    )
                }
                entries.forEach { EntryRow(it) { actions.open(it) } }
            }
        }
    }
}

/** Folds the month when the list under it is pushed up, and opens it again when the list is pulled down past its top. */
@Composable
private fun rememberFoldConnection(
    folded: Boolean,
    scrolled: () -> Boolean,
    onFold: (Boolean) -> Unit,
): NestedScrollConnection {
    val isFolded by rememberUpdatedState(folded)
    val change by rememberUpdatedState(onFold)
    val isScrolled by rememberUpdatedState(scrolled)
    val threshold = with(LocalDensity.current) { FOLD_AFTER.toPx() }
    var pulled by remember { mutableFloatStateOf(0f) }
    return remember(threshold) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                // A change of direction starts the count again.
                pulled = if (pulled * available.y < 0) available.y else pulled + available.y
                if (!isFolded && pulled < -threshold) {
                    pulled = 0f
                    change(true)
                    return available
                }
                if (isFolded && pulled > threshold && !isScrolled()) {
                    pulled = 0f
                    change(false)
                    return available
                }
                return Offset.Zero
            }
        }
    }
}

/**
 * The title: the month shown in both calendars between arrows to the months around it; a tap opens the choice. While
 * [months] turn it is already of the one that takes up most of the screen.
 */
@Composable
private fun MonthBar(
    view: CalendarView,
    months: PagerState,
    actions: CalendarActions,
    onBack: () -> Unit,
    onPick: () -> Unit,
) {
    val month = remember(view, months.currentPage) { view.monthAt(months.currentPage) }
    StepBar(
        title = month.title,
        subtitle = month.subtitle.takeIf { view.shown == CalendarDates.BOTH },
        labels = StepLabels(
            pick = stringResource(R.string.calendar_pick),
            previous = stringResource(R.string.calendar_previous),
            next = stringResource(R.string.calendar_next),
        ),
        onPick = onPick,
        onStep = { forward -> actions.move(if (forward) 1 else -1) },
        onBack = onBack,
    ) {
        ActionIcon(OzerIcons.Today, stringResource(R.string.calendar_today), onClick = actions::today)
    }
}

/**
 * The [months] ([MonthGrid]) and the handle under them, by which the month folds to the week of the selected day and
 * opens, as it does when it is pushed up or pulled down. Folded, it is the weeks that turn.
 */
@Composable
private fun MonthCard(
    view: CalendarView,
    months: PagerState,
    actions: CalendarActions,
    folded: Boolean,
    onFold: (Boolean) -> Unit,
) {
    val size = if (LocalConfiguration.current.screenHeightDp < LOW_SCREEN) GridSize.LOW else GridSize.REGULAR
    val fold by rememberUpdatedState(onFold)
    val pushes = Modifier.pointerInput(Unit) {
        var moved = 0f
        detectVerticalDragGestures(
            onDragStart = { moved = 0f },
            onDragEnd = { if (abs(moved) > FOLD_AFTER.toPx()) fold(moved < 0) },
            onVerticalDrag = { _, amount -> moved += amount },
        )
    }
    // The weeks take the place of the month once it has closed to one of them, which looks the same.
    var height by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val week = with(LocalDensity.current) { WEEKDAYS_HEIGHT.roundToPx() + size.week.roundToPx() }
    val closed = folded && height <= week
    Column(pushes) {
        Box {
            MonthPager(
                pages = months,
                month = view::monthAt,
                size = size,
                turns = !folded,
                modifier = Modifier
                    .onSizeChanged { height = it.height }
                    .then(if (closed) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier),
            ) { month ->
                MonthGrid(
                    month = month,
                    selected = view.selected,
                    today = view.today,
                    onSelect = actions::select,
                    shown = view.shown,
                    size = size,
                    folded = folded,
                )
            }
            if (closed) WeekPager(view, actions, size)
        }
        FoldHandle(folded, onFold)
    }
}

@Composable
private fun WeekPager(view: CalendarView, actions: CalendarActions, size: GridSize) {
    val page = weekPage(view.selected)
    val weeks = rememberPages(null, page) { actions.select(view.selected.plusWeeks(it - page.toLong())) }
    HorizontalPager(weeks, verticalAlignment = Alignment.Top) { at ->
        WeekGrid(
            days = remember(at, view) { view.week(weekAt(at)) },
            basis = view.month.basis,
            selected = view.selected,
            today = view.today,
            onSelect = actions::select,
            shown = view.shown,
            size = size,
        )
    }
}

@Composable
private fun FoldHandle(folded: Boolean, onFold: (Boolean) -> Unit) {
    val label = stringResource(if (folded) R.string.calendar_unfold else R.string.calendar_fold)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .clickable(onClickLabel = label, interactionSource = null, indication = null) { onFold(!folded) }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 34.dp, height = 4.dp)
                .background(MaterialTheme.colorScheme.outlineVariant, CircleShape),
        )
    }
}

/** The [day], by both dates and its holiday, and the button to its zmanim. */
@Composable
private fun DayLine(day: LocalDate, view: CalendarView, actions: CalendarActions) {
    val colors = MaterialTheme.colorScheme
    val holiday = remember(day, view.dates) { view.dates.holiday(day) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(start = 6.dp, top = 2.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) { heading() },
        ) {
            val civil = HebrewText.date(day)
            val date = if (view.shown.hasHebrew) view.dates.format(day, withYear = false) else civil
            Text(
                stringResource(R.string.zmanim_day_other, HebrewText.weekday(day), date),
                style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold),
            )
            val detail = buildAnnotatedString {
                if (view.shown == CalendarDates.BOTH) append(civil)
                if (holiday != null) {
                    if (length > 0) append(" · ")
                    withStyle(SpanStyle(color = colors.tertiary, fontWeight = FontWeight.Medium)) {
                        append(holiday)
                    }
                }
            }
            if (detail.isNotEmpty()) Text(detail, style = rowDetailStyle, color = colors.onSurfaceVariant)
        }
        Surface(
            onClick = actions::zmanim,
            shape = OzerTheme.shapes.button,
            color = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
            modifier = Modifier.semantics { role = Role.Button },
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .padding(start = 12.dp, end = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(painterResource(OzerIcons.Schedule), contentDescription = null, modifier = Modifier.size(20.dp))
                Text(
                    stringResource(R.string.zmanim_title),
                    style = rowDetailStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
            }
        }
    }
}

/** The color of what comes from [source], as its bar in the month. */
@Composable
internal fun entryColor(source: EntrySource): Color = markColor(
    when (source) {
        EntrySource.OURS -> DayMark.EVENT
        EntrySource.DEVICE -> DayMark.DEVICE
        EntrySource.REMINDER -> DayMark.REMINDER
    },
)

@Composable
private fun EntryRow(entry: DayEntry, onClick: () -> Unit) {
    val color = entryColor(entry.source)
    GroupRow(
        title = entry.title,
        detail = sourceLine(entry),
        leading = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                Box(
                    Modifier
                        .size(width = 5.dp, height = 32.dp)
                        .background(color, CircleShape),
                )
                Text(
                    entry.time?.let(::hm) ?: stringResource(R.string.calendar_all_day),
                    style = if (entry.time != null) {
                        rowTitleStyle.copy(fontWeight = FontWeight.SemiBold)
                    } else {
                        rowDetailStyle
                    },
                    maxLines = 1,
                )
            }
        },
        onClick = onClick,
    )
}

/** "עד 17:09", "קפה ג'ו", "יומן המכשיר", "כל שנה, בעברי": what the row does not already say, or null. */
@Composable
private fun sourceLine(entry: DayEntry): String? {
    val source = when (entry.source) {
        EntrySource.OURS -> null
        EntrySource.DEVICE -> stringResource(R.string.calendar_source_device)
        EntrySource.REMINDER -> stringResource(R.string.calendar_source_reminder)
    }
    val repeat = entry.repeat?.let { repeatLabel(it) }
    val until = entry.until?.let { stringResource(R.string.calendar_until, hm(it)) }
    return listOfNotNull(until, entry.place, source, repeat).joinToString(" · ").ifEmpty { null }
}

@Composable
internal fun repeatLabel(repeat: String): String? = when (repeat) {
    "DAILY" -> stringResource(R.string.calendar_repeat_daily)
    "WEEKDAYS" -> stringResource(R.string.repeat_weekdays)
    "WEEKLY" -> stringResource(R.string.calendar_repeat_weekly)
    "MONTHLY" -> stringResource(R.string.calendar_repeat_monthly)
    "MONTH_END" -> stringResource(R.string.calendar_repeat_month_end)
    "HEBREW_MONTHLY" -> stringResource(R.string.calendar_repeat_hebrew_monthly)
    "HEBREW_MONTH_END" -> stringResource(R.string.calendar_repeat_hebrew_month_end)
    "YEARLY" -> stringResource(R.string.calendar_repeat_yearly)
    "HEBREW_YEARLY" -> stringResource(R.string.calendar_repeat_hebrew_yearly)
    else -> null
}

/** "יום ראשון, 20 בדצמבר 2026". */
@Composable
internal fun gregorianDate(date: LocalDate): String =
    stringResource(R.string.calendar_date, HebrewText.weekday(date), date.dayOfMonth, monthName(date), date.year)

internal fun monthName(date: LocalDate): String = date.month.getDisplayName(TextStyle.FULL_STANDALONE, HEBREW)

internal fun hm(time: LocalTime): String = time.format(HM)

private val HEBREW = Locale.forLanguageTag("he")
private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val FOLD_AFTER = 20.dp

/** A screen lower than this, in dp, gets lower rows, so that the list under the month has room. */
private const val LOW_SCREEN = 660
