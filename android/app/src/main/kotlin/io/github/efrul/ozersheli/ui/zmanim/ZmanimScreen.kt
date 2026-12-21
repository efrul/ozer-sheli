@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.zmanim

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.DayTime
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.sin

/**
 * One day of the zmanim screen: [times] at [place] on [date] ([today] is the day it is now), its [hebrewDate], the
 * next candle lighting within a week ([candles]), and the reminders set on the zmanim of that day, by zman id, in
 * minutes before the time ([reminders], 0 at the time itself).
 */
data class ZmanimDay(
    val place: String,
    val date: LocalDate,
    val today: LocalDate,
    val hebrewDate: String,
    val times: List<DayTime>,
    val candles: LocalDateTime? = null,
    val reminders: Map<String, Int> = emptyMap(),
)

/** What the zmanim screen does; each is one tap. */
interface ZmanimActions {
    /** Moves to the day [days] after (or before) the one shown. */
    fun day(days: Long)

    /** Opens the choice of the place (the city in settings). */
    fun place()

    /** Sets a reminder [minutesBefore] before [time] (0: at it), or cancels the one set, with null. */
    fun remind(time: DayTime, minutesBefore: Int?)
}

/** Minutes before a zman that the bell offers. */
internal val REMIND_BEFORE = listOf(0, 10, 20, 30)

/**
 * The zmanim of a day (docs/design/screens.md §15, sketch `zmanim`), opened by a tap and not through a request: on
 * today, the next zman in large on a card, how long until it, and the sun on an arc from sunrise to sunset, drawn
 * right to left as the text runs; under it the day, the arrows to the days around it, and every zman of the day, both
 * opinions where they differ. What has passed folds into one row, the next one is marked, and each row has a bell that
 * sets a reminder by it. [now] is the time to show, which the caller moves on every minute.
 */
@Composable
fun ZmanimScreen(
    day: ZmanimDay,
    now: LocalDateTime,
    actions: ZmanimActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPassed by rememberSaveable(day.date) { mutableStateOf(false) }
    var methods by remember { mutableStateOf(false) }
    val isToday = day.date == day.today
    val passed = if (isToday) day.times.filter { !it.last.isAfter(now.toLocalTime()) } else emptyList()
    val ahead = day.times - passed.toSet()
    val next = if (isToday) ahead.firstOrNull() else null
    Scaffold(
        modifier = modifier,
        topBar = {
            OzerTopBar(title = stringResource(R.string.zmanim_title), onBack = onBack, actions = {
                AssistChip(
                    onClick = actions::place,
                    label = { Text(day.place, maxLines = 1) },
                    leadingIcon = { Icon(painterResource(OzerIcons.Navigation), contentDescription = null) },
                    modifier = Modifier.padding(end = OzerTheme.spacing.item),
                )
            })
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(OzerTheme.spacing.screen),
            verticalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
        ) {
            if (next != null) item(key = "next") { NextCard(next, now, day.times) }
            item(key = "day") { DayRow(day, actions) }
            if (passed.isNotEmpty()) {
                item(key = "passed") { PassedRow(passed.size, showPassed) { showPassed = !showPassed } }
                if (showPassed) {
                    items(passed, key = { "passed-${it.id}" }) {
                        TimeRow(it, Kind.PASSED, day.reminders[it.id], actions)
                    }
                }
            }
            items(ahead, key = { it.id }) {
                TimeRow(it, if (it == next) Kind.NEXT else Kind.AHEAD, day.reminders[it.id], actions)
            }
            item(key = "chips") {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = OzerTheme.spacing.item),
                    horizontalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
                    verticalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
                ) {
                    day.candles?.let { candles ->
                        AssistChip(
                            onClick = {
                                actions.day(
                                    Duration.between(
                                        day.date.atStartOfDay(),
                                        candles.toLocalDate().atStartOfDay(),
                                    ).toDays(),
                                )
                            },
                            label = {
                                Text(
                                    stringResource(
                                        R.string.zmanim_candles,
                                        HebrewText.weekday(candles.toLocalDate()),
                                        hm(candles.toLocalTime()),
                                    ),
                                    maxLines = 1,
                                )
                            },
                            leadingIcon = { Icon(painterResource(OzerIcons.Candle), contentDescription = null) },
                        )
                    }
                    AssistChip(
                        onClick = { methods = true },
                        label = { Text(stringResource(R.string.zmanim_methods), maxLines = 1) },
                        leadingIcon = { Icon(painterResource(OzerIcons.Info), contentDescription = null) },
                    )
                }
            }
        }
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

