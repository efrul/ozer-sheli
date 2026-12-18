package io.github.efrul.ozersheli.platform

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * An event of the phone's calendars on a day. [start] and [end] are local times; an all-day event starts at midnight
 * of its day and has no [end] that matters.
 */
data class CalendarEntry(
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime? = null,
    val allDay: Boolean = false,
    val location: String? = null,
)

/** Where `calendar.events` reads events from: the phone's calendars, or a fake in tests. */
interface CalendarSource {
    fun canRead(): Boolean

    /** The events that take place on [day], all-day ones included. */
    suspend fun events(day: LocalDate): List<CalendarEntry>
}

/**
 * Reads the phone's calendars (`READ_CALENDAR`) through `CalendarContract.Instances`, so repeating events come as the
 * occurrences of the day. The by-day query takes Julian days, which the provider computes in the device's time zone
 * for timed events and in UTC for all-day ones, as calendar apps show them. Only calendars shown in the calendar app
 * (`VISIBLE`) count, and invitations the user declined are left out.
 */
class CalendarReader(private val context: Context) : CalendarSource {
    override fun canRead(): Boolean = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
        PackageManager.PERMISSION_GRANTED

    override suspend fun events(day: LocalDate): List<CalendarEntry> = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext emptyList()
        val julian = day.toEpochDay() + EPOCH_JULIAN_DAY
        val uri = CalendarContract.Instances.CONTENT_BY_DAY_URI.buildUpon()
            .let { ContentUris.appendId(it, julian) }
            .let { ContentUris.appendId(it, julian) }
            .build()
        val result = mutableListOf<CalendarEntry>()
        context.contentResolver.query(
            uri,
            PROJECTION,
            "${CalendarContract.Instances.VISIBLE} = 1 AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ?",
            arrayOf(CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED.toString()),
            "${CalendarContract.Instances.ALL_DAY} DESC, ${CalendarContract.Instances.START_DAY} ASC, " +
                "${CalendarContract.Instances.START_MINUTE} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val title = c.getString(0)?.trim().orEmpty()
                val allDay = c.getInt(1) == 1
                val startDay = LocalDate.ofEpochDay(c.getLong(2) - EPOCH_JULIAN_DAY)
                val endDay = LocalDate.ofEpochDay(c.getLong(3) - EPOCH_JULIAN_DAY)
                val start = startDay.atTime(minuteOfDay(c.getInt(4)))
                result += CalendarEntry(
                    title = title,
                    // An event that began on an earlier day shows from the start of this one.
                    start = if (allDay) day.atStartOfDay() else start,
                    end = if (allDay) null else endDay.atTime(minuteOfDay(c.getInt(5))),
                    allDay = allDay,
                    location = c.getString(6)?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
        }
        result
    }

    private fun minuteOfDay(minutes: Int): LocalTime = if (minutes >=
        MINUTES_PER_DAY
    ) {
        LocalTime.MAX.withSecond(0).withNano(0)
    } else {
        LocalTime.of(minutes / 60, minutes % 60)
    }

    private companion object {
        /** `Time.EPOCH_JULIAN_DAY`: the Julian day of 1970-01-01. */
        const val EPOCH_JULIAN_DAY = 2_440_588L
        const val MINUTES_PER_DAY = 24 * 60

        val PROJECTION = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.START_DAY,
            CalendarContract.Instances.END_DAY,
            CalendarContract.Instances.START_MINUTE,
            CalendarContract.Instances.END_MINUTE,
            CalendarContract.Instances.EVENT_LOCATION,
        )
    }
}
