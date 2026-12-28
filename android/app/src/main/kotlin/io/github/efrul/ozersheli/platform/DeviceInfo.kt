package io.github.efrul.ozersheli.platform

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import java.time.Duration

/** [left] is how long until it is full while [charging], or empty otherwise, when Android can tell. */
data class BatteryStatus(val percent: Int, val charging: Boolean, val left: Duration? = null)

data class StorageStatus(val usedPercent: Int, val freeBytes: Long, val totalBytes: Long)

/** Local device facts for the dashboard and the device tools. Nothing here leaves the device. */
class DeviceInfo(private val context: Context) {
    fun battery(): BatteryStatus {
        val manager = context.getSystemService(BatteryManager::class.java)
        val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        var percent = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (percent !in 0..100 && sticky != null) {
            val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level >= 0 && scale > 0) percent = level * 100 / scale
        }
        val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return BatteryStatus(percent.coerceIn(0, 100), charging, if (charging) untilFull(manager) else untilEmpty())
    }

    private fun untilFull(manager: BatteryManager?): Duration? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return manager?.computeChargeTimeRemaining()?.takeIf { it > 0 }?.let(Duration::ofMillis)
    }

    private fun untilEmpty(): Duration? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return context.getSystemService(PowerManager::class.java)?.batteryDischargePrediction
    }

    fun storage(): StorageStatus {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.totalBytes
        val free = stat.availableBytes
        val used = if (total > 0) ((total - free) * 100 / total).toInt() else 0
        return StorageStatus(used, free, total)
    }

    /** The next alarm-clock alarm set by any app (system clock app included), epoch millis. */
    fun nextAlarm(): Long? = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime
}
