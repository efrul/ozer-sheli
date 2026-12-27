package io.github.efrul.ozersheli.platform

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.time.Instant
import java.time.ZoneId

/**
 * Screen time today, for the tile of "נתונים" (U20): the time apps were in the foreground since midnight, from
 * `UsageStatsManager`. It needs usage access (`PACKAGE_USAGE_STATS`), which the user turns on in the system settings;
 * without it [minutesToday] is null.
 */
class ScreenTime(private val context: Context, private val zone: () -> ZoneId) {
    fun granted(): Boolean = granted(context)

    fun minutesToday(now: Instant = Instant.now()): Int? {
        if (!granted()) return null
        val usage = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val start = now.atZone(zone()).toLocalDate().atStartOfDay(zone()).toInstant().toEpochMilli()
        val millis = try {
            usage.queryAndAggregateUsageStats(start, now.toEpochMilli()).values.sumOf { it.totalTimeInForeground }
        } catch (_: SecurityException) {
            return null
        }
        return (millis / MINUTE).toInt()
    }

    companion object {
        private const val MINUTE = 60_000L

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
