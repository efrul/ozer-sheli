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

    private fun CalendarEvent.end() = endAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime().toString() }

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
    fun `all the days are one event of every day`() = runTest {
        val result = add("title" to "ויטמין", "days" to (1..7).toList())
        assertEquals("רשמתי ביומן, כל יום: ויטמין.", result.data["text"])
        assertEquals(EventRepeat.DAILY, saved().single().repeat)
    }

    @Test
    fun `an event from an hour to an hour keeps its end, also after midnight`() = runTest {
        val result = add("title" to "פגישה עם דני", "when" to "2026-12-23", "time" to "10:00", "end" to "11:00")
        assertEquals("רשמתי ביומן, מחר מ-10:00 עד 11:00: פגישה עם דני.", result.data["text"])
        assertEquals("11:00", result.data["end"])
        assertEquals("2026-12-23T10:00" to "2026-12-23T11:00", saved().single().let { it.start() to it.end() })
        result.undo!!.invoke()

        add("title" to "תורנות", "when" to "2026-12-23", "time" to "22:00", "end" to "02:00")
        assertEquals("2026-12-23T22:00" to "2026-12-24T02:00", saved().single().let { it.start() to it.end() })
    }

    @Test
    fun `an hour and an end keep the calendar the day was said by, and a whole day has no end`() = runTest {
        val day = "2027-01-05[u-ca=hebrew]"
        val result = add("title" to "שיעור", "when" to day, "time" to "20:00", "end" to "21:00")
        assertEquals("רשמתי ביומן, בכ״ו בטבת, יום שלישי מ-20:00 עד 21:00: שיעור.", result.data["text"])
        assertEquals(CalendarEvent.BASIS_HEBREW, saved().single().dateBasis)
        result.undo!!.invoke()

        assertNull(add("title" to "טיול", "when" to "2026-12-24", "end" to "11:00").data["end"])
        assertNull(saved().single().endAt)
    }

    @Test
    fun `what comes every week has an end too`() = runTest {
        val result = add("title" to "חוג ציור", "days" to listOf(3), "time" to "17:00", "end" to "18:00")
        assertEquals("רשמתי ביומן, כל יום שלישי מ-17:00 עד 18:00: חוג ציור.", result.data["text"])
        assertEquals("2026-12-22T17:00" to "2026-12-22T18:00", saved().single().let { it.start() to it.end() })
    }

    @Test
    fun `an event of some days is on the first of them, and its title says until when`() = runTest {
        val result = add("title" to "חופשה", "when" to "2026-12-27", "until" to "2026-12-31")
        assertEquals("רשמתי ביומן, ביום ראשון: חופשה עד יום חמישי.", result.data["text"])
        val event = saved().single()
        assertEquals("חופשה עד יום חמישי", event.title)
        assertEquals("2026-12-27T00:00", event.start())
        assertTrue(event.allDay)
        assertEquals("never every week", EventRepeat.NONE, event.repeat)
        events.delete(event.id)

        fun title(result: BuiltinResult) = result.data["title"]
        assertEquals("נופש עד שבת", title(add("title" to "נופש", "when" to "2026-12-24", "until" to "2026-12-26")))
        assertEquals("נופש עד 8 בינואר", title(add("title" to "נופש", "when" to "2026-12-24", "until" to "2027-01-08")))
        val hebrew = add("title" to "קייטנה", "when" to "2027-07-22[u-ca=hebrew]", "until" to "2027-07-26")
        assertEquals("קייטנה עד כ״א בתמוז", title(hebrew))
    }

    @Test
    fun `the first day by its number is of the month of the last, or of the one before it`() = runTest {
        suspend fun date(until: String, day: Int, vararg more: Pair<String, Any?>) =
            add("title" to "חופשה", "day" to day, "until" to until, *more, dryRun = true).data["date"]
        assertEquals("2027-01-05", date("2027-01-08", 5))
        assertEquals("2026-12-28", date("2027-01-03", 28))
        // י״ז עד כ״א בתמוז, and כ״ח בסיוון עד ג׳ בתמוז.
        assertEquals("2027-07-22", date("2027-07-26", 17, "hebrew" to true))
        assertEquals("2027-07-03", date("2027-07-08", 28, "hebrew" to true))
        assertFalse(add("title" to "חופשה", "day" to 32, "until" to "2027-01-08").ok)
    }

    @Test
    fun `days that are said without every are once each, in their order`() = runTest {
        val days = arrayOf("title" to "אימון", "days" to listOf(1, 3), "time" to "19:00", "repeat" to "none")
        val result = add(*days)
        assertEquals("רשמתי ביומן, ביום ראשון וב-29 בדצמבר ב-19:00: אימון.", result.data["text"])
        assertEquals(setOf("2026-12-27T19:00", "2026-12-29T19:00"), saved().map { it.start() }.toSet())
        assertTrue(saved().all { it.repeat == EventRepeat.NONE })
        result.undo!!.invoke()
        assertTrue(saved().isEmpty())

        val two = add("title" to "מבחן", "when" to "2026-12-23", "also" to "2026-12-24", "time" to "10:00")
        assertEquals("רשמתי ביומן, מחר ומחרתיים ב-10:00: מבחן.", two.data["text"])
        assertEquals(2, saved().size)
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
