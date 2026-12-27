package io.github.efrul.ozersheli.widgets.month

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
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
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetDay
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.WidgetMark
import io.github.efrul.ozersheli.widgets.WidgetMonth
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.AddButton
import io.github.efrul.ozersheli.widgets.style.EmptyState
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.PlainIconButton
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * "חודש" (U34, docs/design/widgets.md): a month as the calendar shows it (U21), in the kind of month last chosen there,
 * Gregorian or Hebrew, with the dates that the calendar's settings show, holidays filled and a small bar for each thing
 * a day has. The arrows go to the months around it until the day is over. A tap on a day opens the calendar on it, and
 * "+" a new event on today. It redraws at midnight, when the clock or the time zone changes, and when our events change.
 */
class MonthWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    // The size of the days, and of what is written in them, follows the room there is.
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        val today = LocalDate.now(deps.clock)
        val firstOffset = ShownMonth.offset(getAppWidgetState(context, PreferencesGlanceStateDefinition, id), today)
        val firstMonth = deps.month(today, firstOffset)
        provideContent {
            val state = currentState<Preferences>()
            val settings = WidgetSettings.from(state)
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val offset = ShownMonth.offset(state, today)
            val month by produceState(firstMonth, offset) {
                if (offset != firstOffset || value !== firstMonth) value = deps.month(today, offset)
                // An update that comes while this one is still alive only draws again: what changed is read from here.
                combine(deps.calendarChanges, deps.reminders.pending, deps.settings.calendar) { _, _, _ -> }
                    .drop(1)
                    .collect { value = deps.month(today, offset) }
            }
            LaunchedEffect(today) { MonthWidgetReceiver.redrawAfter(context, today, deps.clock.zone) }
            WidgetTheme(settings, appearance) { MonthContent(month, today) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val today = LocalDate.of(2026, 12, 16)
        val month = sampleMonth(context, today)
        provideContent {
            WidgetTheme(WidgetSettings(), AppearanceSettings()) { MonthContent(month, today) }
        }
    }

    internal companion object {
        const val DAYS_IN_WEEK = 7
    }
}

/** Also redraws at midnight, and when the clock or the time zone changes. */
class MonthWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MonthWidget()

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
        private const val ACTION_REDRAW = "io.github.efrul.ozersheli.widgets.action.REDRAW_MONTH"
        private val REDRAW_ACTIONS = setOf(
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            ACTION_REDRAW,
        )
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Redraws every month widget soon after the midnight that ends [today]; inexact, without waking the phone. */
        fun redrawAfter(context: Context, today: LocalDate, zone: ZoneId) {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            val intent = Intent(context, MonthWidgetReceiver::class.java).setAction(ACTION_REDRAW)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val operation = PendingIntent.getBroadcast(context, 0, intent, flags)
            val midnight = today.plusDays(1).atStartOfDay(zone).toInstant().plusSeconds(REDRAW_DELAY_S)
            alarms.set(AlarmManager.RTC, midnight.toEpochMilli(), operation)
        }

        private const val REDRAW_DELAY_S = 5L
    }
}

/** Which month an instance shows: as many months from this one as its arrows went, until the day is over. */
internal object ShownMonth {
    private val OffsetKey = intPreferencesKey("month.offset")
    private val DayKey = longPreferencesKey("month.offset_day")

    fun offset(state: Preferences, today: LocalDate): Int =
        state[OffsetKey]?.takeIf { state[DayKey] == today.toEpochDay() } ?: 0

    fun move(state: MutablePreferences, today: LocalDate, months: Int) {
        state[OffsetKey] = (offset(state, today) + months).coerceIn(-FARTHEST, FARTHEST)
        state[DayKey] = today.toEpochDay()
    }

    private const val FARTHEST = 240
}

/** An arrow of the header: to the month before this one, or to the one after it. */
class MoveMonthAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val months = parameters[MonthsKey] ?: return
        val today = LocalDate.now(context.widgetDependencies().clock)
        updateAppWidgetState(context, glanceId) { ShownMonth.move(it, today, months) }
        MonthWidget().update(context, glanceId)
    }

    companion object {
        val MonthsKey = ActionParameters.Key<Int>("months")
    }
}

