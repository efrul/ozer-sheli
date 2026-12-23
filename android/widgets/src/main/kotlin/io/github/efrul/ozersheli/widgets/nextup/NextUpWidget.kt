package io.github.efrul.ozersheli.widgets.nextup

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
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
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * The next up widget (2×1, 4×1, 4×2; docs/design/widgets.md): pending reminders, the calendar's coming events (when
 * the app may read the calendar) and the clock app's next alarm, soonest first, with "done" on reminders.
 */
class NextUpWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(NARROW, WIDE, LARGE))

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
            // Nor has the calendar: its events are read again when a redraw comes in another minute.
            val minute = now.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES)
            val events by produceState(initialEvents, minute) { value = deps.upcomingEvents(minute) }
            val items = nextUpItems(reminders, deps.nextAlarm(), events)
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

    internal companion object {
        val NARROW = DpSize(110.dp, 40.dp)
        val WIDE = DpSize(250.dp, 40.dp)
        val LARGE = DpSize(250.dp, 110.dp)
    }
}

/** Also redraws when the next alarm changes (a broadcast that still reaches manifest receivers). */
class NextUpWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NextUpWidget()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED) {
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

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}

/** Marks a reminder done from the widget, as the reminders screen does. */
class CompleteReminderAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[ReminderIdKey] ?: return
        context.widgetDependencies().completeReminder(id)
        NextUpWidget().update(context, glanceId)
    }

    companion object {
        val ReminderIdKey = ActionParameters.Key<Long>("reminder_id")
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

@Composable
private fun NextUpContent(items: List<NextUpItem>, now: ZonedDateTime) {
    val size = LocalSize.current
    when {
        size.height >= NextUpWidget.LARGE.height -> WidgetFrame(
            GlanceModifier.padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
        ) { NextUpList(items, now) }

        size.width >= NextUpWidget.WIDE.width -> WidgetFrame(
            GlanceModifier.padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) { NextUpLine(items.firstOrNull(), now) }

        else -> WidgetFrame(
            GlanceModifier.padding(start = 14.dp, end = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) { NextUpFirst(items.firstOrNull(), now) }
    }
}

/** 4×2: a header with today's date, then the items as a segmented list. */
@Composable
private fun NextUpList(items: List<NextUpItem>, now: ZonedDateTime) {
    val context = LocalContext.current
    val palette = widgetPalette
    val today = now.toLocalDate()
    Column(GlanceModifier.fillMaxSize()) {
        WidgetHeader(
            icon = OzerIcons.Event,
            title = context.getString(R.string.widget_next_up_label),
            onClick = actionStartActivity(WidgetIntents.openReminders(context)),
        ) {
            Text(
                text = "${WidgetDates.shortWeekday(today)} ${WidgetDates.numeric(today)}",
                style = WidgetText.label(palette.contentVariant, 13.sp),
                modifier = GlanceModifier.padding(end = 6.dp),
            )
        }
        Spacer(GlanceModifier.height(8.dp))
        if (items.isEmpty()) {
            EmptyState(
                icon = OzerIcons.Reminder,
                title = context.getString(R.string.widget_next_up_none),
                hint = context.getString(R.string.widget_next_up_create),
                onClick = actionStartActivity(WidgetIntents.openReminders(context, create = true)),
            )
        } else {
            LazyColumn(GlanceModifier.fillMaxSize()) {
                itemsIndexed(items, itemId = { _, item -> item.key }) { index, item ->
                    Column(GlanceModifier.fillMaxWidth()) {
                        ItemSurface(
                            modifier = GlanceModifier.fillMaxWidth().padding(end = 4.dp),
                            position = ItemPosition.of(index, items.size),
                            tone = if (index == 0) palette.highlight.tone else null,
                        ) { NextUpRow(item, first = index == 0, now = now) }
                        Spacer(GlanceModifier.height(2.dp))
                    }
                }
            }
        }
    }
}

/**
 * A row, as on the app's home: the time, red once a reminder's has passed, what it is and when, and "done" (reminders)
 * or the icon of what it is. The [first] one, the soonest, stands out.
 */
@Composable
private fun NextUpRow(item: NextUpItem, first: Boolean, now: ZonedDateTime) {
    val context = LocalContext.current
    val palette = widgetPalette
    val today = now.toLocalDate()
    val at = item.at.atZone(now.zone)
    val text = if (first) palette.highlight.content else palette.onItem
    val variant = if (first) palette.highlight.content else palette.onItemVariant
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
            .tapTarget(item.open(context, at.toLocalDate()), item.title(context)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = WidgetDates.time(at.toLocalTime()),
            style = WidgetText.title(
                color = when {
                    item.overdue(now) -> palette.urgent
                    first -> text
                    else -> palette.onItemAccent
                },
                size = 16.sp,
            ),
            maxLines = 1,
        )
        Spacer(GlanceModifier.width(12.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(text = item.title(context), style = WidgetText.body(text, 15.sp), maxLines = 1)
            Text(
                text = item.subtitle(context, at.toLocalDate(), today),
                style = WidgetText.label(variant),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.width(6.dp))
        when (item) {
            is NextUpItem.Task -> DoneButton(item.id, variant)
            is NextUpItem.Alarm -> Mark(OzerIcons.Alarm, variant)
            is NextUpItem.Event -> Mark(OzerIcons.Event, variant)
        }
    }
}

/** 4×1: the first item on one line, or an empty line with "+". */
@Composable
private fun NextUpLine(item: NextUpItem?, now: ZonedDateTime) {
    val context = LocalContext.current
    val palette = widgetPalette
    Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        if (largeText()) {
            // The line under the text says what it is, so the text gets the icon's room.
            Spacer(GlanceModifier.width(6.dp))
        } else {
            val icon = if (item is NextUpItem.Alarm) OzerIcons.Alarm else OzerIcons.Event
            RoundIcon(icon = icon, index = 0, size = 40.dp)
            Spacer(GlanceModifier.width(10.dp))
        }
        if (item == null) {
            Text(
                text = context.getString(R.string.widget_next_up_none),
                style = WidgetText.body(palette.content, 15.sp),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            NewReminderButton()
        } else {
            val at = item.at.atZone(now.zone)
            Row(
                modifier = GlanceModifier.defaultWeight().tapTarget(
                    item.open(context, at.toLocalDate()),
                    item.title(context),
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = WidgetDates.time(at.toLocalTime()),
                    style = WidgetText.display(item.timeColor(now), 20.sp),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.width(10.dp))
                Column(GlanceModifier.defaultWeight()) {
                    Text(text = item.title(context), style = WidgetText.body(palette.content, 15.sp), maxLines = 1)
                    Text(
                        text = item.subtitle(context, at.toLocalDate(), now.toLocalDate()),
                        style = WidgetText.label(palette.contentVariant),
                        maxLines = 1,
                    )
                }
            }
            if (item is NextUpItem.Task) DoneButton(item.id, palette.content)
        }
    }
}

/** 2×1: the first item's time in large type over its text, and "done". */
@Composable
private fun NextUpFirst(item: NextUpItem?, now: ZonedDateTime) {
    val context = LocalContext.current
    val palette = widgetPalette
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
            Column(
                GlanceModifier.defaultWeight().tapTarget(item.open(context, at.toLocalDate()), item.title(context)),
            ) {
                Text(
                    text = WidgetDates.time(at.toLocalTime()),
                    style = WidgetText.display(item.timeColor(now), if (largeText()) 18.sp else 22.sp),
                    maxLines = 1,
                )
                Text(text = item.title(context), style = WidgetText.body(palette.content, 13.sp), maxLines = 2)
            }
            if (item is NextUpItem.Task) DoneButton(item.id, palette.content)
        }
    }
}

/** "Done" on a reminder: a check in a circle, as on the app's home. */
@Composable
private fun DoneButton(id: Long, color: ColorProvider) {
    PlainIconButton(
        icon = OzerIcons.CheckCircle,
        description = LocalContext.current.getString(R.string.widget_next_up_done),
        onClick = actionRunCallback<CompleteReminderAction>(
            actionParametersOf(CompleteReminderAction.ReminderIdKey to id),
        ),
        modifier = GlanceModifier.size(40.dp),
        color = color,
    )
}

/** The icon at the end of the alarm's row and of an event's. */
@Composable
private fun Mark(icon: Int, color: ColorProvider) {
    Box(GlanceModifier.size(40.dp), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = null,
            modifier = GlanceModifier.size(24.dp),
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

/** "תזכורת", "תזכורת · מחר", "יומן · מחר"; for the alarm, its day ("היום", "מחר"). */
private fun NextUpItem.subtitle(context: Context, date: LocalDate, today: LocalDate): String {
    val day = WidgetDates.day(
        date = date,
        today = today,
        tomorrow = context.getString(R.string.widget_tomorrow),
        yesterday = context.getString(R.string.widget_yesterday),
    )
    return when (this) {
        is NextUpItem.Task -> listOfNotNull(context.getString(R.string.widget_next_up_reminder), day)
            .joinToString(" · ")

        is NextUpItem.Event -> listOfNotNull(context.getString(R.string.widget_next_up_calendar), day)
            .joinToString(" · ")

        is NextUpItem.Alarm -> day ?: context.getString(R.string.widget_today)
    }
}

/**
 * A reminder opens the reminders screen; the alarm opens the clock app's alarms, or the app when no clock app shows
 * them (the tap would do nothing otherwise); an event opens in the phone's calendar app, and one of ours in our calendar,
 * on its day.
 */
private fun NextUpItem.open(context: Context, date: LocalDate): Action = when (this) {
    is NextUpItem.Task -> actionStartActivity(WidgetIntents.openReminders(context))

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
