package io.github.efrul.ozersheli.widgets.nextup

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.itemsIndexed
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.unit.ColorProvider
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetDates
import io.github.efrul.ozersheli.widgets.WidgetEvent
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.config.WidgetStyle
import io.github.efrul.ozersheli.widgets.style.AddButton
import io.github.efrul.ozersheli.widgets.style.EmptyState
import io.github.efrul.ozersheli.widgets.style.ItemPosition
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.PlainIconButton
import io.github.efrul.ozersheli.widgets.style.RoundIcon
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetHeader
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.largeText
import io.github.efrul.ozersheli.widgets.style.largestText
import io.github.efrul.ozersheli.widgets.style.rememberTextRoom
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * The next up widget (docs/design/widgets.md): pending reminders, the calendar's coming events (when the app may read the
 * calendar) and the clock app's next alarm, soonest first, with "done" on reminders. From two rows of cells it is a list,
 * and in one row the first of them.
 */
class NextUpWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        val initialReminders = deps.reminders.pending.first()
        val initialEvents = deps.upcomingEvents(LocalDateTime.now(deps.clock).truncatedTo(ChronoUnit.MINUTES))
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val reminders by deps.reminders.pending.collectAsState(initialReminders)
            // Read on every redraw (each update recomposes): the alarm has no flow, and "today" moves on.
            val now = ZonedDateTime.now(deps.clock)
            // Nor has the phone's calendar: its events are read again when a redraw comes in another minute.
            val minute = now.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES)
            val events by produceState(initialEvents, minute) {
                value = deps.upcomingEvents(minute)
                // An update that comes while this one is still alive only draws again: what changed is read from here.
                deps.calendarChanges.drop(1).collect { value = deps.upcomingEvents(minute) }
            }
            val items = nextUpItems(reminders, deps.nextAlarm(), events)
            val change = nextUpChange(items, now)
            LaunchedEffect(change) { NextUpWidgetReceiver.redrawAt(context, change) }
            WidgetTheme(settings, appearance) { NextUpContent(items, now) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.of(2026, 12, 16)
        val now = today.atTime(8, 30).atZone(zone)
        val texts = context.resources.getStringArray(R.array.widget_sample_reminders)
        val items = texts.mapIndexed { index, text ->
            NextUpItem.Task(index + 1L, text, today.atTime(17 + 3 * index, 0).atZone(zone).toInstant())
        } + NextUpItem.Alarm(today.plusDays(1).atTime(6, 30).atZone(zone).toInstant())
        provideContent { WidgetTheme(WidgetSettings(), AppearanceSettings()) { NextUpContent(items, now) } }
    }
}

/**
 * Also redraws when the next alarm, the clock or the time zone changes (broadcasts that still reach manifest receivers),
 * and when what it shows is over ([redrawAt]).
 */
class NextUpWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NextUpWidget()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in REDRAW_ACTIONS) {
            val pending = goAsync()
            scope.launch {
                try {
                    glanceAppWidget.updateAll(context)
                } finally {
                    pending.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        private const val ACTION_REDRAW = "io.github.efrul.ozersheli.widgets.action.REDRAW_NEXT_UP"
        private val REDRAW_ACTIONS = setOf(
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            ACTION_REDRAW,
        )
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /**
         * Redraws every next up widget soon after [at] ([nextUpChange]). The alarm is inexact and does not wake the
         * device (no permission needed); a later call replaces it.
         */
        fun redrawAt(context: Context, at: Instant) {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            val intent = Intent(context, NextUpWidgetReceiver::class.java).setAction(ACTION_REDRAW)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val operation = PendingIntent.getBroadcast(context, 0, intent, flags)
            alarms.set(AlarmManager.RTC, at.plusSeconds(REDRAW_DELAY_S).toEpochMilli(), operation)
        }

        private const val REDRAW_DELAY_S = 5L
    }
}

/** Marks a reminder done from the widget, as the reminders screen does. */
class CompleteReminderAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[ReminderIdKey] ?: return
        val at = parameters[ReminderAtKey] ?: return
        context.widgetDependencies().completeReminder(id, Instant.ofEpochMilli(at))
        NextUpWidget().update(context, glanceId)
    }

    companion object {
        val ReminderIdKey = ActionParameters.Key<Long>("reminder_id")

        /** The time that was shown, in epoch milliseconds. */
        val ReminderAtKey = ActionParameters.Key<Long>("reminder_at")
    }
}

/** One row of the widget. */
internal sealed interface NextUpItem {
    val at: Instant

    /** A stable id for the list: the reminder's, and a negative one for the alarm. */
    val key: Long

