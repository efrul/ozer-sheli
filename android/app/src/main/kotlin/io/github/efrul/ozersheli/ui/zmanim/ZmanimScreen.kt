package io.github.efrul.ozersheli.ui.zmanim

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.DayTime
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.ui.calendar.DatePanel
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.OffsetDialog
import io.github.efrul.ozersheli.ui.common.OffsetNote
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.StepBar
import io.github.efrul.ozersheli.ui.common.StepLabels
import io.github.efrul.ozersheli.ui.common.offsetText
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.sin

/** One row of the zmanim: a zman, or one opinion ([by]) of a zman that has two, and its [time]. */
data class ZmanRow(val id: String, val name: String, val by: String?, val time: LocalTime) {
    /** Tells the rows of a day apart: the zman's id, with the opinion when it has two. */
    val key: String get() = if (by == null) id else "$id-$by"

    val isCandles: Boolean get() = id == CANDLES

    companion object {
        private const val CANDLES = "candle_lighting"

        /** A row for each time of [times], in the order of the day. */
        fun of(times: List<DayTime>): List<ZmanRow> = times.flatMap { zman ->
            zman.times.map { ZmanRow(zman.id, zman.name, it.by, it.time) }
        }.sortedBy { it.time }
    }
}

/**
 * One day of the zmanim screen: its [rows] at [place] on [date] ([today] is the day it is now), its [hebrewDate] and
 * [holiday], the first zman of the day after it ([tomorrow], for when all of today's have passed), the next candle
 * lighting within a week ([candles]), and the reminders set on the zmanim of that day, by [ZmanRow.key], in minutes
 * before the time ([reminders]; 0 at the time itself, and negative after it).
 */
data class ZmanimDay(
    val place: String,
    val date: LocalDate,
    val today: LocalDate,
    val hebrewDate: String,
    val rows: List<ZmanRow>,
    val holiday: String? = null,
    val tomorrow: ZmanRow? = null,
    val candles: LocalDateTime? = null,
    val reminders: Map<String, Int> = emptyMap(),
) {
    val isToday: Boolean get() = date == today
}

/** What the zmanim screen does; each is one tap. */
interface ZmanimActions {
    /** Opens the choice of the place (the city in settings). */
    fun place()

    /** Opens the prayers of the user's synagogues (screens.md §19). */
    fun minyanim()

    /**
     * Sets a reminder [minutesBefore] before [row] of [date] (0: at it, negative: after it), or cancels the one set,
     * with null.
     */
    fun remind(date: LocalDate, row: ZmanRow, minutesBefore: Int?)
}

/** The ready reminders of a zman, in minutes before it; [OffsetDialog] asks for any other. */
private val REMIND_BEFORE = listOf(0, 10, 20, 30)

/**
 * The zmanim of a day (docs/design/screens.md §15), opened by a tap and not through a request. The title is the day, by
 * both its dates, between arrows to the days around it, and a tap on it opens the choice of another date.
 * Under it the next zman is on a card with how long until it and the sun on an arc from sunrise to sunset, drawn right
 * to left as the text runs, and then one row for each time of the day, both opinions of a zman that has two. What has
 * passed folds into one row and the next one is marked. A tap on a time sets a reminder by it. [now] is the time to
 * show, which the caller moves on every minute.
 *
 * It opens on [start], and a swipe to the side goes to the day after or before, whose times [day] gives. All the days
 * are scrolled up and down as one, so the same time of another day comes in its place.
 */
