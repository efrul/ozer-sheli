package io.github.efrul.ozersheli.executors

import android.app.AlarmManager
import android.content.Context
import android.content.pm.PackageManager
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The next alarm clock on the phone: when it rings, and the package of the app that set it, when Android says. */
data class NextAlarm(val at: LocalDateTime, val packageName: String?)

/** Where `alarm.next` reads from: the phone's [AlarmManager], or a fake in tests. */
fun interface AlarmSource {
    fun next(): NextAlarm?
}

/**
 * The alarms that the assistant keeps among the reminders, on a phone without a clock app (`alarm.set_own`,
 * `alarm.set_days_own`): Android knows of none of them.
 */
object OwnAlarms {
    private const val NAME = "שעון מעורר"

    /** When the soonest one after [now] rings, among the [pending] reminders. */
    fun next(pending: List<Reminder>, now: Instant): Instant? = pending
        .filter { it.text.startsWith(NAME) && it.triggerAt > now.toEpochMilli() }
        .minOfOrNull { it.triggerAt }
        ?.let(Instant::ofEpochMilli)
}

/**
 * [AlarmManager.getNextAlarmClock]: any app's alarm clock, with no permission. The clock apps keep their own data
 * closed (Google's clock answers other apps "No external queries"), so this is the one way to know
 * (docs/research/app-integrations.md §6). A reminder of the assistant over the whole screen is one to Android too, and is
 * none here: the alarms that the assistant keeps are [OwnAlarms].
 */
class SystemAlarms(private val context: Context) : AlarmSource {
    override fun next(): NextAlarm? {
        val info = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock ?: return null
        val setBy = info.showIntent?.creatorPackage
        if (setBy == context.packageName) return null
        return NextAlarm(LocalDateTime.ofInstant(Instant.ofEpochMilli(info.triggerTime), ZoneId.systemDefault()), setBy)
    }

    /** The app's name as the launcher shows it, or null when it is not visible. */
    fun label(packageName: String): String? = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}

/**
 * `alarm.next` → `found`, `time` ("06:30"), `date`, `day` ("מחר"), `in` ("7 שעות ו-12 דקות", within a day), `package`
 * and `app` (the name of the app that set it), and `text` ("השעון המעורר הבא: מחר ב-06:30, בעוד 7 שעות ו-12 דקות.",
 * or "אין שעון מעורר מכוון."). No alarm is an answer, not a failure.
 */
class AlarmNext(
    private val alarms: AlarmSource,
    private val label: (String) -> String? = { null },
    /** The next one of [OwnAlarms], after the time it is given. */
    private val own: suspend (LocalDateTime) -> LocalDateTime? = { null },
) : Builtin {
    override val id = "alarm.next"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val now = context.now
        val kept = own(now)?.let { NextAlarm(it, packageName = null) }
        val next = listOfNotNull(alarms.next(), kept).minByOrNull { it.at }
            ?: return BuiltinResult(data = mapOf("found" to false, "text" to NONE))
        val day = HebrewText.relativeDay(next.at.toLocalDate(), now.toLocalDate())
        val minutes = Duration.between(now, next.at).toMinutes()
        val within = when {
            minutes !in 0 until MINUTES_PER_DAY -> null
            minutes == 0L -> "פחות מדקה"
            else -> HebrewText.duration(minutes * SECONDS_PER_MINUTE)
        }
        val time = Values.hm(next.at.toLocalTime())
        val text = buildString {
            append("השעון המעורר הבא: $day ב-$time")
            if (within != null) append(", בעוד $within")
            append('.')
        }
        return BuiltinResult(
            data = buildMap {
                put("found", true)
                put("time", time)
                put("date", next.at.toLocalDate().toString())
                put("day", day)
                if (within != null) put("in", within)
                next.packageName?.let { pkg ->
                    put("package", pkg)
                    label(pkg)?.let { put("app", it) }
                }
                put("text", text)
            },
        )
    }

    private companion object {
        const val NONE = "אין שעון מעורר מכוון."
        const val MINUTES_PER_DAY = 24 * 60L
        const val SECONDS_PER_MINUTE = 60L
    }
}
