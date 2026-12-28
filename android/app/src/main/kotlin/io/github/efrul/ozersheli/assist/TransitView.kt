package io.github.efrul.ozersheli.assist

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.rowColors
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon
import java.time.LocalTime

/**
 * The ways to go, the first one recommended (docs/design/screens.md §18): a tap on one shows its steps, and back again.
 * A single way shows its steps at once. [onRemind] is asked for a reminder before a trip leaves.
 */
@Composable
internal fun TripsView(answer: TripAnswer, onRemind: (Trip, String) -> Unit, modifier: Modifier = Modifier) {
    val trips = answer.trips
    var picked by rememberSaveable(trips) { mutableIntStateOf(if (trips.size == 1) 0 else NONE) }
    // A line keeps its color in every way it is part of.
    val lines = remember(trips) { trips.flatMap { it.rides }.map { it.line }.distinct() }
    AnimatedContent(
        targetState = picked,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "trips",
        modifier = modifier,
    ) { index ->
        if (index == NONE) {
            RowGroup {
                trips.forEachIndexed { i, trip -> TripRow(trip, lines, best = i == 0, onClick = { picked = i }) }
            }
        } else {
            TripSteps(
                answer = answer,
                trip = trips[index],
                lines = lines,
                onBack = if (trips.size == 1) null else ({ picked = NONE }),
                onRemind = onRemind,
            )
        }
    }
}

/** One way in the list: how long, from when to when, what it is made of, and where it starts. */
@Composable
private fun TripRow(trip: Trip, lines: List<String>, best: Boolean, onClick: () -> Unit) {
    val (container, content) = rowColors(if (best) RowTone.HIGHLIGHT else RowTone.PLAIN)
    val quiet = if (best) content else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(OzerTheme.shapes.segmentInner),
        color = container,
        contentColor = content,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { role = Role.Button },
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.trip_minutes, trip.minutes),
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(text = listOfNotNull(trip.day, range(trip)).joinToString(" "), style = rowTitleStyle)
            }
            Legs(trip, lines, quiet, Modifier.padding(top = 6.dp))
            trip.rides.first().let { ride ->
                if (ride.departure != null && ride.from.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.trip_from_stop, ride.departure, ride.from),
                        style = rowDetailStyle,
                        color = quiet,
                        modifier = Modifier.padding(top = 5.dp),
                    )
                }
            }
        }
    }
}

/** From when to when, left to right as a clock is read. */
private fun range(trip: Trip) = "\u2066${trip.departure}–${trip.arrival}\u2069"

/** A walk, the lines, a walk, with arrows between them. */
@Composable
private fun Legs(trip: Trip, lines: List<String>, quiet: Color, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        trip.legs.forEachIndexed { i, leg ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (i > 0) SmallIcon(OzerIcons.Forward, quiet.copy(alpha = 0.6f), 16)
                when (leg) {
                    is TripLeg.Walk -> {
                        SmallIcon(OzerIcons.Walk, quiet, 20, stringResource(R.string.trip_walk))
                        leg.minutes?.let { Text(it.toString(), style = rowDetailStyle, color = quiet) }
                    }

                    is TripLeg.Ride -> LineBadge(leg.line, lines.indexOf(leg.line))
                }
            }
        }
    }
}

@Composable
private fun SmallIcon(@DrawableRes icon: Int, tint: Color, size: Int, description: String? = null) {
    Icon(painterResource(icon), contentDescription = description, tint = tint, modifier = Modifier.size(size.dp))
}

