package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.ui.common.AddBar
import io.github.efrul.ozersheli.ui.common.AddBarEvent
import io.github.efrul.ozersheli.ui.common.AddBarUi
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/**
 * What the calendar screen shows: [month], the [selected] day with its Hebrew date ([selectedHebrew]), its [holiday]
 * and its [entries], and [today]. [dates] is the Hebrew calendar of the place, in Israel or abroad.
 */
data class CalendarView(
    val month: CalendarMonth,
    val selected: LocalDate,
    val selectedHebrew: String,
    val today: LocalDate,
    val entries: List<DayEntry>,
    val holiday: String? = null,
    val dates: HebrewDates = HebrewDates(),
)

/** What the calendar screen does; each is one tap. */
interface CalendarActions {
    /** Moves [months] months forward (or back) in the calendar of the month view. */
    fun move(months: Int)

    /** Back to the month of today, with today selected. */
    fun today()

    fun basis(basis: MonthBasis)

    fun select(date: LocalDate)

    /** A new event on the selected day, in the full editor. */
    fun add()

    /** Opens a line of the day list: our event in the editor, the phone's in its calendar app, a reminder in its own screen. */
    fun open(entry: DayEntry)

    /** The zmanim of the selected day. */
    fun zmanim()
}

/**
 * The calendar (docs/design/screens.md §14, U21): a month with both dates on every day, by the Hebrew or the Gregorian
 * month, and under it what the selected day has, by time: our events, the phone's calendar and reminders. The title
 * goes a month back and forward, and opens the choice of a year, a month or a date. The month folds into one week when
 * the list is scrolled, and the day's zmanim have a button of their own. The pill at the bottom adds to the selected
 * day.
 */