    data class Task(val id: Long, val text: String, override val at: Instant) : NextUpItem {
        override val key: Long get() = id
    }

    data class Alarm(override val at: Instant) : NextUpItem {
        override val key: Long get() = -1L
    }

    /**
     * A calendar event from [at] to [end]: one of the assistant's own calendar ([own]) opens there, and another in the
     * phone's calendar app. [key] counts down from -2, by its place.
     */
    data class Event(
        val eventId: Long,
        val title: String,
        override val at: Instant,
        val end: Instant,
        override val key: Long,
        val own: Boolean = false,
    ) : NextUpItem
}

/**
 * Pending [reminders], the calendar's coming [events] and the next [alarm], soonest first, at most [limit]. Overdue
 * reminders stay, first.
 */
internal fun nextUpItems(
    reminders: List<Reminder>,
    alarm: Instant?,
    events: List<WidgetEvent> = emptyList(),
    limit: Int = MAX_ITEMS,
): List<NextUpItem> {
    val tasks = reminders.map { NextUpItem.Task(it.id, it.text, Instant.ofEpochMilli(it.triggerAt)) }
    val meetings = events.mapIndexed { i, e ->
        NextUpItem.Event(e.id, e.title, e.begin, e.end, key = -2L - i, own = e.own)
    }
    return (tasks + meetings + listOfNotNull(alarm?.let { NextUpItem.Alarm(it) })).sortedBy { it.at }.take(limit)
}

private const val MAX_ITEMS = 12

/**
 * When the widget is no longer right as it was drawn [now]: a reminder's time comes, an event or the alarm is over, or
 * the day in the header is.
 */
internal fun nextUpChange(items: List<NextUpItem>, now: ZonedDateTime): Instant {
    val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant()
    val over = items.map { if (it is NextUpItem.Event) it.end else it.at }
    return (over.filter { it.isAfter(now.toInstant()) } + midnight).min()
}

