package io.github.efrul.ozersheli.platform

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * An event of a day, from the phone's calendars or ([own]) from the assistant's own. [start] and [end] are local times; an all-day event starts at midnight
 * of its day and has no [end] that matters. [eventId], [beginMillis] and [endMillis] open this occurrence in the
 * calendar app (`CalendarContract.EXTRA_EVENT_BEGIN_TIME`).
 */
data class CalendarEntry(
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime? = null,
    val allDay: Boolean = false,
    val location: String? = null,
    val eventId: Long = 0,
    val beginMillis: Long = 0,
    val endMillis: Long = 0,
    val own: Boolean = false,
)

/** Where `calendar.events` and "הבא בתור" read events from ([AllEvents]), the phone's calendars, or a fake in tests. */
interface CalendarSource {
    fun canRead(): Boolean

    /** The events that take place on [day], all-day ones included. */
    suspend fun events(day: LocalDate): List<CalendarEntry>

    /** The days from [from] until (not including) [until] that have events, all-day ones included. */
    suspend fun daysWithEvents(from: LocalDate, until: LocalDate): Set<LocalDate> =
        days(from, until).filterTo(mutableSetOf()) { events(it).isNotEmpty() }

    /** Those of [daysWithEvents] that have an event whose title is [wanted]. */
    suspend fun daysWith(from: LocalDate, until: LocalDate, wanted: (String) -> Boolean): Set<LocalDate> =
        daysWithEvents(from, until).filterTo(mutableSetOf()) { day -> events(day).any { wanted(it.title) } }

    /**
     * The events with a time that start after [now], today and tomorrow, the soonest first, at most [limit]: the
     * meetings of "הבא בתור" (docs/design/screens.md §1). None without access to the calendar.
     */
    suspend fun upcoming(now: LocalDateTime, limit: Int): List<CalendarEntry> {
        if (!canRead()) return emptyList()
        val today = now.toLocalDate()
        return (events(today) + events(today.plusDays(1)))
            .filter { !it.allDay && it.start.isAfter(now) }
            // An event over midnight is on both days.
            .distinctBy { Triple(it.eventId, it.start, it.title) }
            .sortedBy { it.start }
            .take(limit)
    }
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
        val result = mutableListOf<CalendarEntry>()
        query(
            day,
            day,
            PROJECTION,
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
                    eventId = c.getLong(7),
                    beginMillis = c.getLong(8),
                    endMillis = c.getLong(9),
                )
            }
        }
        result
    }

    /** One query for all the days: a month is up to 42 of them. */
    override suspend fun daysWithEvents(from: LocalDate, until: LocalDate): Set<LocalDate> =
        daysWith(from, until) { true }

    override suspend fun daysWith(from: LocalDate, until: LocalDate, wanted: (String) -> Boolean): Set<LocalDate> =
        withContext(Dispatchers.IO) {
            if (!canRead() || !from.isBefore(until)) return@withContext emptySet()
            val result = mutableSetOf<LocalDate>()
            query(from, until.minusDays(1), DAYS, sort = null)?.use { c ->
                while (c.moveToNext()) {
                    if (!wanted(c.getString(2).orEmpty())) continue
                    val first = LocalDate.ofEpochDay(c.getLong(0) - EPOCH_JULIAN_DAY)
                    val last = LocalDate.ofEpochDay(c.getLong(1) - EPOCH_JULIAN_DAY)
                    // An event over midnight is on each of its days, also when it began before them.
                    result += days(maxOf(first, from), minOf(last.plusDays(1), until))
                }
            }
            result
        }

    /** The occurrences on the days from [first] to [last]. */
    private fun query(first: LocalDate, last: LocalDate, columns: Array<String>, sort: String?): Cursor? {
        val uri = CalendarContract.Instances.CONTENT_BY_DAY_URI.buildUpon()
            .let { ContentUris.appendId(it, first.toEpochDay() + EPOCH_JULIAN_DAY) }
            .let { ContentUris.appendId(it, last.toEpochDay() + EPOCH_JULIAN_DAY) }
            .build()
        return context.contentResolver.query(
            uri,
            columns,
            "${CalendarContract.Instances.VISIBLE} = 1 AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ?",
            arrayOf(CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED.toString()),
            sort,
        )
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
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
        )

        /** What [daysWith] reads. */
        val DAYS = arrayOf(
            CalendarContract.Instances.START_DAY,
            CalendarContract.Instances.END_DAY,
            CalendarContract.Instances.TITLE,
        )
    }
}

private fun days(from: LocalDate, until: LocalDate): List<LocalDate> =
    generateSequence(from) { it.plusDays(1) }.takeWhile { it.isBefore(until) }.toList()
