package io.github.efrul.ozersheli.reminders

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.HebrewYearlyDates
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import io.github.efrul.ozersheli.ui.reminders.withHebrewRule
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** A reminder every year on its Hebrew date, and its priority (docs/design/screens.md §5, ADR-0020). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class HebrewYearlyReminderTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val clock = Clock.fixed(Instant.parse("2026-12-21T08:00:00Z"), zone)
    private lateinit var db: OzerDatabase
    private lateinit var reminders: RemindersRepository

    @Before
    fun setUp() {
        db = OzerDatabase.inMemory(ApplicationProvider.getApplicationContext())
        reminders = RemindersRepository(db.reminders(), clock, HebrewYearlyDates)
    }

    @After
    fun tearDown() = db.close()

    private fun at(date: LocalDate) = date.atTime(LocalTime.of(10, 0)).atZone(zone).toInstant()

    @Test
    fun `it comes back on its Hebrew date at the same time, and keeps its priority`() = runTest {
        val first = LocalDate.of(2027, 1, 5) // 26 Tevet 5787
        val reminder = reminders.create(
            "יום הולדת לסבתא",
            at(first),
            ReminderRepeat.HEBREW_YEARLY,
            priority = Reminder.PRIORITY_HIGH,
        )
        assertEquals(26 to 10, reminder.hebrewDay!! to reminder.hebrewMonth!!)
        assertEquals(Reminder.PRIORITY_HIGH, reminder.priority)

        var current = reminder
        repeat(19) {
            val next = reminders.nextOccurrence(current, Instant.ofEpochMilli(current.triggerAt))
            val local = next.atZone(zone)
            assertEquals(LocalTime.of(10, 0), local.toLocalTime())
            assertEquals(26 to 10, HebrewYearly.of(local.toLocalDate()))
            current = current.copy(triggerAt = next.toEpochMilli())
        }
        // 19 Hebrew years: the cycle ends on the same Gregorian date, give or take a day or two.
        val last = Instant.ofEpochMilli(current.triggerAt).atZone(zone).toLocalDate()
        assertEquals(2046, last.year)

        val edited = reminders.edit(reminder.id, "יום הולדת לסבתא", at(first), ReminderRepeat.WEEKLY)!!
        assertNull("a weekly reminder has no Hebrew date", edited.hebrewDay)
        assertEquals("an edit without a priority keeps it", Reminder.PRIORITY_HIGH, edited.priority)
    }

    @Test
    fun `the editor keeps the answer its date needs, and drops one it does not`() {
        val draft = ReminderDraft(text = "פורים", date = LocalDate.of(2028, 3, 12), time = LocalTime.NOON)
        val adarDate = HebrewYearly.dates(14, HebrewYearly.ADAR, null, 5788).single() // a common year
        val leapAdar1 = HebrewYearly.dates(14, HebrewYearly.ADAR, HebrewYearly.ADAR_I, 5787).single()

        val asked = draft.copy(
            date = adarDate,
            repeat = ReminderRepeat.HEBREW_YEARLY,
            hebrewRule = HebrewYearly.BOTH_ADARS,
        )
        assertEquals(HebrewYearly.BOTH_ADARS, asked.withHebrewRule().hebrewRule)
        assertEquals(
            "Adar I of a leap year keeps Adar I without a question",
            HebrewYearly.ADAR_I,
            asked.copy(date = leapAdar1, hebrewRule = null).withHebrewRule().hebrewRule,
        )
        assertNull(
            "an answer about Adar does not stay on a date in Tevet",
            asked.copy(date = LocalDate.of(2027, 1, 5)).withHebrewRule().hebrewRule,
        )
        assertNull(asked.copy(repeat = ReminderRepeat.MONTHLY).withHebrewRule().hebrewRule)
    }
}