@Composable
private fun NextUpContent(items: List<NextUpItem>, now: ZonedDateTime) {
    val size = LocalSize.current
    when {
        size.height >= LIST -> WidgetFrame(
            GlanceModifier.padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
        ) { NextUpList(items, now, DpSize(size.width - 20.dp, size.height - 18.dp)) }

        size.width >= LINE -> WidgetFrame(
            GlanceModifier.padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) { NextUpLine(items.firstOrNull(), now, DpSize(size.width - 20.dp, size.height - 8.dp)) }

        else -> WidgetFrame(
            GlanceModifier.padding(start = 14.dp, end = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) { NextUpFirst(items.firstOrNull(), now, DpSize(size.width - 20.dp, size.height - 8.dp)) }
    }
}

/** How the rows of the list are written: in full, or with less beside the text where the widget is narrow. */
private enum class RowForm {
    /** The time, the text over what it is, and the button. */
    WIDE,

    /** The time and what it is over the text, and the button beside them. */
    COMPACT,

    /** The time and the button over the text, which has the row's whole width. */
    NARROW,
}

/** From two rows of cells: a header with today's date, then the items as a segmented list. */
@Composable
private fun NextUpList(items: List<NextUpItem>, now: ZonedDateTime, size: DpSize) {
    val context = LocalContext.current
    val palette = widgetPalette
    val today = now.toLocalDate()
    val room = rememberTextRoom()
    Column(GlanceModifier.fillMaxSize()) {
        WidgetHeader(
            icon = OzerIcons.Event,
            title = context.getString(R.string.widget_next_up_label),
            onClick = actionStartActivity(WidgetIntents.openReminders(context)),
            room = size.width,
            details = listOf(
                "${WidgetDates.shortWeekday(today)} ${WidgetDates.numeric(today)}",
                WidgetDates.numeric(today),
            ),
        )
        Spacer(GlanceModifier.height(8.dp))
        val left = size.height - room.line(17.sp, FontWeight.Bold) - 8.dp
        if (items.isEmpty()) {
            EmptyState(
                icon = OzerIcons.Reminder,
                title = context.getString(R.string.widget_next_up_none),
                hint = context.getString(R.string.widget_next_up_create),
                onClick = actionStartActivity(WidgetIntents.openReminders(context, create = true)),
                room = DpSize(size.width, left),
            )
        } else {
            val beside = size.width - ROW_SIDES - BUTTON
            val form = when {
                beside - room.width(
                    WIDEST_TIME,
                    WidgetText.ROW_TIME.sp,
                    FontWeight.Bold,
                ) - 18.dp >= WIDE_TEXT -> RowForm.WIDE

                beside >= COMPACT_TEXT -> RowForm.COMPACT

                else -> RowForm.NARROW
            }
            LazyColumn(GlanceModifier.fillMaxSize()) {
                itemsIndexed(items, itemId = { _, item -> item.key }) { index, item ->
                    Column(GlanceModifier.fillMaxWidth()) {
                        ItemSurface(
                            modifier = GlanceModifier.fillMaxWidth().padding(end = 4.dp),
                            position = ItemPosition.of(index, items.size),
                            tone = if (index == 0) palette.highlight.tone else null,
                        ) {
                            NextUpRow(item, first = index == 0, now = now, form = form, width = size.width)
                        }
                        Spacer(GlanceModifier.height(2.dp))
                    }
                }
            }
        }
    }
}

/**
 * A row, as on the app's home and in the same sizes of text: the time, red once a reminder's has passed, what it is and when, and "done" (reminders)
 * or the icon of what it is. The [first] one, the soonest, stands out.
 */
@Composable
private fun NextUpRow(item: NextUpItem, first: Boolean, now: ZonedDateTime, form: RowForm, width: Dp) {
    val context = LocalContext.current
    val palette = widgetPalette
    val today = now.toLocalDate()
    val at = item.at.atZone(now.zone)
    val color = if (first) palette.highlight.content else palette.onItem
    val variant = if (first) palette.highlight.content else palette.onItemVariant
    val room = rememberTextRoom()
    // The time is never cut: with a very large font it is smaller.
    val beside = if (form == RowForm.NARROW) width - NARROW_SIDES - SMALL_BUTTON else width - ROW_SIDES - BUTTON
    val large = largestText(LEAST_TIME, WidgetText.ROW_TIME) {
        room.width(WIDEST_TIME, it, FontWeight.Bold) <= beside
    }
    val time = @Composable { modifier: GlanceModifier ->
        Text(
            text = WidgetDates.time(at.toLocalTime()),
            style = WidgetText.title(
                color = when {
                    item.overdue(now) -> palette.urgent
                    first -> color
                    else -> palette.onItemAccent
                },
                size = large,
            ),
            maxLines = 1,
            modifier = modifier,
        )
    }
    val title = @Composable { lines: Int ->
        Text(text = item.title(context), style = WidgetText.body(color, WidgetText.ROW.sp), maxLines = lines)
    }
    val subtitle = @Composable { text: String ->
        Text(text = text, style = WidgetText.label(variant), maxLines = 1)
    }
    val button = @Composable { side: Dp ->
        when (item) {
            is NextUpItem.Task -> DoneButton(item, variant, side)
            is NextUpItem.Alarm -> Mark(OzerIcons.Alarm, variant, side)
            is NextUpItem.Event -> Mark(OzerIcons.Event, variant, side)
        }
    }
    val tap = GlanceModifier.fillMaxWidth().tapTarget(item.open(context, at.toLocalDate()), item.title(context))
    if (form == RowForm.NARROW) {
        Column(tap.padding(start = 10.dp, end = 6.dp, top = 2.dp, bottom = ROW_GAP)) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                time(GlanceModifier.defaultWeight())
                button(SMALL_BUTTON)
            }
            title(2)
            item.day(context, at.toLocalDate(), today)?.let { subtitle(it) }
        }
        return
    }
    Row(
        modifier = tap.padding(start = 12.dp, end = 6.dp, top = ROW_GAP, bottom = ROW_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (form == RowForm.WIDE) {
            time(GlanceModifier)
            Spacer(GlanceModifier.width(12.dp))
            Column(GlanceModifier.defaultWeight()) {
                title(2)
                subtitle(item.subtitle(context, at.toLocalDate(), today))
            }
        } else {
            Column(GlanceModifier.defaultWeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    time(GlanceModifier)
                    // What it is, or at least which day it is on.
                    val left =
                        width - ROW_SIDES - BUTTON - 4.dp - room.width(WIDEST_TIME, large, FontWeight.Bold) - 8.dp
                    listOfNotNull(
                        item.subtitle(context, at.toLocalDate(), today),
                        item.day(context, at.toLocalDate(), today),
                    )
                        .firstOrNull { room.width(it, 12.sp, FontWeight.Medium) <= left }
                        ?.let {
                            Spacer(GlanceModifier.width(8.dp))
                            subtitle(it)
                        }
                }
                title(2)
            }
        }
        Spacer(GlanceModifier.width(6.dp))
        button(BUTTON)
    }
}