@Composable
fun ZmanimScreen(
    start: LocalDate,
    now: LocalDateTime,
    day: @Composable (LocalDate) -> ZmanimDay,
    actions: ZmanimActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val today = now.toLocalDate()
    val days = rememberPagerState(pageOf(start)) { DAYS }
    val scope = rememberCoroutineScope()
    // At once, so that one tap after another on an arrow goes on.
    val show = { date: LocalDate ->
        scope.launch { days.scrollToPage(pageOf(date)) }
        Unit
    }
    // At midnight a screen that is on today goes on with it.
    var openedOn by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    LaunchedEffect(today) {
        if (openedOn != today.toEpochDay() && dateOf(days.currentPage).toEpochDay() == openedOn) show(today)
        openedOn = today.toEpochDay()
    }
    var scrolled by rememberSaveable { mutableIntStateOf(0) }
    var methods by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var reminding by remember { mutableStateOf<Pair<LocalDate, ZmanRow>?>(null) }
    val pane = stringResource(R.string.zmanim_title)
    Scaffold(
        modifier = modifier.semantics { paneTitle = pane },
        topBar = {
            DayBar(day(dateOf(days.targetPage)), onDay = show, onPick = { picking = true }, onBack = onBack)
        },
    ) { padding ->
        HorizontalPager(days, Modifier.padding(padding)) { page ->
            val date = remember(page) { dateOf(page) }
            val scroll = remember { ScrollState(scrolled) }
            val shown = page == days.settledPage
            LaunchedEffect(shown) {
                if (shown) {
                    snapshotFlow { scroll.value }.collect { scrolled = it }
                } else {
                    snapshotFlow { scrolled }.collect { scroll.scrollTo(it) }
                }
            }
            DayPage(
                day = day(date),
                now = now,
                onDay = show,
                onRemind = { reminding = date to it },
                onPlace = actions::place,
                onMinyanim = actions::minyanim,
                onMethods = { methods = true },
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll),
            )
        }
    }
    reminding?.let { (date, row) ->
        ReminderPanel(
            row = row,
            at = date.atTime(row.time),
            now = now,
            set = day(date).reminders[row.key],
            onPick = {
                reminding = null
                actions.remind(date, row, it)
            },
            onDismiss = { reminding = null },
        )
    }
    if (picking) {
        DatePanel(
            start = dateOf(days.settledPage),
            today = today,
            onDate = {
                picking = false
                show(it)
            },
            onDismiss = { picking = false },
        )
    }
    if (methods) {
        AlertDialog(
            onDismissRequest = { methods = false },
            title = { Text(stringResource(R.string.zmanim_methods_title)) },
            text = { Text(stringResource(R.string.zmanim_methods_text)) },
            confirmButton = {
                TextButton(onClick = { methods = false }) { Text(stringResource(R.string.zmanim_methods_close)) }
            },
        )
    }
}

/** All of [day], from its card to where it is and how it is counted. */
@Composable
private fun DayPage(
    day: ZmanimDay,
    now: LocalDateTime,
    onDay: (LocalDate) -> Unit,
    onRemind: (ZmanRow) -> Unit,
    onPlace: () -> Unit,
    onMinyanim: () -> Unit,
    onMethods: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPassed by rememberSaveable(day.date) { mutableStateOf(false) }
    val passed = if (day.isToday) day.rows.filter { !it.time.isAfter(now.toLocalTime()) } else emptyList()
    val ahead = day.rows - passed.toSet()
    val next = if (day.isToday) ahead.firstOrNull() else null
    Column(modifier.padding(bottom = 28.dp)) {
        NextCard(day, next, now)
        Spacer(Modifier.height(12.dp))
        RowGroup {
            if (passed.isNotEmpty()) PassedRow(passed.size, showPassed) { showPassed = !showPassed }
            if (showPassed) {
                passed.forEach { TimeRow(it, day, now, passed = true, next = false) { onRemind(it) } }
            }
            ahead.forEach { row -> TimeRow(row, day, now, passed = false, next = row == next) { onRemind(row) } }
        }
        Text(
            stringResource(R.string.zmanim_hint),
            style = rowDetailStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
                .padding(top = 8.dp, bottom = 14.dp),
        )
        RowGroup {
            day.candles?.takeIf { it.toLocalDate() != day.date }?.let { candles ->
                GroupRow(
                    title = stringResource(R.string.calendar_candles),
                    plainIcon = OzerIcons.Candle,
                    value = stringResource(
                        R.string.zmanim_candles_at,
                        HebrewText.weekday(candles.toLocalDate()),
                        hm(candles.toLocalTime()),
                    ),
                    onClick = { onDay(candles.toLocalDate()) },
                )
            }
            GroupRow(
                title = stringResource(R.string.minyanim_title),
                plainIcon = OzerIcons.Synagogue,
                onClick = onMinyanim,
            )
            GroupRow(
                title = stringResource(R.string.zmanim_place),
                plainIcon = OzerIcons.Place,
                value = day.place,
                onClick = onPlace,
            )
            GroupRow(
                title = stringResource(R.string.zmanim_methods_title),
                plainIcon = OzerIcons.Info,
                onClick = onMethods,
            )
        }
    }
}

/**
 * The card on top: on today the next zman (tomorrow's first once today's have passed), on another day its candle
 * lighting or its sunset; with the sun's way that day under it.
 */
