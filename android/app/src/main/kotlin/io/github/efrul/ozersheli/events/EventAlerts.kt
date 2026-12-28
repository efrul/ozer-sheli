package io.github.efrul.ozersheli.events

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.alerts.Alert
import io.github.efrul.ozersheli.alerts.AlertButton
import io.github.efrul.ozersheli.alerts.AlertKind
import io.github.efrul.ozersheli.alerts.Alerts
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.repo.EventsRepository
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** An alert that was put off ("נודניק"): of event [id] on [day], to come again at [at]. */
data class PutOff(val id: Long, val day: LocalDate, val at: Instant)

/** What [EventAlerts] keeps between processes. */
interface EventAlertStore {
    /** Until when the alerts that came due were shown, or null before the first time. */
    var checked: Instant?
    var putOff: List<PutOff>
}

/** In preferences of its own: a time, and a line `id|day|at` for each alert that was put off. */
class PrefsEventAlertStore(context: Context) : EventAlertStore {
    private val prefs = context.getSharedPreferences("event_alerts", Context.MODE_PRIVATE)

    override var checked: Instant?
        get() = prefs.getLong(CHECKED, -1L).takeIf { it >= 0 }?.let(Instant::ofEpochMilli)
        set(value) = prefs.edit().putLong(CHECKED, value?.toEpochMilli() ?: -1L).apply()

    override var putOff: List<PutOff>
        get() = prefs.getString(PUT_OFF, null).orEmpty().lines().mapNotNull(::decode)
        set(value) = prefs.edit()
            .putString(PUT_OFF, value.joinToString("\n") { "${it.id}|${it.day}|${it.at.toEpochMilli()}" })
            .apply()

    private fun decode(line: String): PutOff? = runCatching {
        val (id, day, at) = line.split('|')
        PutOff(id.toLong(), LocalDate.parse(day), Instant.ofEpochMilli(at.toLong()))
    }.getOrNull()

    private companion object {
        const val CHECKED = "checked"
        const val PUT_OFF = "put_off"
    }
}

/**
 * The alerts of the assistant's own events (ADR-0020), with no calendar app and no account. One alarm is set, for the
 * next alert of all ([reschedule]); it shows what came due since the last time, and sets the one after it. So nothing
 * has to be cleared when an event changes, and what came due while the phone was off is shown when it starts, unless
 * the event is over by then.
 */