/** One row of three or more cells: the first item on one line, or an empty line with "+". */
@Composable
private fun NextUpLine(item: NextUpItem?, now: ZonedDateTime, size: DpSize) {
    val context = LocalContext.current
    val palette = widgetPalette
    val room = rememberTextRoom()
    // The line under the text says what it is, so the text gets the icon's room where it is tight.
    val icon = size.width >= ICON_LINE && !largeText()
    Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        if (icon) {
            RoundIcon(if (item is NextUpItem.Alarm) OzerIcons.Alarm else OzerIcons.Event, index = 0, size = 44.dp)
            Spacer(GlanceModifier.width(10.dp))
        } else {
            Spacer(GlanceModifier.width(6.dp))
        }
        if (item == null) {
            Text(
                text = context.getString(R.string.widget_next_up_none),
                style = WidgetText.body(palette.content, WidgetText.ROW.sp),
                maxLines = 2,
                modifier = GlanceModifier.defaultWeight(),
            )
            NewReminderButton()
        } else {
            val at = item.at.atZone(now.zone)
            val title = item.title(context)
            val time = largestText(18, WidgetText.ROW_TIME) {
                room.width(WIDEST_TIME, it, FontWeight.Bold) <= size.width * TIME_SHARE
            }
            val width = size.width - (if (icon) 54.dp else 6.dp) - room.width(WIDEST_TIME, time, FontWeight.Bold) -
                12.dp - (if (item is NextUpItem.Task) BUTTON else 0.dp)
            val left = size.height - room.line(12.sp, FontWeight.Medium)
            val text = largestText(15, WidgetText.ROW) { room.width(title, it) <= width && room.line(it) <= left }
            Row(
                modifier = GlanceModifier.defaultWeight().tapTarget(item.open(context, at.toLocalDate()), title),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = WidgetDates.time(at.toLocalTime()),
                    style = WidgetText.display(item.timeColor(now), time),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.width(12.dp))
                Column(GlanceModifier.defaultWeight()) {
                    Text(
                        text = title,
                        style = WidgetText.body(palette.content, text),
                        maxLines = if (room.line(text) * 2 <= left) 2 else 1,
                    )
                    Text(
                        text = item.subtitle(context, at.toLocalDate(), now.toLocalDate()),
                        style = WidgetText.label(palette.contentVariant),
                        maxLines = 1,
                    )
                }
            }
            if (item is NextUpItem.Task) DoneButton(item, palette.content)
        }
    }
}

/** One row of two cells: the first item's time in large type over its text, and "done". */
@Composable
private fun NextUpFirst(item: NextUpItem?, now: ZonedDateTime, size: DpSize) {
    val context = LocalContext.current
    val palette = widgetPalette
    val room = rememberTextRoom()
    Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        if (item == null) {
            Text(
                text = context.getString(R.string.widget_next_up_none),
                style = WidgetText.body(palette.content, 14.sp),
                maxLines = 2,
                modifier = GlanceModifier.defaultWeight(),
            )
            NewReminderButton()
        } else {
            val at = item.at.atZone(now.zone)
            val title = item.title(context)
            val width = size.width - if (item is NextUpItem.Task) BUTTON else 0.dp
            val lines = room.lines(title, 13.sp, width = width).coerceAtMost(2)
            val time = largestText(18, WidgetText.ROW_TIME) {
                room.width(WIDEST_TIME, it, FontWeight.Bold) <= width &&
                    room.line(it, FontWeight.Bold) + room.line(13.sp) * lines <= size.height
            }.let { time ->
                if (room.width(WIDEST_TIME, time, FontWeight.Bold) <= width) return@let time
                largestText(LEAST_TIME, 18) { room.width(WIDEST_TIME, it, FontWeight.Bold) <= width }
            }
            val left = size.height - room.line(time, FontWeight.Bold)
            val text = largestText(13, WidgetText.ROW) {
                room.height(title, it, width = width) <= left && room.lines(title, it, width = width) <= lines
            }
            Column(GlanceModifier.defaultWeight().tapTarget(item.open(context, at.toLocalDate()), title)) {
                Text(
                    text = WidgetDates.time(at.toLocalTime()),
                    style = WidgetText.display(item.timeColor(now), time),
                    maxLines = 1,
                )
                Text(
                    text = title,
                    style = WidgetText.body(palette.content, text),
                    maxLines = if (room.line(text) * lines <= left) lines else 1,
                )
            }
            if (item is NextUpItem.Task) DoneButton(item, palette.content)
        }
    }
}