@Composable
private fun NextCard(day: ZmanimDay, next: ZmanRow?, now: LocalDateTime) {
    val label: String
    val row: ZmanRow
    val note: String
    when {
        next != null -> {
            label = stringResource(R.string.zmanim_next_in, day.place)
            row = next
            note = until(Duration.between(now, day.date.atTime(next.time)))
        }

        day.isToday && day.tomorrow != null -> {
            label = stringResource(R.string.zmanim_next_in, day.place)
            row = day.tomorrow
            note = stringResource(
                R.string.zmanim_day_tomorrow,
                until(Duration.between(now, day.date.plusDays(1).atTime(day.tomorrow.time))),
            )
        }

        else -> {
            label = stringResource(R.string.calendar_weekday, HebrewText.weekday(day.date))
            row = day.rows.firstOrNull { it.isCandles } ?: day.rows.firstOrNull { it.id == SUNSET } ?: return
            note = "${day.hebrewDate} · ${HebrewText.date(day.date, day.today)}"
        }
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = OzerTheme.shapes.cardLarge,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(top = 6.dp),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.semantics(mergeDescendants = true) { heading() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = rowDetailStyle)
                    Text(
                        row.by?.let { stringResource(R.string.zmanim_with_opinion, row.name, it) } ?: row.name,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            lineHeight = 23.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Text(note, style = rowDetailStyle)
                }
                Text(
                    hm(row.time),
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontSize = 30.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                )
            }
            val sunrise = day.rows.firstOrNull { it.id == SUNRISE }?.time
            val sunset = day.rows.firstOrNull { it.id == SUNSET }?.time
            if (sunrise != null && sunset != null) {
                SunArc(sunrise, sunset, now.toLocalTime().takeIf { day.isToday }, colors.onPrimaryContainer)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.zmanim_sunrise_at, hm(sunrise)), style = rowDetailStyle)
                    Text(stringResource(R.string.zmanim_sunset_at, hm(sunset)), style = rowDetailStyle)
                }
            }
        }
    }
}

/** The day from sunrise (right) to sunset (left) as an arc, with the part that has passed and the sun on it now. */
@Composable
private fun SunArc(sunrise: LocalTime, sunset: LocalTime, now: LocalTime?, color: Color) {
    val length = Duration.between(sunrise, sunset).toMinutes().toFloat().coerceAtLeast(1f)
    val at = now?.let { Duration.between(sunrise, it).toMinutes() / length }?.takeIf { it > 0f && it < 1f }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(60.dp)
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        fun point(f: Float) = Offset(size.width * (1 - f), size.height * (1 - sin(PI * f).toFloat()))

        fun arc(until: Float) = Path().apply {
            for (i in 0..ARC_STEPS) {
                val p = point(until * i / ARC_STEPS)
                if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
            }
        }
        drawPath(arc(1f), color.copy(alpha = 0.25f), style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
        if (at != null) {
            drawPath(arc(at), color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(color, radius = 8.dp.toPx(), center = point(at))
        }
    }
}

/** The title: the day shown, by the Hebrew date and the civil one, between arrows to the day before and after it. */
@Composable
private fun DayBar(day: ZmanimDay, onDay: (LocalDate) -> Unit, onPick: () -> Unit, onBack: () -> Unit) {
    val weekday = stringResource(R.string.calendar_weekday, HebrewText.weekday(day.date))
    // Away from today the weekday says which day it is; near it "היום" does, and the weekday goes to the line under it.
    val near = when (day.date) {
        day.today -> stringResource(R.string.zmanim_day_today, day.hebrewDate)
        day.today.plusDays(1) -> stringResource(R.string.zmanim_day_tomorrow, day.hebrewDate)
        day.today.minusDays(1) -> stringResource(R.string.zmanim_day_yesterday, day.hebrewDate)
        else -> null
    }
    val civil = HebrewText.date(day.date, day.today)
    StepBar(
        title = near ?: "$weekday, ${day.hebrewDate}",
        subtitle = listOfNotNull(if (near != null) "$weekday, $civil" else civil, day.holiday).joinToString(" · "),
        labels = StepLabels(
            pick = stringResource(R.string.calendar_go_to_date_title),
            previous = stringResource(R.string.zmanim_previous_day),
            next = stringResource(R.string.zmanim_next_day),
        ),
        onPick = onPick,
        onStep = { forward -> onDay(day.date.plusDays(if (forward) 1 else -1)) },
        onBack = onBack,
    ) {
        val today = stringResource(R.string.calendar_today)
        ActionIcon(OzerIcons.Today, today, onClick = { onDay(day.today) }, enabled = !day.isToday)
    }
}

@Composable
private fun PassedRow(count: Int, open: Boolean, onToggle: () -> Unit) {
    val label = stringResource(if (open) R.string.zmanim_hide_passed else R.string.zmanim_show_passed)
    GroupRow(
        title = pluralStringResource(R.plurals.zmanim_passed, count, count),
        plainIcon = OzerIcons.History,
        faded = true,
        trailingIcon = if (open) OzerIcons.ExpandLess else OzerIcons.ExpandMore,
        modifier = Modifier.semantics { onClick(label, null) },
        onClick = onToggle,
    )
}

/** One time of [day]. It takes from the day only what the row shows: most rows stay as they are when a minute passes. */
@Composable
private fun TimeRow(
    row: ZmanRow,
    day: ZmanimDay,
    now: LocalDateTime,
    passed: Boolean,
    next: Boolean,
    onClick: () -> Unit,
) {
    val at = day.date.atTime(row.time)
    val reminder = day.reminders[row.key]
    TimeRow(
        row = row,
        left = if (next) until(Duration.between(now, at)) else null,
        reminder = reminder,
        // A reminder after a time that has passed can still be changed.
        tappable = at.isAfter(now) || reminder != null,
        passed = passed,
        onClick = onClick,
    )
}

/**
 * One time, as on a printed luach: the zman and whose opinion it is on the right, and the hour on the left. Under the
 * name of the next one, how long is [left] until it; and how long before it is the [reminder] set on it, in minutes.
 */
@Composable
private fun TimeRow(
    row: ZmanRow,
    left: String?,
    reminder: Int?,
    tappable: Boolean,
    passed: Boolean,
    onClick: () -> Unit,
) {
    val next = left != null
    val remindLabel = stringResource(R.string.zmanim_reminder_for, row.name)
    val reminded = reminder?.let { stringResource(R.string.zmanim_reminder_set, offsetText(it * SECONDS)) }
    GroupRow(
        title = row.name,
        titleNote = row.by,
        detail = listOfNotNull(left, reminded).joinToString(" · "),
        trailingIcon = when {
            reminder != null -> OzerIcons.Notifications
            row.isCandles && !next -> OzerIcons.Candle
            else -> null
        },
        trailing = {
            Text(
                hm(row.time),
                style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold),
                color = if (passed) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 52.dp),
            )
        },
        tone = if (next) RowTone.HIGHLIGHT else RowTone.PLAIN,
        faded = passed,
        modifier = if (tappable) Modifier.semantics { onClick(remindLabel, null) } else Modifier,
        onClick = onClick.takeIf { tappable },
    )
}

