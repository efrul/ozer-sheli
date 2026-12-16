package io.github.efrul.ozersheli.platform

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.data.suggest.SuggestionSignals
import io.github.efrul.ozersheli.data.suggest.SuggestionSignalsSource
import io.github.efrul.ozersheli.data.suggest.UpcomingReminder
import java.time.Instant

/**
 * What the device says now, for the suggested actions (docs/design/screens.md §1): the charger, headphones, the next
 * alarm of the clock app, the next reminder, and the next candle lighting at [place] (`:core:builtins`, KosherJava).
 * Read on demand, with the permissions the app already has; nothing leaves the device.
 */
class DeviceSignals(
    private val context: Context,
    private val deviceInfo: DeviceInfo,
    private val reminders: RemindersRepository,
    private val place: suspend () -> ZmanimPlace,
) : SuggestionSignalsSource {
    override suspend fun read(now: Instant): SuggestionSignals {
        val next = runCatching {
            reminders.pendingNow().firstOrNull { it.triggerAt >= now.toEpochMilli() - RECENT_MS }
        }.getOrNull()
        return SuggestionSignals(
            charging = runCatching { deviceInfo.battery().charging }.getOrDefault(false),
            headphones = runCatching { headphonesConnected() }.getOrDefault(false),
            nextAlarm = runCatching { deviceInfo.nextAlarm() }.getOrNull()?.let(Instant::ofEpochMilli),
            nextReminder = next?.let { UpcomingReminder(it.text, Instant.ofEpochMilli(it.triggerAt)) },
            candleLighting = runCatching { candleLighting(now, place()) }.getOrNull(),
        )
    }

    /** The next candle lighting within the coming week, calculated in the place's time zone. */
    private fun candleLighting(now: Instant, place: ZmanimPlace): Instant? {
        val there = now.atZone(place.zone).toLocalDateTime()
        return DayZmanim.nextCandleLighting(there, place)?.atZone(place.zone)?.toInstant()
    }

    private fun headphonesConnected(): Boolean {
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        return audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in headphoneTypes }
    }

    private companion object {
        const val RECENT_MS = 5 * 60_000L

        val headphoneTypes: Set<Int> = buildSet {
            add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_USB_HEADSET)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }
}