/** "Done" on a reminder: a check in a circle, as on the app's home. */
@Composable
private fun DoneButton(task: NextUpItem.Task, color: ColorProvider, side: Dp = BUTTON) {
    PlainIconButton(
        icon = OzerIcons.CheckCircle,
        description = LocalContext.current.getString(R.string.widget_next_up_done),
        onClick = actionRunCallback<CompleteReminderAction>(
            actionParametersOf(
                CompleteReminderAction.ReminderIdKey to task.id,
                CompleteReminderAction.ReminderAtKey to task.at.toEpochMilli(),
            ),
        ),
        modifier = GlanceModifier.size(side),
        color = color,
    )
}

/** The icon at the end of the alarm's row and of an event's. */
@Composable
private fun Mark(icon: Int, color: ColorProvider, side: Dp) {
    Box(GlanceModifier.size(side), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = null,
            modifier = GlanceModifier.size(if (side < BUTTON) 20.dp else 24.dp),
            colorFilter = ColorFilter.tint(color),
        )
    }
}

@Composable
private fun NewReminderButton() {
    val context = LocalContext.current
    AddButton(
        description = context.getString(R.string.widget_next_up_new),
        onClick = actionStartActivity(WidgetIntents.openReminders(context, create = true)),
        size = 40.dp,
    )
}

/** A reminder whose time has passed and that is still not done. */
private fun NextUpItem.overdue(now: ZonedDateTime): Boolean = this is NextUpItem.Task && at.isBefore(now.toInstant())

/** The time where it stands on the widget itself. The vivid style's background takes no red. */
@Composable
private fun NextUpItem.timeColor(now: ZonedDateTime): ColorProvider = with(widgetPalette) {
    if (overdue(now) && style != WidgetStyle.VIVID) urgent else content
}

private fun NextUpItem.title(context: Context): String = when (this) {
    is NextUpItem.Task -> text
    is NextUpItem.Alarm -> context.getString(R.string.widget_next_up_alarm)
    is NextUpItem.Event -> title.ifBlank { context.getString(R.string.widget_next_up_event) }
}

/** "מחר", "יום שישי"; null for today. */
private fun NextUpItem.day(context: Context, date: LocalDate, today: LocalDate): String? = WidgetDates.day(
    date = date,
    today = today,
    tomorrow = context.getString(R.string.widget_tomorrow),
    yesterday = context.getString(R.string.widget_yesterday),
)

/** "תזכורת", "תזכורת · מחר", "יומן · מחר"; for the alarm, its day ("היום", "מחר"). */
private fun NextUpItem.subtitle(context: Context, date: LocalDate, today: LocalDate): String {
    val day = day(context, date, today)
    return when (this) {
        is NextUpItem.Task -> listOfNotNull(context.getString(R.string.widget_next_up_reminder), day)
            .joinToString(" · ")

        is NextUpItem.Event -> listOfNotNull(context.getString(R.string.widget_next_up_calendar), day)
            .joinToString(" · ")

        is NextUpItem.Alarm -> day ?: context.getString(R.string.widget_today)
    }
}

/**
 * A reminder opens in its editor, over the reminders screen; the alarm opens the clock app's alarms, or the app when no clock app shows
 * them (the tap would do nothing otherwise); an event opens in the phone's calendar app, and one of ours in our calendar,
 * on its day.
 */
private fun NextUpItem.open(context: Context, date: LocalDate): Action = when (this) {
    is NextUpItem.Task -> actionStartActivity(WidgetIntents.openReminders(context, id = id))

    is NextUpItem.Event -> actionStartActivity(
        if (own) {
            WidgetIntents.openCalendar(context, date)
        } else {
            WidgetIntents.openCalendarEvent(context, eventId, at.toEpochMilli(), end.toEpochMilli())
        },
    )

    is NextUpItem.Alarm -> {
        val alarms = Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val clock = alarms.resolveActivity(context.packageManager) != null
        actionStartActivity(if (clock) alarms else WidgetIntents.openApp(context))
    }
}

/** From this height the widget is a list, and from this width one row of cells says what the item is too. */
private val LIST = 130.dp
private val LINE = 200.dp
private val ICON_LINE = 280.dp

/** The room of a title that is read at a glance, beside the time and under it. */
private val WIDE_TEXT = 140.dp
private val COMPACT_TEXT = 100.dp

/** What the two sides of a row take, with the gap before its button. */
private val ROW_SIDES = 28.dp
private val ROW_GAP = 8.dp
private val BUTTON = 40.dp

/** The same in a narrow row, whose button is smaller. */
private val NARROW_SIDES = 22.dp
private val SMALL_BUTTON = 32.dp
private const val TIME_SHARE = 0.3f
private const val WIDEST_TIME = "20:00"

/** The least size of a time, for where the system font is very large and there is hardly any room. */
private const val LEAST_TIME = 8