/**
 * Sets a reminder by [row], which is [at]: at that time or some minutes before it, whichever are still to come, or any
 * other time before or after it. The one that is [set] is among them.
 */
@Composable
private fun ReminderPanel(
    row: ZmanRow,
    at: LocalDateTime,
    now: LocalDateTime,
    set: Int?,
    onPick: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val options = (REMIND_BEFORE.filter { at.minusMinutes(it.toLong()).isAfter(now) } + listOfNotNull(set))
        .distinct().sorted()
    Panel(
        onDismiss = onDismiss,
        full = true,
        title = stringResource(R.string.zmanim_reminder_for, row.name),
        detail = listOfNotNull(hm(row.time), row.by).joinToString(" · "),
    ) {
        RowGroup {
            options.forEach { minutes ->
                GroupRow(
                    title = offsetText(minutes * SECONDS),
                    plainIcon = OzerIcons.ReminderAdd,
                    tone = if (minutes == set) RowTone.HIGHLIGHT else RowTone.PLAIN,
                    trailingIcon = OzerIcons.Check.takeIf { minutes == set },
                    onClick = { onPick(minutes) },
                )
            }
            GroupRow(
                title = stringResource(R.string.offset_other),
                plainIcon = OzerIcons.Edit,
                onClick = { asking = true },
            )
            if (set != null) {
                GroupRow(
                    title = stringResource(R.string.zmanim_reminder_cancel),
                    plainIcon = OzerIcons.Close,
                    onClick = { onPick(null) },
                )
            }
        }
    }
    if (asking) {
        val past = stringResource(R.string.reminder_past)
        OffsetDialog(
            before = set ?: 0,
            onBefore = onPick,
            onDismiss = { asking = false },
            note = { minutes ->
                val rings = at.minusMinutes(minutes.toLong())
                val ahead = rings.isAfter(now)
                OffsetNote(if (ahead) HebrewText.dateTime(rings, now) else past, possible = ahead)
            },
        )
    }
}

@Composable
internal fun until(left: Duration): String {
    val minutes = left.plusSeconds(HALF_MINUTE).toMinutes().toInt().coerceAtLeast(1)
    val hours = minutes / 60
    return when {
        minutes < 60 -> pluralStringResource(R.plurals.zmanim_in_minutes, minutes, minutes)
        minutes % 60 == 0 -> pluralStringResource(R.plurals.zmanim_in_hours_only, hours, hours)
        else -> pluralStringResource(R.plurals.zmanim_in_hours, hours, hours, minutes % 60)
    }
}

/** A page for each day, from the first of January 1900, as far as anyone swipes. */
private const val DAYS = 200 * 366
private val FIRST_DAY = LocalDate.of(1900, 1, 1)

private fun pageOf(date: LocalDate): Int = (date.toEpochDay() - FIRST_DAY.toEpochDay()).toInt().coerceIn(0, DAYS - 1)

private fun dateOf(page: Int): LocalDate = FIRST_DAY.plusDays(page.toLong())

private const val SUNRISE = "sunrise"
private const val SUNSET = "sunset"
private const val ARC_STEPS = 48
private const val HALF_MINUTE = 30L

/** In a minute. */
private const val SECONDS = 60

private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun hm(time: LocalTime): String = time.format(HM)