private enum class Kind { PASSED, NEXT, AHEAD }

/** The next zman: its name and opinion, the time in large, how long until it, and the sun on its arc. */
@Composable
private fun NextCard(next: DayTime, now: LocalDateTime, times: List<DayTime>) {
    val time = next.times.firstOrNull { it.time.isAfter(now.toLocalTime()) } ?: next.times.last()
    val name = time.by?.let { stringResource(R.string.zmanim_with_opinion, next.name, it) } ?: next.name
    val left = Duration.between(now.toLocalTime(), time.time).toMinutes().coerceAtLeast(0)
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(OzerTheme.spacing.screen)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(until(left), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                hm(time.time),
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.semantics { heading() },
            )
            val sunrise = times.firstOrNull { it.id == "sunrise" }?.first
            val sunset = times.firstOrNull { it.id == "sunset" }?.first
            if (sunrise != null && sunset != null) {
                SunArc(sunrise, sunset, now.toLocalTime(), times, MaterialTheme.colorScheme.onPrimaryContainer)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.zmanim_sunrise_at, hm(sunrise)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        stringResource(R.string.zmanim_sunset_at, hm(sunset)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/**
 * The day from sunrise (right) to sunset (left) as an arc: the part that has passed solid, the rest dotted, the
 * zmanim of the daytime as small circles, and the sun where it is now.
 */
@Composable
private fun SunArc(sunrise: LocalTime, sunset: LocalTime, now: LocalTime, times: List<DayTime>, color: Color) {
    val length = Duration.between(sunrise, sunset).toMinutes().toFloat().coerceAtLeast(1f)
    fun fraction(t: LocalTime) = (Duration.between(sunrise, t).toMinutes() / length).coerceIn(0f, 1f)
    val nowFraction = fraction(now)
    val marks = times.map { it.first }.filter { it.isAfter(sunrise) && it.isBefore(sunset) }.map(::fraction)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(84.dp)
            .padding(vertical = 8.dp),
    ) {
        val w = size.width
        val h = size.height
        fun point(f: Float) = Offset(w - f * w, h - sin(PI * f).toFloat() * h)
        drawLine(color.copy(alpha = 0.4f), Offset(0f, h), Offset(w, h), strokeWidth = 2f)
        val steps = 48
        val done = Path()
        val todo = Path()
        for (i in 0..steps) {
            val f = i.toFloat() / steps
            val p = point(f)
            val path = if (f <= nowFraction) done else todo
            if (path.isEmpty || (f > nowFraction && i > 0 && (i - 1).toFloat() / steps <= nowFraction)) {
                path.moveTo(p.x, p.y)
            } else {
                path.lineTo(p.x, p.y)
            }
        }
        drawPath(done, color, style = Stroke(width = 6f))
        drawPath(
            todo,
            color.copy(alpha = 0.6f),
            style = Stroke(width = 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 12f))),
        )
        for (m in marks) drawCircle(color, radius = 7f, center = point(m), style = Stroke(width = 3f))
        if (nowFraction > 0f && nowFraction < 1f) drawCircle(color, radius = 16f, center = point(nowFraction))
    }
}

