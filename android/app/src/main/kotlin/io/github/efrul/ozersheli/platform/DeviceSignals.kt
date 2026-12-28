package io.github.efrul.ozersheli.platform

import android.content.Context
import android.media.AudioManager
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.data.suggest.SuggestionSignals
import io.github.efrul.ozersheli.data.suggest.SuggestionSignalsSource
import io.github.efrul.ozersheli.data.suggest.UpcomingReminder
import io.github.efrul.ozersheli.executors.OwnAlarms
import java.time.Instant

/**
 * What the device says now, for the suggested actions (docs/design/screens.md §1): the charger, headphones, the next
 * alarm of the clock app or of [OwnAlarms], the next reminder, and the next candle lighting at [place] (`:core:builtins`, KosherJava).
 * Read on demand, with the permissions the app already has; nothing leaves the device.
 */
class DeviceSignals(
    private val context: Context,
    private val deviceInfo: DeviceInfo,
    private val reminders: RemindersRepository,
    private val place: suspend () -> ZmanimPlace,
) : SuggestionSignalsSource {
    private val deviceState = AndroidDeviceState(context)

    override suspend fun read(now: Instant): SuggestionSignals {
        val pending = runCatching { reminders.pendingNow() }.getOrDefault(emptyList())
        val next = pending.firstOrNull { it.triggerAt >= now.toEpochMilli() - RECENT_MS }
        return SuggestionSignals(
            charging = runCatching { deviceInfo.battery().charging }.getOrDefault(false),
            headphones = runCatching { headphonesConnected() }.getOrDefault(false),
            nextAlarm = listOfNotNull(
                runCatching { deviceInfo.nextAlarm() }.getOrNull()?.let(Instant::ofEpochMilli),
                OwnAlarms.next(pending, now),
            ).minOrNull(),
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
        return deviceState.headphonesConnected(audio)
    }

    private companion object {
        const val RECENT_MS = 5 * 60_000L
    }
}