@Composable
private fun MonthContent(month: WidgetMonth?, today: LocalDate) {
    val context = LocalContext.current
    if (month == null) {
        WidgetFrame {
            EmptyState(
                icon = OzerIcons.byName("calendar"),
                title = context.getString(R.string.widget_month_label),
                hint = context.getString(R.string.widget_month_open),
                onClick = actionStartActivity(WidgetIntents.openCalendar(context, today)),
                room = LocalSize.current,
            )
        }
        return
    }
    val size = LocalSize.current
    val days = size.height - PADDING * 2 - HEADER - HEADER_GAP - WEEKDAYS
    val tile = DpSize((size.width - PADDING * 2) / WEEK - DAY_GAP * 2, days / month.weeks.size - DAY_GAP * 2)
    val room = rememberTextRoom()
    val widest = remember(month) { month.weeks.flatten().maxOf { room.aspect(it.main, FontWeight.Bold) } }
    val texts = DayTexts(tile, both = month.subtitle != null, widest)
    WidgetFrame(GlanceModifier.padding(PADDING)) {
        Column(GlanceModifier.fillMaxSize()) {
            // The name of the month is read whole, however large the font is.
            val name = largestText(8, 14) {
                room.width(month.title, it, FontWeight.Bold) <= size.width - PADDING * 2 - HEADER * 3 - ADD_GAP
            }
            Header(month, today, name)
            Spacer(GlanceModifier.height(HEADER_GAP))
            AndroidRemoteViews(
                remoteViews = MonthGrid(context, widgetPalette, texts).views(month, today),
                modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            )
        }
    }
}

/**
 * The month's name in the calendar it follows, and under it in the other one, between arrows to the months around it; a
 * tap opens the calendar on it. Beside it "+", a new event on today. With large text the other name makes room.
 */
@Composable
private fun Header(month: WidgetMonth, today: LocalDate, name: TextUnit) {
    val context = LocalContext.current
    val palette = widgetPalette
    val shown = if (month.weeks.any { week -> week.any { it.inMonth && it.date == today } }) today else month.first
    Row(GlanceModifier.fillMaxWidth().height(HEADER), verticalAlignment = Alignment.CenterVertically) {
        ItemSurface(
            modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
            pill = true,
            tone = palette.quiet,
        ) {
            Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Arrow(OzerIcons.ChevronStart, R.string.widget_month_previous, months = -1)
                Column(
                    modifier = GlanceModifier.defaultWeight().fillMaxHeight().tapTarget(
                        actionStartActivity(WidgetIntents.openCalendar(context, shown)),
                        context.getString(R.string.widget_month_open_on, month.title),
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = month.title, style = WidgetText.title(palette.content, name), maxLines = 1)
                    val subtitle = month.subtitle
                    if (subtitle != null && !largeText()) {
                        Text(text = subtitle, style = WidgetText.label(palette.contentVariant, 11.sp), maxLines = 1)
                    }
                }
                Arrow(OzerIcons.Forward, R.string.widget_month_next, months = 1)
            }
        }
        Spacer(GlanceModifier.width(ADD_GAP))
        AddButton(
            description = context.getString(R.string.widget_month_add),
            onClick = actionStartActivity(WidgetIntents.openCalendar(context, today, create = true)),
            size = HEADER,
        )
    }
}

@Composable
private fun Arrow(@DrawableRes icon: Int, @StringRes label: Int, months: Int) {
    PlainIconButton(
        icon = icon,
        description = LocalContext.current.getString(label),
        onClick = actionRunCallback<MoveMonthAction>(actionParametersOf(MoveMonthAction.MonthsKey to months)),
        modifier = GlanceModifier.size(HEADER),
    )
}

private val PADDING = 8.dp
private val HEADER = 40.dp
private val HEADER_GAP = 4.dp
private val ADD_GAP = 6.dp

/** As in `layout/widget_month_grid` and `layout/widget_month_day`: the names of the days, and around a day's tile. */
private val WEEKDAYS = 17.dp
private val DAY_GAP = 1.dp
private const val WEEK = 7

/** The picker preview's month, December 2026, with its Hebrew dates, Chanuka and a few events. */
private fun sampleMonth(context: Context, today: LocalDate): WidgetMonth {
    val first = today.withDayOfMonth(1)
    val start = first.minusDays(first.dayOfWeek.value % 7L)
    val hebrew = context.resources.getStringArray(R.array.widget_month_sample_hebrew)
    val days = (0 until 35).map { start.plusDays(it.toLong()) }.map { date ->
        val inMonth = date.month == today.month
        WidgetDay(
            date = date,
            main = date.dayOfMonth.toString(),
            other = if (inMonth) hebrew[date.dayOfMonth - 1] else "",
            inMonth = inMonth,
            holiday = inMonth && date.dayOfMonth in 5..12,
            marks = SAMPLE_MARKS[date.dayOfMonth].orEmpty(),
        )
    }
    return WidgetMonth(
        title = context.getString(R.string.widget_month_sample_title),
        subtitle = context.getString(R.string.widget_month_sample_subtitle),
        first = first,
        weeks = days.chunked(MonthWidget.DAYS_IN_WEEK),
    )
}

private val SAMPLE_MARKS = mapOf(
    16 to listOf(WidgetMark.EVENT, WidgetMark.REMINDER),
    18 to listOf(WidgetMark.EVENT),
    22 to listOf(WidgetMark.REMINDER),
    29 to listOf(WidgetMark.EVENT, WidgetMark.DEVICE),
)