@Composable
fun CalendarScreen(
    view: CalendarView,
    actions: CalendarActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    add: AddBarUi = AddBarUi(),
    onAddEvent: (AddBarEvent) -> Unit = {},
    level: () -> Float = { 0f },
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    var folded by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val fold = rememberFoldConnection(folded, { list.canScrollBackward }) { folded = it }
    LaunchedEffect(view.selected) { list.scrollToItem(0) }
    Scaffold(
        modifier = modifier,
        topBar = { MonthBar(view, actions, onBack, onPick = { picking = true }) },
        bottomBar = {
            AddBar(
                add = add,
                placeholder = stringResource(R.string.calendar_add_hint, HebrewText.weekday(view.selected)),
                plusLabel = stringResource(R.string.calendar_add),
                onEvent = { event ->
                    // Over the keyboard there is room for a week, and it is the week of the day that is added to.
                    if (event is AddBarEvent.Field) folded = true
                    onAddEvent(event)
                },
                level = level,
                onPlus = actions::add,
            )
        },
        snackbarHost = { OzerSnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            MonthCard(view, actions, folded, onFold = { folded = it })
            LazyColumn(
                state = list,
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(fold),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                item(key = "day") { DayLine(view, actions) }
                item(key = "entries") {
                    RowGroup {
                        if (view.entries.isEmpty()) {
                            GroupRow(
                                title = stringResource(R.string.calendar_day_empty),
                                icon = OzerIcons.Event,
                                faded = true,
                            )
                        }
                        view.entries.forEach { EntryRow(it) { actions.open(it) } }
                    }
                }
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
            onDismiss = { picking = false },
        )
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

/** The title: the month shown in both calendars between arrows to the months around it; a tap opens the choice. */
@Composable
private fun MonthBar(view: CalendarView, actions: CalendarActions, onBack: () -> Unit, onPick: () -> Unit) {
    Row(
        modifier = Modifier
            .statusBarsPadding()
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(OzerIcons.Back), stringResource(R.string.nav_back))
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .height(BAR_HEIGHT)
                .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // In a right-to-left layout the first arrow is on the right: the month before, as on a calendar.
            IconButton(onClick = { actions.move(-1) }, modifier = Modifier.width(ARROW)) {
                Icon(painterResource(OzerIcons.ChevronStart), stringResource(R.string.calendar_previous))
            }
            MonthTitle(view.month, onPick, Modifier.weight(1f))
            IconButton(onClick = { actions.move(1) }, modifier = Modifier.width(ARROW)) {
                Icon(painterResource(OzerIcons.Forward), stringResource(R.string.calendar_next))
            }
        }
        IconButton(onClick = actions::today) {
            Icon(painterResource(OzerIcons.Today), stringResource(R.string.calendar_today))
        }
    }
}

@Composable
private fun MonthTitle(month: CalendarMonth, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.calendar_pick)
    Column(
        modifier = modifier
            .height(BAR_HEIGHT)
            .clip(CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { heading() },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(10.dp))
            Text(
                month.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 16.sp, stepSize = 0.5.sp),
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(painterResource(OzerIcons.ExpandMore), contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Text(
            month.subtitle,
            style = rowDetailStyle.copy(lineHeight = 14.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
        )
    }
}

/**
 * The month on one card: the days of the week, Shabbat in a column of its own shade, and a week in each row; [folded]
 * leaves the week of the selected day. A sideways swipe goes to the month before or after (or the week, when folded),
 * and one up or down folds it and opens it, as does the handle under it.
 */
@Composable
private fun MonthCard(view: CalendarView, actions: CalendarActions, folded: Boolean, onFold: (Boolean) -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val colors = MaterialTheme.colorScheme
    val low = LocalConfiguration.current.screenHeightDp < LOW_SCREEN
    val cell = if (low) CELL_LOW else CELL
    val shabbat = colors.surfaceContainerHighest.copy(alpha = 0.6f)
    val current by rememberUpdatedState(view)
    val isFolded by rememberUpdatedState(folded)
    val latest by rememberUpdatedState(actions)
    val week =
        view.month.weeks.firstOrNull { days -> days.any { it.date == view.selected } } ?: view.month.weeks.first()
    val swipes = Modifier.pointerInput(rtl) {
        var moved = Offset.Zero
        detectDragGestures(
            onDragStart = { moved = Offset.Zero },
            onDragEnd = {
                if (abs(moved.x) > SWIPE.toPx() && abs(moved.x) > abs(moved.y)) {
                    // Swiping toward the start of the line goes on to the next month, as a page turns.
                    val forward = if (rtl) moved.x > 0 else moved.x < 0
                    when {
                        !isFolded -> latest.move(if (forward) 1 else -1)
                        forward -> latest.select(current.selected.plusWeeks(1))
                        else -> latest.select(current.selected.minusWeeks(1))
                    }
                } else if (abs(moved.y) > FOLD_AFTER.toPx()) {
                    onFold(moved.y < 0)
                }
            },
            onDrag = { _, amount -> moved += amount },
        )
    }
    Column(swipes) {
        Column(
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .padding(top = 3.dp)
                .fillMaxWidth()
                .background(colors.surfaceContainer, RoundedCornerShape(22.dp))
                .drawBehind {
                    val inset = 5.dp.toPx()
                    val width = (size.width - 12.dp.toPx()) / DAYS + 2.dp.toPx()
                    drawRoundRect(
                        color = shabbat,
                        topLeft = Offset(if (rtl) inset else size.width - inset - width, inset),
                        size = Size(width, size.height - 2 * inset),
                        cornerRadius = CornerRadius(17.dp.toPx()),
                    )
                }
                .padding(start = 6.dp, end = 6.dp, top = 9.dp, bottom = 5.dp),
        ) {
            Row(Modifier.height(24.dp)) {
                WEEKDAYS.forEachIndexed { index, letter ->
                    val isShabbat = index == WEEKDAYS.lastIndex
                    Text(
                        letter,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = rowDetailStyle.copy(
                            fontSize = 14.dp.fixed(),
                            fontWeight = if (isShabbat) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (isShabbat) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            view.month.weeks.forEach { days ->
                AnimatedVisibility(
                    visible = !folded || days == week,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Row(Modifier.height(cell)) {
                        days.forEach { day ->
                            if (day.inMonth) {
                                DayCell(
                                    day = day,
                                    basis = view.month.basis,
                                    today = day.date == view.today,
                                    selected = day.date == view.selected,
                                    circle = if (low) CIRCLE_LOW else CIRCLE,
                                    modifier = Modifier.weight(1f),
                                ) { actions.select(day.date) }
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        FoldHandle(folded, onFold)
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

/**
 * A day: the date of the month's own calendar in large and the other one's under it, in a circle that is filled when
 * the day is [selected], tinted on a holiday and outlined [today], with small bars for what the day has.
 */
@Composable
private fun DayCell(
    day: CalendarDay,
    basis: MonthBasis,
    today: Boolean,
    selected: Boolean,
    circle: Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when {
        selected -> colors.primary to colors.onPrimary
        day.isHoliday -> colors.tertiaryContainer to colors.onTertiaryContainer
        else -> Color.Transparent to colors.onSurface
    }
    val (large, small) = if (basis == MonthBasis.GREGORIAN) day.gregorian to day.hebrew else day.hebrew to day.gregorian
    val description = dayDescription(day)
    Column(
        modifier = modifier
            .fillMaxSize()
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                this.selected = selected
                onClick {
                    onClick()
                    true
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .size(circle)
                .background(container, CircleShape)
                .then(if (today && !selected) Modifier.border(2.dp, colors.primary, CircleShape) else Modifier),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The circle has one size, so the numbers in it do too, whatever the size of the text elsewhere.
            Text(
                large,
                style = rowTitleStyle.copy(
                    fontSize = (circle * 0.42f).fixed(),
                    lineHeight = (circle * 0.45f).fixed(),
                    fontWeight = FontWeight.Medium,
                ),
                color = content,
                maxLines = 1,
            )
            Text(
                small,
                style = rowDetailStyle.copy(
                    fontSize = (circle * 0.28f).fixed(),
                    lineHeight = (circle * 0.31f).fixed(),
                ),
                color = if (selected || day.isHoliday) content else colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Row(
            modifier = Modifier.padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            day.marks.forEach { mark ->
                Box(
                    Modifier
                        .size(width = 11.dp, height = 4.dp)
                        .background(markColor(mark), CircleShape),
                )
            }
        }
    }
}

/** A size of text that does not follow the font size of the phone. */
@Composable
private fun Dp.fixed() = with(LocalDensity.current) { toSp() }

@Composable
private fun markColor(mark: DayMark): Color = when (mark) {
    DayMark.EVENT, DayMark.HEBREW -> MaterialTheme.colorScheme.primary
    DayMark.DEVICE -> MaterialTheme.colorScheme.secondary
    DayMark.REMINDER -> MaterialTheme.colorScheme.tertiary
}

@Composable
private fun dayDescription(day: CalendarDay): String = listOfNotNull(
    stringResource(R.string.calendar_day_description, gregorianDay(day.date), day.hebrew),
    day.holiday,
    day.marks.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.calendar_marks, it, it) },
).joinToString(", ")

/** The selected day, by both dates and its holiday, and the button to its zmanim. */
@Composable
private fun DayLine(view: CalendarView, actions: CalendarActions) {
    val colors = MaterialTheme.colorScheme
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
            Text(
                stringResource(R.string.zmanim_day_other, HebrewText.weekday(view.selected), view.selectedHebrew),
                style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                buildAnnotatedString {
                    append(HebrewText.date(view.selected))
                    if (view.holiday != null) {
                        append(" · ")
                        withStyle(SpanStyle(color = colors.tertiary, fontWeight = FontWeight.Medium)) {
                            append(view.holiday)
                        }
                    }
                },
                style = rowDetailStyle,
                color = colors.onSurfaceVariant,
            )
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

@Composable
private fun EntryRow(entry: DayEntry, onClick: () -> Unit) {
    val color = when (entry.source) {
        EntrySource.OURS -> markColor(DayMark.EVENT)
        EntrySource.DEVICE -> markColor(DayMark.DEVICE)
        EntrySource.REMINDER -> markColor(DayMark.REMINDER)
    }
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

/** "עד 17:09", "יומן המכשיר", "כל שנה, בעברי": what the row does not already say, or null. */
@Composable
private fun sourceLine(entry: DayEntry): String? {
    val source = when (entry.source) {
        EntrySource.OURS -> null
        EntrySource.DEVICE -> stringResource(R.string.calendar_source_device)
        EntrySource.REMINDER -> stringResource(R.string.calendar_source_reminder)
    }
    val repeat = entry.repeat?.let { repeatLabel(it) }
    val until = entry.until?.let { stringResource(R.string.calendar_until, hm(it)) }
    return listOfNotNull(until, source, repeat).joinToString(" · ").ifEmpty { null }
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

internal fun hm(time: LocalTime): String = time.format(HM)

private val HEBREW = Locale.forLanguageTag("he")
private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val WEEKDAYS = listOf("א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "שבת")
private const val DAYS = 7
private val BAR_HEIGHT = 48.dp
private val ARROW = 38.dp
private val CELL = 54.dp
private val CELL_LOW = 48.dp
private val CIRCLE = 45.dp
private val CIRCLE_LOW = 41.dp
private val SWIPE = 48.dp
private val FOLD_AFTER = 20.dp

/** A screen lower than this, in dp, gets lower rows, so that the list under the month has room. */
private const val LOW_SCREEN = 660
