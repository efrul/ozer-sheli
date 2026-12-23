package io.github.efrul.ozersheli.events

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.data.repo.EventsRepository
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.CalendarSource
import io.github.efrul.ozersheli.ui.calendar.EventDraft
import io.github.efrul.ozersheli.ui.calendar.eventOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** A day's events from the assistant's own calendar and from the phone's. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AllEventsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val day = LocalDate.of(2026, 12, 22)
    private lateinit var db: OzerDatabase
    private lateinit var own: EventsRepository
    private var settings = CalendarSettings()

    private val phone = object : CalendarSource {
        var readable = true
        var entries = emptyList<CalendarEntry>()

        override fun canRead() = readable

        override suspend fun events(day: LocalDate) = entries
    }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(),
            OzerDatabase::class.java,
        ).allowMainThreadQueries().build()
        own = EventsRepository(db.events(), Clock.systemUTC())
    }

    @After
    fun tearDown() = db.close()

    private suspend fun add(title: String, time: LocalTime?, date: LocalDate = day, repeat: String = "NONE") = own.save(
        eventOf(
            EventDraft(
                title = title,
                date = date,
                allDay = time == null,
                start = time ?: LocalTime.of(19, 0),
                end = time?.plusHours(1),
                repeat = repeat,
            ),
            stored = null,
            zone = zone,
        ),
    )

    private suspend fun titles() = AllEvents(own, phone, { settings }, { zone }).events(day).map { it.title }

    @Test
    fun `ours and the phone's, all-day ones first and then by the hour`() = runTest {
        add("ארוחת ערב", LocalTime.of(19, 0))
        add("יום הולדת", time = null)
        add("אתמול", LocalTime.of(10, 0), date = day.minusDays(1))
        add("חוג", LocalTime.of(17, 0), date = day.minusDays(14), repeat = "WEEKLY")
        phone.entries = listOf(CalendarEntry("ישיבה", day.atTime(10, 0), day.atTime(11, 0)))
        assertEquals(listOf("יום הולדת", "ישיבה", "חוג", "ארוחת ערב"), titles())
        val dinner = AllEvents(own, phone, { settings }, { zone }).events(day).last()
        assertTrue(dinner.own)
        assertEquals(day.atTime(20, 0), dinner.end)
    }

    @Test
    fun `without access to the phone's calendar, or when it is not to be shown, ours are there`() = runTest {
        add("שלי", LocalTime.of(9, 0))
        phone.entries = listOf(CalendarEntry("של הטלפון", day.atTime(10, 0)))
        phone.readable = false
        assertEquals(listOf("שלי"), titles())
        phone.readable = true
        settings = settings.copy(deviceEvents = false)
        assertEquals(listOf("שלי"), titles())
    }

    @Test
    fun `an event that is in both calendars is told once`() = runTest {
        add("פגישה עם רונית", LocalTime.of(10, 0))
        phone.entries = listOf(
            CalendarEntry("פגישה עם רונית", day.atTime(10, 0)),
            CalendarEntry("פגישה עם רונית", day.atTime(15, 0)),
        )
        assertEquals(2, titles().size)
    }
}