class EventAlerts(
    private val context: Context,
    private val clock: Clock,
    private val events: EventsRepository,
    private val style: suspend () -> AlertStyle,
    private val store: EventAlertStore = PrefsEventAlertStore(context),
) {
    private val alarms: AlarmManager get() = context.getSystemService(AlarmManager::class.java)
    private val lock = Mutex()

    /**
     * Shows what came due and sets the alarm for the next one: when that alarm goes off, after any change of the
     * events, and each time the process, the phone or the clock starts anew.
     */
    suspend fun reschedule() = lock.withLock {
        val now = clock.instant()
        val zone = clock.zone
        // The first time there is nothing to catch up with; a clock that was moved back starts from its new time.
        val since = (store.checked ?: now).coerceAtMost(now)
        // An alert a week before an event is of an event that starts later: the oldest that matters starts a day back.
        val all = events.withAlerts(since.minus(Duration.ofDays(EVENT_LASTS_DAYS)))
        val (again, later) = store.putOff.partition { it.at <= now }
        val due = EventAlertTimes.between(all, since, now, zone) + again.mapNotNull { put ->
            events.get(put.id)?.let { EventAlert(it, put.day, put.at) }
        }
        val way = if (due.isEmpty()) null else style()
        due.filter { it.over(zone) > now }.distinctBy { it.event.id to it.day }
            .forEach { Alerts.show(context, alertOf(it, way ?: AlertStyle.SOUND, now.atZone(zone).toLocalDate())) }
        store.checked = now
        if (again.isNotEmpty()) store.putOff = later
        arm(listOfNotNull(EventAlertTimes.next(all, now, zone)?.at, later.minOfOrNull { it.at }).minOrNull())
    }

    /** "נודניק": the alert of event [id] on [day] comes again in [minutes]. */
    suspend fun putOff(id: Long, day: LocalDate, minutes: Long = PUT_OFF_MINUTES) {
        lock.withLock {
            val again = PutOff(id, day, clock.instant().plus(Duration.ofMinutes(minutes)))
            store.putOff = store.putOff.filterNot { it.id == id && it.day == day } + again
        }
        reschedule()
    }

    /**
     * Forgets what was put off, after a restore: its events are gone, and their ids may be of others. With [until],
     * when the events that are back were put aside: what came due since was shown nowhere, and the next [reschedule]
     * shows it.
     */
    suspend fun forgetPutOff(until: Instant? = null) = lock.withLock {
        store.putOff = emptyList()
        if (until != null && store.checked?.isAfter(until) == true) store.checked = until
    }

    private fun arm(at: Instant?) {
        val operation = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, EventAlertReceiver::class.java).setAction(EventAlertReceiver.ACTION_FIRE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) {
            alarms.cancel(operation)
            return
        }
        val millis = at.toEpochMilli()
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
            }
        } catch (_: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
        }
    }

    private fun alertOf(alert: EventAlert, way: AlertStyle, today: LocalDate): Alert {
        val event = alert.event
        val key = "event-${event.id}-${alert.day}"
        fun button(label: Int, action: String) = AlertButton(
            context.getString(label),
            EventAlertReceiver.intent(context, action, event.id, alert.day, key),
        )
        return Alert(
            key = key,
            kind = AlertKind.EVENT,
            title = event.title,
            text = alertText(event, alert.day, today, clock.zone),
            style = event.alertStyle ?: way,
            open = PendingIntent.getActivity(
                context,
                key.hashCode(),
                WidgetIntents.openCalendar(context, alert.day),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
            buttons = listOf(
                button(R.string.event_alert_close, EventAlertReceiver.ACTION_CLOSE),
                button(R.string.reminder_action_snooze, EventAlertReceiver.ACTION_PUT_OFF),
            ),
        )
    }

    companion object {
        const val PUT_OFF_MINUTES = 10L

        /** How far back an event may have started and not be over: an alert is late by no more. */
        private const val EVENT_LASTS_DAYS = 2L

        /** "היום ב-10:00 · בית הכנסת", "מחר, י״ז בתמוז": when it is, and where. */
        internal fun alertText(event: CalendarEvent, day: LocalDate, today: LocalDate, zone: ZoneId): String {
            val whenText = if (event.allDay) {
                val hebrew = event.dateBasis == CalendarEvent.BASIS_HEBREW
                HebrewText.relativeDay(day, today) + if (hebrew) ", ${HebrewDates().format(day, false)}" else ""
            } else {
                HebrewText.dateTime(entryOf(event, day, zone).start, today.atStartOfDay())
            }
            return listOfNotNull(whenText, event.location?.takeIf { it.isNotBlank() }).joinToString(" · ")
        }
    }
}

/** The alarm of the next event's alert, and the buttons of its notification. Not exported. */
class EventAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alerts = (context.applicationContext as OzerApp).graph.eventAlerts
        val key = intent.getStringExtra(EXTRA_KEY)
        if (key != null) Alerts.close(context, key)
        val pending = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    ACTION_FIRE -> alerts.reschedule()

                    ACTION_PUT_OFF -> {
                        val day = intent.getStringExtra(EXTRA_DAY)?.let(LocalDate::parse) ?: return@launch
                        alerts.putOff(intent.getLongExtra(EXTRA_ID, 0L), day)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "io.github.efrul.ozersheli.event.FIRE"
        const val ACTION_PUT_OFF = "io.github.efrul.ozersheli.event.PUT_OFF"
        const val ACTION_CLOSE = "io.github.efrul.ozersheli.event.CLOSE"
        private const val EXTRA_ID = "io.github.efrul.ozersheli.extra.EVENT_ID"
        private const val EXTRA_DAY = "io.github.efrul.ozersheli.extra.EVENT_DAY"
        private const val EXTRA_KEY = "io.github.efrul.ozersheli.extra.ALERT_KEY"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        internal fun intent(context: Context, action: String, id: Long, day: LocalDate, key: String): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                (action + key).hashCode(),
                Intent(context, EventAlertReceiver::class.java)
                    .setAction(action)
                    .putExtra(EXTRA_ID, id)
                    .putExtra(EXTRA_DAY, day.toString())
                    .putExtra(EXTRA_KEY, key),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }
}
