package io.github.efrul.ozersheli.minyan

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.alerts.Alert
import io.github.efrul.ozersheli.alerts.AlertButton
import io.github.efrul.ozersheli.alerts.AlertKind
import io.github.efrul.ozersheli.alerts.Alerts
import io.github.efrul.ozersheli.builtins.MinyanReminder
import io.github.efrul.ozersheli.builtins.MinyanTimes
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.ShulWithMinyanim
import io.github.efrul.ozersheli.data.repo.MinyanimRepository
import io.github.efrul.ozersheli.engine.Values
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The reminders before the prayers of the user's synagogues (ADR-0024). As with the calendar's events, one alarm is set,
 * for the next reminder of all ([reschedule]); it shows what came due since the last time, and sets the one after it. A
 * prayer that is over by then is not reminded of, and nothing is on Shabbat and holidays ([MinyanTimes.reminders]).
 */
class MinyanAlerts(
    private val context: Context,
    private val clock: Clock,
    private val minyanim: MinyanimRepository,
    private val place: suspend () -> ZmanimPlace,
    private val style: suspend () -> AlertStyle,
) {
    private val alarms: AlarmManager get() = context.getSystemService(AlarmManager::class.java)
    private val prefs = context.getSharedPreferences("minyan_alerts", Context.MODE_PRIVATE)
    private val lock = Mutex()

    /** Until when the reminders that came due were shown, or null before the first time. */
    private var checked: Instant?
        get() = prefs.getLong(CHECKED, -1L).takeIf { it >= 0 }?.let(Instant::ofEpochMilli)
        set(value) = prefs.edit().putLong(CHECKED, value?.toEpochMilli() ?: -1L).apply()

    /**
     * Shows what came due and sets the alarm for the next one: when that alarm goes off, after any change of the prayers
     * or of the place of the zmanim, and each time the process, the phone or the clock starts anew.
     */
    suspend fun reschedule() = lock.withLock {
        val shuls = minyanim.all()
        val rules = shuls.rules().filter { it.remindBefore != null }
        val now = clock.instant()
        if (rules.isEmpty()) {
            checked = now
            arm(null)
            return@withLock
        }
        val here = now.atZone(clock.zone)
        val where = place()
        // What came due long ago is of a prayer that is over; a clock that was moved back starts from its new time.
        val since = (checked ?: now).coerceIn(now.minus(LOOK_BACK), now).atZone(clock.zone)
        val due = MinyanTimes.reminders(since, here, rules, where)
            .filter { it.minyan.at.plus(LATE).isAfter(here) }
        val way = if (due.isEmpty()) AlertStyle.SOUND else style()
        due.forEach { Alerts.show(context, alertOf(it, way, shuls)) }
        checked = now
        arm(MinyanTimes.nextReminder(here, rules, where)?.at?.toInstant())
    }

    private fun arm(at: Instant?) {
        val operation = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, MinyanAlertReceiver::class.java).setAction(MinyanAlertReceiver.ACTION_FIRE),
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

    /** "מנחה ב-16:20", at "אוהל משה · הכניסה מהחצר", with the way there when the synagogue has an address. */
    private fun alertOf(reminder: MinyanReminder, way: AlertStyle, shuls: List<ShulWithMinyanim>): Alert {
        val coming = reminder.minyan
        val shul = shuls.firstOrNull { it.shul.id == coming.rule.shulId }?.shul
        val key = "minyan-${coming.rule.id}"
        val open = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_MINYANIM)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val close = AlertButton(
            context.getString(R.string.event_alert_close),
            PendingIntent.getBroadcast(
                context,
                key.hashCode(),
                Intent(context, MinyanAlertReceiver::class.java).setAction(MinyanAlertReceiver.ACTION_CLOSE)
                    .putExtra(MinyanAlertReceiver.EXTRA_KEY, key),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        val navigate = shul?.address?.takeIf { it.isNotBlank() }?.let { address ->
            AlertButton(context.getString(R.string.minyan_alert_navigate), activity(key, navigation(address)))
        }
        return Alert(
            key = key,
            kind = AlertKind.MINYAN,
            title = context.getString(R.string.minyan_alert_title, coming.rule.prayer.label, Values.hm(coming.time)),
            text = listOfNotNull(coming.rule.shul, coming.rule.note ?: shul?.note).joinToString(" · "),
            style = way,
            open = activity("open-$key", open),
            buttons = listOfNotNull(close, navigate),
        )
    }

    private fun activity(key: String, intent: Intent): PendingIntent = PendingIntent.getActivity(
        context,
        key.hashCode(),
        intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CHECKED = "checked"

        /** A reminder is up to a day before its prayer, so what is older is of one that is over. */
        private val LOOK_BACK: Duration = Duration.ofDays(1)

        /** One can still be caught this long after it started. */
        private val LATE: Duration = Duration.ofMinutes(5)

        /** Asks a map app for [address], whichever is the phone's. */
        fun navigation(address: String): Intent =
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(address)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** The alarm of the next reminder before a minyan, and the button that closes one. Not exported. */
class MinyanAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.getStringExtra(EXTRA_KEY)?.let { Alerts.close(context, it) }
        if (intent.action != ACTION_FIRE) return
        val alerts = (context.applicationContext as OzerApp).graph.minyanAlerts
        val pending = goAsync()
        scope.launch {
            try {
                alerts.reschedule()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "io.github.efrul.ozersheli.minyan.FIRE"
        const val ACTION_CLOSE = "io.github.efrul.ozersheli.minyan.CLOSE"
        internal const val EXTRA_KEY = "io.github.efrul.ozersheli.extra.ALERT_KEY"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
