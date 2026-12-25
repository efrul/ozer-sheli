package io.github.efrul.ozersheli.assist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.ui.calendar.DayEntry
import io.github.efrul.ozersheli.ui.calendar.EntrySource
import io.github.efrul.ozersheli.ui.calendar.entryColor
import io.github.efrul.ozersheli.ui.calendar.hm
import io.github.efrul.ozersheli.ui.calendar.repeatLabel

/**
 * What there is on a day (docs/design/screens.md §18): the day, with its leaf of the calendar, and under it what is on it
 * by the hour, each in a row of its own. Several days come one after the other, each under its name. [onOpen] gets the
 * key of what was tapped ([AgendaKeys]), with the words that were on it.
 */
@Composable
internal fun AgendaView(
    answer: AgendaAnswer,
    onOpen: (key: String, label: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val day = answer.days.singleOrNull()
    Column(modifier) {
        when {
            answer.isEmpty -> if (day != null) {
                RowGroup(Modifier.padding(top = 10.dp)) { AddRows(day, answer.onlyReminders, onOpen) }
            }

            day != null -> {
                DayHead(day, onClick = { onOpen(AgendaKeys.day(day.date), day.label) })
                RowGroup(Modifier.padding(top = 8.dp)) {
                    day.items.forEach { AgendaRow(it, day, several = false, onOpen) }
                }
            }

            else -> {
                Counts(answer)
                answer.days.forEach { each ->
                    DayName(each, onClick = { onOpen(AgendaKeys.day(each.date), each.label) })
                    RowGroup { each.items.forEach { AgendaRow(it, each, several = true, onOpen) } }
                }
            }
        }
        if (answer.connect) {
            val connect = stringResource(R.string.agenda_connect)
            RowGroup(Modifier.padding(top = 8.dp)) {
                GroupRow(
                    title = connect,
                    icon = OzerIcons.Event,
                    trailingIcon = OzerIcons.Forward,
                    onClick = { onOpen(AgendaKeys.CONNECT, connect) },
                )
            }
        }
    }
}

/** A free day can be filled: an event or a reminder on it. */
@Composable
private fun ColumnScope.AddRows(day: AgendaDay, onlyReminders: Boolean, onOpen: (String, String) -> Unit) {
    val event = stringResource(R.string.event_new)
    val reminder = stringResource(R.string.reminder_new_title)
    if (!onlyReminders) {
        GroupRow(event, icon = OzerIcons.Event, onClick = { onOpen(AgendaKeys.newEvent(day.date), event) })
    }
    GroupRow(reminder, icon = OzerIcons.Notifications, onClick = { onOpen(AgendaKeys.newReminder(day.date), reminder) })
}

/** The day by both dates, one of them on the leaf, and its holiday. A tap opens the calendar on it. */
@Composable
private fun DayHead(day: AgendaDay, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(MaterialTheme.shapes.large)
            .clickable(onClickLabel = stringResource(R.string.agenda_open_calendar), onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Leaf(day)
        Column(Modifier.weight(1f)) {
            Text(
                day.label,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 21.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            // The date that is not on the leaf.
            val other = day.civil.takeIf { day.hebrew != null }
            val detail = listOfNotNull(day.weekday.takeIf { it != day.label }, other).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, style = rowDetailStyle, color = colors.onSurfaceVariant)
            if (day.holiday != null) Holiday(day.holiday)
        }
        Icon(
            painterResource(OzerIcons.Forward),
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun Holiday(name: String) {
    Text(
        name,
        style = rowDetailStyle.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.tertiary,
    )
}

/** "ז׳" over "טבת", as on a leaf of a calendar. */
@Composable
private fun Leaf(day: AgendaDay) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .widthIn(min = 54.dp)
            .background(colors.primaryContainer, RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            day.number,
            fontSize = 21.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onPrimaryContainer,
            maxLines = 1,
        )
        Text(
            day.month,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            color = colors.onPrimaryContainer,
            maxLines = 1,
        )
    }
}

/** "5 אירועים · 2 תזכורות", over several days. */
@Composable
private fun Counts(answer: AgendaAnswer) {
    val entries = answer.days.flatMap { it.items }.map { it.entry }
    val reminders = entries.count { it.source == EntrySource.REMINDER }
    val events = entries.size - reminders
    val parts = listOfNotNull(
        events.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.agenda_events, it, it) },
        reminders.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.agenda_reminders, it, it) },
    )
    Text(
        parts.joinToString(" · "),
        style = MaterialTheme.typography.titleLarge.copy(
            fontSize = 21.sp,
            lineHeight = 27.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        modifier = Modifier
            .padding(horizontal = 22.dp)
            .semantics { heading() },
    )
}

