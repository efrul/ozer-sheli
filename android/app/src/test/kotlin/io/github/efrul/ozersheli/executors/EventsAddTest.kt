package io.github.efrul.ozersheli.executors

import android.app.Application
import androidx.room.Room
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** `events.add`: a spoken event in the assistant's own calendar. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class EventsAddTest {
    private val zone = ZoneId.of("Asia/Jerusalem")

    // Tuesday.
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-22T10:00"))
    private lateinit var db: OzerDatabase
    private lateinit var events: EventsRepository
    private var settings = CalendarSettings()
    private var changes = 0

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(),
            OzerDatabase::class.java,
        ).allowMainThreadQueries().build()
        events = EventsRepository(db.events(), Clock.systemUTC())
    }

    @After
    fun tearDown() = db.close()

    private suspend fun add(vararg args: Pair<String, Any?>, dryRun: Boolean = false): BuiltinResult =
        EventsAdd(events, { settings }, { zone }, { changes++ })
            .invoke(mapOf(*args), BuiltinContext(context.now, dryRun = dryRun))

    private suspend fun saved(): List<CalendarEvent> =
        events.between(Instant.EPOCH, Instant.parse("2100-01-01T00:00:00Z"))

    private fun CalendarEvent.start() = Instant.ofEpochMilli(startAt).atZone(zone).toLocalDateTime().toString()

    @Test
    fun `an event on the last day of every month, and on every first of a Hebrew one`() = runTest {
        val end = add("title" to "סגירת קופה", "repeat" to "month_end", "time" to "17:00")
        assertEquals("רשמתי ביומן, ביום האחרון של כל חודש ב-17:00: סגירת קופה.", end.data["text"])
        assertEquals("2026-12-31T17:00", saved().single().start())
        end.undo!!.invoke()

        val start = add("title" to "סעודה", "repeat" to "hebrew_monthly", "time" to "")
        assertEquals("רשמתי ביומן, בכל ראש חודש: סעודה.", start.data["text"])
        val event = saved().single()
        assertEquals("2027-01-09T00:00", event.start())
        assertTrue(event.allDay)
        assertEquals(1, event.hebrewDay)
    }

    @Test
    fun `an event ends at the hour that was said, or after so long`() = runTest {
        val meeting = add("title" to "ישיבה", "when" to "2026-12-23T10:00", "until" to "11:00", "length" to "")
        assertEquals("רשמתי ביומן, מחר, מ-10:00 עד 11:00: ישיבה.", meeting.data["text"])
        assertEquals("11:00", meeting.data["until"])
        val event = saved().single()
        assertEquals(3_600_000L, event.endAt!! - event.startAt)
        meeting.undo!!.invoke()

        add("title" to "חתונה", "when" to "2026-12-23T19:00", "until" to "00:00")
        assertEquals("past midnight", 5 * 3_600_000L, saved().single().let { it.endAt!! - it.startAt })
        assertEquals("16:30", add("title" to "שיעור", "when" to "2026-12-24T15:00", "length" to 5400L).data["until"])
        assertNull(add("title" to "יום עיון", "when" to "2026-12-24", "length" to 5400L).data["until"])
    }

    @Test
    fun `an alert as long before it as was said`() = runTest {
        add("title" to "ישיבה", "when" to "2026-12-23T10:00", "before" to 3600L)
        add("title" to "טיול", "when" to "2026-12-24", "before" to 86_400L)
        assertEquals(listOf("60", "900"), saved().map { it.reminders })
    }

    @Test
    fun `what takes some days is written in each, with an alert on the first`() = runTest {
        // Tuesday: "מיום ראשון עד יום חמישי" is the coming Sunday, and the Thursday after it and not this one.
        val holiday = add("title" to "חופשה", "when" to "2026-12-27", "last" to "2026-12-24")
        assertEquals("רשמתי ביומן, מיום ראשון עד יום חמישי, 31 בדצמבר: חופשה.", holiday.data["text"])
        assertEquals(listOf(27, 28, 29, 30, 31), saved().map { it.start().substring(8, 10).toInt() })
        assertTrue(saved().all { it.allDay })
        assertEquals(1, saved().count { it.reminders != null })
        holiday.undo!!.invoke()
        assertTrue(saved().isEmpty())

        add("title" to "נופש", "when" to "", "day" to 3, "last" to "2027-02-07")
        assertEquals("2027-02-03T00:00" to "2027-02-07T00:00", saved().first().start() to saved().last().start())
        assertFalse(add("title" to "נצח", "when" to "2026-12-27", "last" to "2027-12-27").ok)
        assertFalse(add("title" to "נופש", "when" to "", "day" to 9, "last" to "2027-02-07").ok)
        // "מ-10 עד 15 בניסן": the day is of the month that the last one was said by.
        val trip = add("title" to "טיול", "when" to "", "day" to 10, "last" to "2027-04-22[u-ca=hebrew]")
        assertEquals("2027-04-17", trip.data["date"])
    }

    @Test
    fun `an event with an hour gets the usual alert, and undo takes it back`() = runTest {
        val result = add("title" to "פגישה עם רונית", "when" to "2026-12-23T10:00")
        assertTrue(result.ok)
        assertEquals("רשמתי ביומן, מחר ב-10:00: פגישה עם רונית.", result.data["text"])
        assertEquals("2026-12-23", result.data["date"])
        val event = saved().single()
        assertEquals("2026-12-23T10:00", event.start())
        assertFalse(event.allDay)
        assertEquals(listOf(30), event.alerts)
        assertEquals(1, changes)

        result.undo!!.invoke()
        assertTrue(saved().isEmpty())
        assertEquals("the alarms follow", 2, changes)
    }

    @Test
    fun `a day without an hour is the whole day, with an alert in its morning`() = runTest {
        val result = add("title" to "טיול", "when" to "2026-12-24")
        assertEquals("רשמתי ביומן, מחרתיים: טיול.", result.data["text"])
        val event = saved().single()
        assertTrue(event.allDay)
        assertEquals(listOf(-540), event.alerts)
        assertNull(result.data["time"])
    }

    @Test
    fun `a Hebrew date keeps the event by the Hebrew calendar, and a Gregorian one by that`() = runTest {
        val hebrew = add("title" to "אזכרה לסבא", "when" to "2027-01-05[u-ca=hebrew]")
        assertEquals("רשמתי ביומן, בכ״ו בטבת, יום שלישי: אזכרה לסבא.", hebrew.data["text"])
        val first = saved().single()
        assertEquals(CalendarEvent.BASIS_HEBREW, first.dateBasis)
        assertEquals(26, first.hebrewDay)
        events.delete(first.id)

        add("title" to "תור", "when" to "2027-01-05T15:00[u-ca=gregory]")
        assertEquals(CalendarEvent.BASIS_GREGORIAN, saved().single().dateBasis)
    }

    @Test
    fun `a day said by no calendar follows the settings`() = runTest {
        settings = settings.copy(pickHebrew = false, alert = null)
        add("title" to "פגישה", "when" to "2026-12-23T10:00")
        val event = saved().single()
        assertEquals(CalendarEvent.BASIS_GREGORIAN, event.dateBasis)
        assertTrue("no alert, as chosen", event.alerts.isEmpty())
    }

    @Test
    fun `every year is by the calendar the date was said by`() = runTest {
        val result = add("title" to "יום הולדת לאמא", "when" to "2027-07-22[u-ca=hebrew]", "repeat" to "yearly")
        assertEquals("רשמתי ביומן, כל שנה בי״ז בתמוז: יום הולדת לאמא.", result.data["text"])
        assertEquals(EventRepeat.HEBREW_YEARLY, saved().single().repeat)
        events.delete(saved().single().id)

        val other = add("title" to "יום נישואין", "when" to "2027-03-05[u-ca=gregory]", "repeat" to "yearly")
        assertEquals("רשמתי ביומן, כל שנה ב-5 במרץ: יום נישואין.", other.data["text"])
        assertEquals(EventRepeat.YEARLY, saved().single().repeat)
    }

    @Test
    fun `days of the week make one event of every week for each, from its next day on`() = runTest {
        val result = add("title" to "פיזיותרפיה", "days" to listOf(2, 4), "time" to "16:00")
        assertEquals("רשמתי ביומן, בימי שני ורביעי ב-16:00: פיזיותרפיה.", result.data["text"])
        assertEquals(setOf("2026-12-23T16:00", "2026-12-28T16:00"), saved().map { it.start() }.toSet())
        assertTrue(saved().all { it.repeat == EventRepeat.WEEKLY && !it.allDay })
        assertEquals("the first of them", "2026-12-23", result.data["date"])
        result.undo!!.invoke()
        assertTrue(saved().isEmpty())
    }

    @Test
    fun `what comes every week ends at its hour too`() = runTest {
        val result = add("title" to "חוג ציור", "days" to listOf(3), "time" to "17:00", "until" to "18:00")
        assertEquals("רשמתי ביומן, כל יום שלישי, מ-17:00 עד 18:00: חוג ציור.", result.data["text"])
        assertEquals(3_600_000L, saved().single().let { it.endAt!! - it.startAt })
    }

    @Test
    fun `days that nobody said repeat are one event on the next of each`() = runTest {
        // Tuesday at ten: at seven it has passed today.
        val result = add("title" to "אימון", "days" to listOf(3, 4), "time" to "07:00", "repeat" to "none")
        assertEquals("רשמתי ביומן, מחר וב-29 בדצמבר ב-07:00: אימון.", result.data["text"])
        assertEquals(setOf("2026-12-23T07:00", "2026-12-29T07:00"), saved().map { it.start() }.toSet())
        assertTrue(saved().all { it.repeat == EventRepeat.NONE })
        result.undo!!.invoke()

        add("title" to "כנס", "days" to listOf(5, 6), "time" to "", "repeat" to "none")
        assertEquals(setOf("2026-12-24T00:00", "2026-12-25T00:00"), saved().map { it.start() }.toSet())
        assertTrue(saved().all { it.allDay })
    }

    @Test
    fun `some days with hours have them in each, and a Hebrew month is said once`() = runTest {
        val duty = add("title" to "תורנות", "when" to "2026-12-27T09:00", "until" to "17:00", "last" to "2026-12-31")
        assertEquals("רשמתי ביומן, מיום ראשון עד יום חמישי, 31 בדצמבר, מ-09:00 עד 17:00: תורנות.", duty.data["text"])
        assertEquals(5, saved().size)
        assertTrue(saved().all { !it.allDay && it.reminders != null && it.endAt!! - it.startAt == 8 * 3_600_000L })
        duty.undo!!.invoke()

        // כ״א בתמוז.
        add("title" to "קייטנה", "day" to 17, "hebrew" to true, "last" to "2027-07-26")
        assertEquals("2027-07-22T00:00" to "2027-07-26T00:00", saved().first().start() to saved().last().start())
    }

    @Test
    fun `all the days are one event of every day`() = runTest {
        val result = add("title" to "ויטמין", "days" to (1..7).toList())
        assertEquals("רשמתי ביומן, כל יום: ויטמין.", result.data["text"])
        assertEquals(EventRepeat.DAILY, saved().single().repeat)
    }

    @Test
    fun `a dry run saves nothing, and a request without a title or a date fails`() = runTest {
        val dry = add("title" to "פגישה", "when" to "2026-12-23T10:00", dryRun = true)
        assertEquals("רשמתי ביומן, מחר ב-10:00: פגישה.", dry.data["text"])
        assertNull(dry.undo)
        assertFalse(add("when" to "2026-12-23").ok)
        assertFalse(add("title" to "פגישה").ok)
        assertFalse(add("title" to "פגישה", "when" to "מתישהו").ok)
        assertTrue(saved().isEmpty())
        assertEquals(0, changes)
    }
}
