package io.github.efrul.ozersheli.widgets.month

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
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
import androidx.glance.text.TextAlign
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetDay
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.WidgetMonth
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.EmptyState
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.PlainIconButton
import io.github.efrul.ozersheli.widgets.style.Tone
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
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
import java.time.LocalDate
import java.time.ZoneId

/**
 * "חודש" (U34, docs/design/widgets.md; sketch `widgets-cal`): the month of today as the calendar shows it (U21), in the
 * kind of month last chosen there, Gregorian or Hebrew, with both dates in each day and the calendar's dots. A tap on
 * a day opens the calendar on it, and "+" a new event on today. It redraws at midnight, when the clock or the time zone
 * changes, and when our events change.
 */
class MonthWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(MONTH))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        val today = LocalDate.now(deps.clock)
        // Read when it is drawn: each update draws the month of the day it is drawn on.
        val month = deps.month(today)
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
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
        val MONTH = DpSize(250.dp, 180.dp)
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
            )
        }
        return
    }
    WidgetFrame(GlanceModifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
        Column(GlanceModifier.fillMaxSize()) {
            Header(month, today)
            Spacer(GlanceModifier.height(2.dp))
            Weekdays()
            month.weeks.forEach { week ->
                Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    week.forEach { day -> DayCell(day, day.date == today, GlanceModifier.defaultWeight()) }
                }
            }
        }
    }
}

/**
 * The month's name in the calendar it follows and in the other ("דצמבר 2026 · טבת תשפ״ז"), opening the calendar, and
 * "+" for a new event on today. With large text the other name and the icon make room first.
 */
@Composable
private fun Header(month: WidgetMonth, today: LocalDate) {
    val context = LocalContext.current
    val palette = widgetPalette
    val large = largeText()
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = GlanceModifier.defaultWeight().tapTarget(
                actionStartActivity(WidgetIntents.openCalendar(context, today)),
                context.getString(R.string.widget_month_open),
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!large) {
                Image(
                    provider = ImageProvider(OzerIcons.byName("calendar")),
                    contentDescription = null,
                    modifier = GlanceModifier.size(18.dp),
                    colorFilter = ColorFilter.tint(palette.content),
                )
                Spacer(GlanceModifier.width(6.dp))
            }
            Text(text = month.title, style = WidgetText.title(palette.content, 15.sp), maxLines = 1)
            if (!large) {
                Text(
                    text = " · ${month.subtitle}",
                    style = WidgetText.body(palette.contentVariant, 13.sp),
                    maxLines = 1,
                )
            }
        }
        PlainIconButton(
            icon = OzerIcons.Add,
            description = context.getString(R.string.widget_month_add),
            onClick = actionStartActivity(WidgetIntents.openCalendar(context, today, create = true)),
            modifier = GlanceModifier.size(36.dp),
        )
    }
}

/** "א׳" to "ש׳", Sunday first: in the RTL layout Sunday is on the right, as in the calendar. */
@Composable
private fun Weekdays() {
    val palette = widgetPalette
    val names = LocalContext.current.resources.getStringArray(R.array.widget_month_weekdays)
    Row(GlanceModifier.fillMaxWidth()) {
        names.forEach { name ->
            Text(
                text = name,
                style = WidgetText.label(palette.contentVariant, 11.sp).copy(textAlign = TextAlign.Center),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
        }
    }
}

/**
 * One day: its date in the month's calendar large and the other under it, today on the accent, the days of the months
 * around it in the secondary color. A dot of the calendar colors the other date: the accent for an event, bold for a
 * Hebrew date or a holiday. A tap opens the calendar on it.
 */
@Composable
private fun DayCell(day: WidgetDay, today: Boolean, modifier: GlanceModifier) {
    val context = LocalContext.current
    val palette = widgetPalette
    val main = when {
        today -> palette.onAccent
        day.inMonth -> palette.content
        else -> palette.contentVariant
    }
    val other = when {
        today -> palette.onAccent
        day.event && day.inMonth -> palette.accent
        else -> palette.contentVariant
    }
    val large = largeText()
    ItemSurface(
        modifier = modifier.fillMaxHeight().padding(1.dp).tapTarget(
            actionStartActivity(WidgetIntents.openCalendar(context, day.date)),
            context.getString(R.string.widget_month_day, day.main, day.other),
        ),
        tone = Tone(palette.accent, alpha = if (today) 1f else 0f),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = day.main,
                style = WidgetText.body(main, if (large) 13.sp else 14.sp).copy(
                    fontWeight = if (day.inMonth) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
            )
            Text(
                text = day.other,
                style = WidgetText.label(other, if (large) 9.sp else 10.sp).copy(
                    fontWeight = if (day.hebrewMark || day.event) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
            )
        }
    }
}

/** The picker preview's month: December 2026 of the sketch, without the Hebrew dates the app would compute. */
private fun sampleMonth(context: Context, today: LocalDate): WidgetMonth {
    val first = today.withDayOfMonth(1)
    val start = first.minusDays(first.dayOfWeek.value % 7L)
    val days = (0 until 35).map { start.plusDays(it.toLong()) }.map { date ->
        WidgetDay(date, date.dayOfMonth.toString(), "", inMonth = date.month == today.month)
    }
    return WidgetMonth(
        title = context.getString(R.string.widget_month_sample_title),
        subtitle = context.getString(R.string.widget_month_sample_subtitle),
        hebrew = false,
        weeks = days.chunked(MonthWidget.DAYS_IN_WEEK),
    )
}
