package io.github.efrul.ozersheli.executors

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.model.EventRepeat
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.data.repo.EventsRepository
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** `events.change`: cancelling and moving an event of the assistant's own calendar. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class EventsChangeTest {
    private val zone = ZoneId.of("Asia/Jerusalem")

    // Tuesday.
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-22T10:00"))
    private val db = OzerDatabase.inMemory(ApplicationProvider.getApplicationContext())
    private val events = EventsRepository(db.events(), Clock.systemUTC())
    private var changes = 0

    @After
    fun tearDown() = db.close()

    private fun millis(at: String) = LocalDateTime.parse(at).atZone(zone).toInstant().toEpochMilli()

    private suspend fun event(
        title: String,
        start: String,
        end: String? = null,
        repeat: EventRepeat = EventRepeat.NONE,
        allDay: Boolean = false,
    ) = events.save(
        CalendarEvent(
            title = title,
            startAt = millis(start),
            endAt = end?.let(::millis),
            allDay = allDay,
            repeat = repeat,
            reminders = "30",
            createdAt = 0,
            updatedAt = 0,
        ),
    )

    private suspend fun change(vararg args: Pair<String, Any?>): BuiltinResult =
        EventsChange(events, { zone }) { changes++ }.invoke(mapOf(*args), context)

    private suspend fun startOf(id: Long) =
        Instant.ofEpochMilli(events.get(id)!!.startAt).atZone(zone).toLocalDateTime().toString()

    @Test
    fun `the next event of a name is cancelled, and undo brings it back`() = runTest {
        val past = event("פגישה עם דני", "2026-12-22T09:00")
        val next = event("פגישה עם דני", "2026-12-23T10:00")
        val later = event("פגישה עם דני", "2026-12-30T10:00")
        val done = change("do" to "delete", "text" to "הפגישה עם דני")
        assertEquals("מחר ב-10:00", done.data["when"])
        assertEquals("פגישה עם דני", done.data["title"])
        assertEquals(listOf(true, false, true), listOf(past, next, later).map { events.get(it.id) != null })
        assertEquals(1, changes)
        done.undo!!.invoke()
        assertEquals(next, events.get(next.id))
    }

    @Test
    fun `an event is found by its day or its hour`() = runTest {
        val lesson = event("שיעור נהיגה", "2026-12-24T16:00")
        val doctor = event("רופא", "2026-12-24T09:00")
        assertFalse("two that day", change("do" to "delete", "day" to "2026-12-24").ok)
        assertTrue(change("do" to "delete", "day" to "2026-12-24", "at" to "16:00").ok)
        assertEquals(null, events.get(lesson.id))
        assertTrue("the only one left", change("do" to "delete", "day" to "2026-12-24").ok)
        assertEquals(null, events.get(doctor.id))
        assertFalse(change("do" to "delete", "text" to "רופא").ok)
        assertFalse("nothing to look by", change("do" to "delete").ok)
    }

    @Test
    fun `an event gets longer or shorter, also while it goes on, and comes sooner`() = runTest {
        val now = event("ישיבה", "2026-12-22T09:30", "2026-12-22T10:30")
        val longer = change("do" to "longer", "text" to "הישיבה", "by" to 1800L)
        assertEquals("11:00", longer.data["until"])
        assertEquals(millis("2026-12-22T11:00"), events.get(now.id)!!.endAt)
        longer.undo!!.invoke()
        assertEquals(millis("2026-12-22T10:30"), events.get(now.id)!!.endAt)
        assertFalse("would be over", change("do" to "shorter", "text" to "ישיבה", "by" to 2700L).ok)

        val open = event("פגישה עם דני", "2026-12-23T10:00")
        assertEquals("10:45", change("do" to "shorter", "text" to "פגישה", "by" to 900L).data["until"])
        assertEquals("12:00", change("do" to "longer", "text" to "פגישה", "length" to 7200L).data["until"])
        assertFalse("nothing left of it", change("do" to "shorter", "text" to "פגישה", "by" to 7200L).ok)
        assertEquals("מחר ב-09:30", change("do" to "earlier", "text" to "פגישה", "by" to 1800L).data["when"])
        assertEquals("2026-12-23T09:30", startOf(open.id))
        assertEquals(7200 * 1000L, events.get(open.id)!!.let { it.endAt!! - it.startAt })
        assertFalse(change("do" to "longer", "text" to "פגישה").ok)
    }

    @Test
    fun `an event moves to another day or hour, and keeps its length and alerts`() = runTest {
        val meeting = event("פגישה עם דני", "2026-12-23T10:00", "2026-12-23T11:30")
        val moved = change("do" to "move", "text" to "פגישה עם דני", "date" to "2026-12-24")
        assertEquals("מחרתיים ב-10:00", moved.data["when"])
        assertEquals("2026-12-24T10:00", startOf(meeting.id))
        change("do" to "move", "text" to "פגישה עם דני", "time" to "12:00")
        assertEquals("2026-12-24T12:00", startOf(meeting.id))
        change("do" to "move", "text" to "פגישה עם דני", "by" to 3600L)
        assertEquals("2026-12-24T13:00", startOf(meeting.id))
        val now = events.get(meeting.id)!!
        assertEquals(90 * 60_000L, now.endAt!! - now.startAt)
        assertEquals("30", now.reminders)
        moved.undo!!.invoke()
        assertEquals("2026-12-23T10:00", startOf(meeting.id))
        assertFalse("past", change("do" to "move", "text" to "פגישה", "date" to "2026-12-20").ok)
    }

    @Test
    fun `an event that repeats is left to the calendar's screen`() = runTest {
        val lesson = event("חוג ציור", "2026-12-23T17:00", repeat = EventRepeat.WEEKLY)
        assertFalse(change("do" to "delete", "text" to "חוג ציור").ok)
        assertFalse(change("do" to "move", "text" to "חוג ציור", "time" to "18:00").ok)
        assertEquals(lesson, events.get(lesson.id))
        assertEquals(0, changes)
    }

    @Test
    fun `an event of the whole day moves by days, or gets an hour`() = runTest {
        val trip = event("טיול", "2026-12-24T00:00", allDay = true)
        assertFalse(change("do" to "move", "text" to "טיול", "by" to 3600L).ok)
        assertEquals("ביום שישי", change("do" to "move", "text" to "טיול", "by" to 86_400L).data["when"])
        assertEquals("ביום שישי ב-08:00", change("do" to "move", "text" to "טיול", "time" to "08:00").data["when"])
        assertFalse(events.get(trip.id)!!.allDay)
    }

    @Test
    fun `an hour that may be of the morning or the evening is the one near the hour of the event`() = runTest {
        val meeting = event("פגישה", "2026-12-23T16:00")
        suspend fun movesTo(at: String, time: String, vararg more: Pair<String, Any?>) {
            assertTrue(change("text" to "פגישה", "time" to time, *more).ok)
            assertEquals(at, startOf(meeting.id))
        }
        movesTo("2026-12-23T20:00", "08:00/20:00", "do" to "move")
        movesTo("2026-12-23T09:00", "09:00/21:00", "do" to "earlier")
        movesTo("2026-12-23T08:00", "08:00/20:00", "do" to "move")
        // Said with a part of the day, or for another day, it is as it was said.
        movesTo("2026-12-23T20:00", "20:00", "do" to "move")
        movesTo("2026-12-24T08:00", "08:00/20:00", "do" to "move", "date" to "2026-12-24")
    }

    @Test
    fun `days that were written at once are cancelled and moved together, but for a day that is said`() = runTest {
        suspend fun days() = events.between(Instant.EPOCH, Instant.ofEpochMilli(Long.MAX_VALUE))
            .filter { it.title == "חופשה" }.map { startOf(it.id).substringBefore('T').substringAfterLast('-') }.sorted()
        val add = EventsAdd(events, { CalendarSettings() }, { zone }) {}
        suspend fun write() = add.invoke(
            mapOf("title" to "חופשה", "when" to "2026-12-21", "last" to "2026-12-24"),
            BuiltinContext(LocalDateTime.parse("2026-12-20T10:00")),
        )
        assertTrue(write().ok)
        assertEquals(listOf("21", "22", "23", "24"), days())
        // It is the 22nd: what is over stays.
        val moved = change("do" to "move", "text" to "חופשה", "by" to 86_400L)
        assertEquals("ממחר עד יום שישי, 25 בדצמבר", moved.data["when"])
        assertEquals(listOf("21", "23", "24", "25"), days())
        moved.undo!!.invoke()
        val thursday = change("do" to "delete", "text" to "חופשה", "day" to "2026-12-24")
        assertEquals("מחרתיים, י״ד בטבת", thursday.data["when"])
        assertEquals(listOf("21", "22", "23"), days())
        val gone = change("do" to "delete", "text" to "חופשה")
        assertEquals("מהיום עד יום רביעי, 23 בדצמבר", gone.data["when"])
        assertEquals(listOf("21"), days())
        gone.undo!!.invoke()
        assertEquals(listOf("21", "22", "23"), days())
    }

    @Test
    fun `the same name on the next day is another event when it was written another time`() = runTest {
        val first = event("חוג", "2026-12-23T17:00")
        val aMinuteLater = first.createdAt + 60_000
        db.events().insert(first.copy(id = 0, startAt = millis("2026-12-24T17:00"), createdAt = aMinuteLater))
        assertEquals("מחר ב-17:00", change("do" to "delete", "text" to "חוג").data["when"])
        assertEquals("מחרתיים ב-17:00", change("do" to "delete", "text" to "חוג").data["when"])
    }
}