/** The day shown, with its Hebrew date, between the arrows to the day before and the day after. */
@Composable
private fun DayRow(day: ZmanimDay, actions: ZmanimActions) {
    val weekday = HebrewText.weekday(day.date)
    val title = when (day.date) {
        day.today -> stringResource(R.string.zmanim_day_today, weekday)
        day.today.plusDays(1) -> stringResource(R.string.zmanim_day_tomorrow, weekday)
        day.today.minusDays(1) -> stringResource(R.string.zmanim_day_yesterday, weekday)
        else -> stringResource(R.string.zmanim_day_other, weekday, HebrewText.date(day.date))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // In a right-to-left layout the first icon is on the right: the day before, as on a calendar.
        IconButton(onClick = { actions.day(-1) }) {
            Icon(
                painterResource(OzerIcons.ChevronStart),
                contentDescription = stringResource(R.string.zmanim_previous_day),
            )
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                day.hebrewDate,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = { actions.day(1) }) {
            Icon(painterResource(OzerIcons.Forward), contentDescription = stringResource(R.string.zmanim_next_day))
        }
    }
}

@Composable
private fun PassedRow(count: Int, open: Boolean, onToggle: () -> Unit) {
    val label = stringResource(if (open) R.string.zmanim_hide_passed else R.string.zmanim_show_passed)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = label, onClick = onToggle),
    ) {
        Row(
            Modifier
                .heightIn(min = OzerTheme.spacing.listItemMinHeight)
                .padding(horizontal = OzerTheme.spacing.screen),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                pluralStringResource(R.plurals.zmanim_passed, count, count),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Icon(painterResource(OzerIcons.ExpandMore), contentDescription = null)
        }
    }
}

/** A zman: its name, its time or both opinions', the reminder set on it, and the bell that sets one. */
@Composable
private fun TimeRow(time: DayTime, kind: Kind, reminder: Int?, actions: ZmanimActions) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (kind) {
        Kind.NEXT -> colors.secondaryContainer to colors.onSecondaryContainer
        Kind.PASSED -> colors.surfaceContainerLow to colors.onSurfaceVariant
        Kind.AHEAD -> colors.surfaceContainer to colors.onSurface
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = container,
        contentColor = content,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .heightIn(min = OzerTheme.spacing.listItemMinHeight)
                .padding(start = OzerTheme.spacing.screen),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(time.name, style = MaterialTheme.typography.titleMedium)
                if (reminder != null) {
                    Text(
                        if (reminder == 0) {
                            stringResource(R.string.zmanim_reminder_set)
                        } else {
                            stringResource(R.string.zmanim_reminder_set_at, reminder)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(horizontal = 8.dp)) {
                for (t in time.times) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        t.by?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                        }
                        Text(hm(t.time), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Bell(time, reminder, actions)
        }
    }
}

@Composable
private fun Bell(time: DayTime, reminder: Int?, actions: ZmanimActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            // A bell, in the accent color once a reminder is set on the zman.
            Icon(
                painterResource(OzerIcons.Notifications),
                contentDescription = stringResource(R.string.zmanim_reminder_for, time.name),
                tint = if (reminder != null) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (minutes in REMIND_BEFORE) {
                DropdownMenuItem(
                    text = {
                        Text(
                            if (minutes == 0) {
                                stringResource(R.string.zmanim_remind_at_time)
                            } else {
                                stringResource(R.string.zmanim_remind_before, minutes)
                            },
                        )
                    },
                    onClick = {
                        open = false
                        actions.remind(time, minutes)
                    },
                )
            }
            if (reminder != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.zmanim_reminder_cancel)) },
                    onClick = {
                        open = false
                        actions.remind(time, null)
                    },
                )
            }
        }
    }
}

@Composable
private fun until(minutes: Long): String = when {
    minutes < 60 -> stringResource(R.string.zmanim_in_minutes, minutes.toInt())
    minutes % 60 == 0L -> stringResource(R.string.zmanim_in_hours_only, (minutes / 60).toInt())
    else -> stringResource(R.string.zmanim_in_hours, (minutes / 60).toInt(), (minutes % 60).toInt())
}

private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun hm(time: LocalTime): String = time.format(HM)