/** "מחר  יום חמישי, ז׳ בטבת · 17 בדצמבר", over the rows of one of several days. A tap opens the calendar on it. */
@Composable
private fun DayName(day: AgendaDay, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dates = listOfNotNull(
        listOfNotNull(day.weekday.takeIf { it != day.label }, day.hebrew).joinToString(", ").ifEmpty { null },
        day.civil,
    ).joinToString(" · ")
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.primary, fontSize = 16.sp)) {
                append(day.label)
            }
            append("  ")
            append(dates)
            if (day.holiday != null) {
                append(" · ")
                withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = colors.tertiary)) { append(day.holiday) }
            }
        },
        style = rowDetailStyle.copy(lineHeight = 20.sp),
        color = colors.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = stringResource(R.string.agenda_open_calendar), onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 5.dp)
            .semantics { heading() },
    )
}

/** An event or a reminder: its hour, in the color of where it is from, its name, and what else there is to know. */
@Composable
private fun AgendaRow(item: AgendaItem, day: AgendaDay, several: Boolean, onOpen: (String, String) -> Unit) {
    val entry = item.entry
    val over = item.state == AgendaState.OVER
    GroupRow(
        title = entry.title,
        detail = detail(item, several),
        leading = { Hour(item) },
        tone = if (item.state == AgendaState.NEXT) RowTone.HIGHLIGHT else RowTone.PLAIN,
        faded = over,
        onClick = { onOpen(AgendaKeys.entry(entry, day.date), entry.title) },
    )
}

@Composable
private fun Hour(item: AgendaItem) {
    val entry = item.entry
    val colors = MaterialTheme.colorScheme
    val time = entry.time
    val over = item.state == AgendaState.OVER
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Box(
            Modifier
                .size(width = 5.dp, height = 32.dp)
                .alpha(if (over) OVER_ALPHA else 1f)
                .background(entryColor(entry.source), CircleShape)
                .clearAndSetSemantics { },
        )
        Text(
            text = if (time != null) hm(time) else stringResource(R.string.calendar_all_day),
            style = if (time != null) rowTitleStyle.copy(fontWeight = FontWeight.SemiBold) else rowDetailStyle,
            color = when (item.state) {
                AgendaState.OVER -> colors.onSurfaceVariant
                AgendaState.LATE -> colors.error
                AgendaState.NEXT -> colors.onPrimaryContainer
                else -> colors.onSurface
            },
            maxLines = 1,
            // The names of a day begin on one line, under "כל היום" too.
            modifier = Modifier.widthIn(min = with(LocalDensity.current) { HOUR_WIDTH.toDp() }),
        )
    }
}

/** "בעוד 40 דקות · עד 11:00 · קפה ג'ו", "תזכורת · כל יום": what the row does not already say, or null. */
@Composable
private fun detail(item: AgendaItem, several: Boolean): String? {
    val entry = item.entry
    return listOfNotNull(
        if (item.state == AgendaState.NOW) stringResource(R.string.agenda_now) else item.away,
        entry.until?.let { stringResource(R.string.calendar_until, hm(it)) },
        stringResource(R.string.calendar_source_reminder).takeIf { entry.source == EntrySource.REMINDER },
        entry.place,
        repeat(entry).takeIf { several },
    ).joinToString(" · ").ifEmpty { null }
}

/** Over several days a reminder that repeats is written once, at its next time, so it says that it comes again. */
@Composable
private fun repeat(entry: DayEntry): String? =
    if (entry.source == EntrySource.REMINDER) entry.repeat?.let { repeatLabel(it) } else null

private const val OVER_ALPHA = 0.45f
private val HOUR_WIDTH = 47.sp
