package io.github.efrul.ozersheli.platform

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.time.Instant
import java.time.ZoneId

/**
 * Screen time, for the tile of "נתונים" (U20) and for `usage.time`: how long each app was in front, from the events of
 * `UsageStatsManager`. It needs usage access (`PACKAGE_USAGE_STATS`), which the user turns on in the system settings;
 * without it the answers are null.
 */
class ScreenTime(private val context: Context, private val zone: () -> ZoneId) {
    fun granted(): Boolean = granted(context)

    fun minutesToday(now: Instant = Instant.now()): Int? {
        val start = now.atZone(zone()).toLocalDate().atStartOfDay(zone()).toInstant()
        return byApp(start, now)?.values?.sum()?.let { (it / MINUTE).toInt() }
    }

    /**
     * The milliseconds that each package was in front from [from] to [to]. Android keeps the events for a few days. Its
     * own sums ([UsageStatsManager.queryAndAggregateUsageStats]) are of whole days that do not start at midnight.
     */
    fun byApp(from: Instant, to: Instant): Map<String, Long>? {
        if (!granted()) return null
        val usage = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val events = try {
            usage.queryEvents(from.toEpochMilli(), to.toEpochMilli()) ?: return null
        } catch (_: SecurityException) {
            return null
        }
        val marks = buildList {
            val event = UsageEvents.Event()
            while (events.getNextEvent(event)) {
                // ACTIVITY_RESUMED and ACTIVITY_PAUSED of Android 10 have the same values.
                @Suppress("DEPRECATION")
                val what = when (event.eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> Mark.What.FRONT
                    UsageEvents.Event.MOVE_TO_BACKGROUND -> Mark.What.BACK
                    SCREEN_OFF, SHUTDOWN -> Mark.What.OFF
                    else -> null
                }
                if (what != null) add(Mark(event.packageName.orEmpty(), event.timeStamp, what))
            }
        }
        return sums(marks, from.toEpochMilli(), to.toEpochMilli())
    }

    /** An app that came to the front or went from it, or, of no app, the screen that went off. */
    data class Mark(val app: String, val at: Long, val what: What) {
        enum class What { FRONT, BACK, OFF }
    }

    companion object {
        private const val MINUTE = 60_000L

        // UsageEvents.Event.SCREEN_NON_INTERACTIVE and DEVICE_SHUTDOWN, of Android 9 and 10.
        private const val SCREEN_OFF = 16
        private const val SHUTDOWN = 26

        /** How long each app was in front by [marks], which are in order, from [from] to [to]. */
        fun sums(marks: List<Mark>, from: Long, to: Long): Map<String, Long> {
            val total = mutableMapOf<String, Long>()
            var app: String? = null
            var since = from
            var seen = false
            fun leave(at: Long) {
                app?.let { total[it] = (total[it] ?: 0L) + (at - since).coerceAtLeast(0L) }
                app = null
            }
            for (mark in marks) {
                when (mark.what) {
                    Mark.What.FRONT -> {
                        leave(mark.at)
                        app = mark.app
                        since = mark.at
                    }

                    Mark.What.BACK -> {
                        // The first that goes, with nothing before it, was there from the start.
                        if (!seen) app = mark.app
                        // An app that goes after the next one came changes nothing.
                        if (app == mark.app) leave(mark.at)
                    }

                    Mark.What.OFF -> leave(mark.at)
                }
                seen = true
            }
            leave(to)
            return total
        }

        /** Whether the user gave the app usage access. */
        fun granted(context: Context): Boolean {
            val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
            val uid = Process.myUid()
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, uid, context.packageName)
            } else {
                @Suppress("DEPRECATION")
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, uid, context.packageName)
            }
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