/** A line's number on a tile in the color of its [index]. */
@Composable
internal fun LineBadge(line: String, index: Int, modifier: Modifier = Modifier, large: Boolean = false) {
    val (container, content) = lineColors(index)
    Box(
        modifier = modifier
            .heightIn(min = if (large) 36.dp else 28.dp)
            .widthIn(min = if (large) 48.dp else 38.dp)
            .background(container, RoundedCornerShape(9.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = line,
            color = content,
            fontSize = if (large) 15.sp else 13.sp,
            lineHeight = if (large) 19.sp else 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun lineColors(index: Int): Pair<Color, Color> {
    val colors = MaterialTheme.colorScheme
    return when (Math.floorMod(index, LINE_COLORS)) {
        0 -> colors.primary to colors.onPrimary
        1 -> colors.tertiary to colors.onTertiary
        else -> colors.secondary to colors.onSecondary
    }
}

/** The steps of one way on a line down the sheet, from where it starts to where it ends. */
@Composable
private fun TripSteps(
    answer: TripAnswer,
    trip: Trip,
    lines: List<String>,
    onBack: (() -> Unit)?,
    onRemind: (Trip, String) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
            if (onBack != null) ActionIcon(OzerIcons.Back, stringResource(R.string.trip_all), onBack)
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = if (onBack == null) 6.dp else 0.dp),
            ) {
                Text(
                    text = stringResource(R.string.trip_minutes, trip.minutes),
                    fontSize = 20.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(
                        R.string.trip_arrive,
                        listOfNotNull(trip.day, "ב-${trip.arrival}").joinToString(" "),
                    ),
                    style = rowTitleStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            trip.reminder(LocalTime.now())?.let { at ->
                ActionIcon(OzerIcons.AlarmAdd, stringResource(R.string.trip_remind), { onRemind(trip, at) })
            }
        }
        Step(StepMark.Start, trip.departure) {
            StepTitle(answer.from ?: stringResource(R.string.trip_start))
        }
        trip.legs.forEachIndexed { i, leg ->
            when (leg) {
                is TripLeg.Walk -> Step(StepMark.Walk) {
                    Text(
                        text = leg.minutes?.let { pluralStringResource(R.plurals.trip_walk_minutes, it, it) }
                            ?: stringResource(R.string.trip_walk),
                        style = rowTitleStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is TripLeg.Ride -> RideSteps(
                    leg,
                    lines.indexOf(leg.line),
                    changes = trip.legs.drop(i + 1).any {
                        it is TripLeg.Ride
                    },
                )
            }
        }
        Step(StepMark.End, trip.arrival, last = true) {
            StepTitle(answer.to ?: stringResource(R.string.trip_end))
        }
    }
}

/** Where to get on, on what and for how long, and where to get off, joined by a bar in the color of the line. */
@Composable
private fun RideSteps(ride: TripLeg.Ride, index: Int, changes: Boolean) {
    val color = lineColors(index).first
    Step(StepMark.On(color, alone = ride.to == null), ride.departure) {
        StepTitle(ride.from.ifEmpty { stringResource(R.string.trip_line, ride.line) })
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 5.dp),
        ) {
            LineBadge(ride.line, index)
            Text(text = rideText(ride), style = rowDetailStyle.copy(fontSize = 14.sp, lineHeight = 18.sp))
        }
    }
    if (ride.to != null) {
        Step(StepMark.Off(color), ride.arrival) {
            StepTitle(ride.to)
            Text(
                text = stringResource(if (changes) R.string.trip_change else R.string.trip_off),
                style = rowDetailStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun rideText(ride: TripLeg.Ride): String {
    val to = ride.to?.let { stringResource(R.string.trip_ride_to, it) } ?: stringResource(R.string.trip_ride)
    val time = ride.minutes?.let { pluralStringResource(R.plurals.trip_ride_minutes, it, it) }
    return listOfNotNull(to, time).joinToString(", ")
}

@Composable
private fun StepTitle(text: String) {
    Text(text = text, style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold))
}

/** What stands beside a step on the line. */
private sealed interface StepMark {
    data object Start : StepMark

    data object Walk : StepMark

    /** The top of a ride's bar; [alone] when no step says where to get off. */
    data class On(val color: Color, val alone: Boolean) : StepMark

    data class Off(val color: Color) : StepMark

    data object End : StepMark
}

@Composable
private fun Step(
    mark: StepMark,
    time: String? = null,
    last: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .semantics(mergeDescendants = true) {},
    ) {
        Rail(mark)
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = if (mark == StepMark.Walk) Alignment.CenterVertically else Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .heightIn(min = 52.dp)
                    .padding(top = 8.dp, bottom = 9.dp, end = 4.dp),
            ) {
                Column(Modifier.weight(1f), content = content)
                if (time != null) Text(text = time, style = rowTitleStyle.copy(fontWeight = FontWeight.Medium))
            }
            if (!last) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/** The part of the line beside one step. */
@Composable
private fun Rail(mark: StepMark) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .width(46.dp)
            .fillMaxHeight(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            when (mark) {
                StepMark.Start -> {
                    val center = Offset(size.width / 2, 20.dp.toPx())
                    drawCircle(colors.primaryContainer, 12.dp.toPx(), center)
                    drawCircle(colors.primary, 8.dp.toPx(), center)
                }

                StepMark.Walk -> dots(colors.outlineVariant)

                is StepMark.On -> bar(mark.color, colors.surface, top = true, bottom = mark.alone)

                is StepMark.Off -> bar(mark.color, colors.surface, top = false, bottom = true)

                StepMark.End -> Unit
            }
        }
        when (mark) {
            StepMark.Walk -> Icon(
                painter = painterResource(OzerIcons.Walk),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(colors.surface)
                    .padding(vertical = 2.dp)
                    .size(24.dp),
            )

            StepMark.End -> Icon(
                painter = painterResource(OzerIcons.Place),
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier
                    .padding(top = 3.dp)
                    .size(32.dp),
            )

            else -> Unit
        }
    }
}

private fun DrawScope.dots(color: Color) {
    val step = 11.dp.toPx()
    var y = step / 2
    while (y < size.height) {
        drawCircle(color, 3.dp.toPx(), Offset(size.width / 2, y))
        y += step
    }
}

/** A ride's bar with the circle of a stop on it: from the stop down, up to the stop, or both. */
private fun DrawScope.bar(color: Color, hole: Color, top: Boolean, bottom: Boolean) {
    val width = 14.dp.toPx()
    val from = if (top) 8.dp.toPx() else 0f
    val to = if (bottom) maxOf(size.height - 12.dp.toPx(), 34.dp.toPx()) else size.height
    val left = (size.width - width) / 2
    val x = size.width / 2
    if (top && bottom) {
        drawRoundRect(color, Offset(left, from), Size(width, to - from), CornerRadius(width / 2))
    } else {
        // Round at the end that ends here, and straight at the one that goes on in the next step.
        val round = if (top) from + width / 2 else to - width / 2
        val straight = if (top) to else from
        drawLine(color, Offset(x, round), Offset(x, straight), width, StrokeCap.Butt)
        drawCircle(color, width / 2, Offset(x, round))
    }
    drawCircle(hole, 5.dp.toPx(), Offset(x, 21.dp.toPx()))
}

/**
 * A stop: its name, and a row for each line and direction with its next departures. A tap on a line sends what
 * [onRequest] gets, to see it alone, and the button at its end calls the lines' centre about it; the one beside the name
 * calls about all of them.
 */
@Composable
internal fun StopView(
    stop: StopAnswer,
    onRequest: (label: String, request: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lines = remember(stop) { stop.lines.map { it.line }.distinct() }
    Column(modifier) {
        Row(
            modifier = Modifier.padding(start = 22.dp, end = 30.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stop.name,
                    fontSize = 18.sp,
                    lineHeight = 23.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.stop_code, stop.code),
                    style = rowDetailStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // With one line it is the button of its row.
            if (stop.call != null && lines.size > 1) {
                CallButton(stringResource(R.string.stop_call_all), onClick = { onRequest(stop.name, stop.call) })
            }
        }
        RowGroup {
            stop.lines.forEach { line ->
                val spoken = stringResource(R.string.trip_line, line.line)
                GroupRow(
                    title = line.headsign,
                    detail = line.then?.let { stringResource(R.string.rows_then, it) },
                    leading = {
                        LineBadge(
                            line = line.line,
                            index = lines.indexOf(line.line),
                            large = true,
                            modifier = Modifier.semantics { contentDescription = spoken },
                        )
                    },
                    trailing = {
                        SoonText(line.first)
                        if (line.call != null) {
                            CallButton(
                                stringResource(R.string.stop_call_line, line.line),
                                onClick = { onRequest(spoken, line.call) },
                            )
                        }
                    },
                    onClick = line.request?.let { request -> { onRequest(spoken, request) } },
                    modifier = if (line.request == null) Modifier.semantics(mergeDescendants = true) {} else Modifier,
                )
            }
        }
    }
}

/** "4 דק׳", or the time of one that is not today with its day above it: side by side they left the direction no room. */
@Composable
private fun SoonText(text: String) {
    val time = text.substringAfterLast(' ').takeIf { ':' in it && it != text }
    Column(horizontalAlignment = Alignment.End) {
        if (time != null) {
            Text(
                text = text.removeSuffix(time).trim(),
                style = rowDetailStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(time ?: text, style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold))
    }
}

/** At the end of a row, a call that is not what a tap on the row does. */
@Composable
internal fun CallButton(description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.offset(x = 6.dp)) {
        Icon(
            painterResource(OzerIcons.Call),
            contentDescription = description,
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

private const val NONE = -1
private const val LINE_COLORS = 3
