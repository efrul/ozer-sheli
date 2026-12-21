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

    /**
     * An occurrence the rule moved (Adar II of a leap year with "both", the 29th of a short Kislev), opened and saved with
     * no change to its date, keeps the date and rule it was set with, and so the times after it.
     */
    @Test
    fun `saving an occurrence that the rule moved keeps the date it was set with`() = runTest {
        // 14 Adar of a common year, in both Adars of a leap year.
        val adar = HebrewYearly.dates(14, HebrewYearly.ADAR, null, 5788).single()
        assertEditKeeps(adar, HebrewYearly.BOTH_ADARS) { HebrewYearly.of(it).second == HebrewYearly.ADAR_2 }
        // The 30th of a long Kislev, on the 29th in a short one.
        val kislev30 = (5787..5800).map { HebrewYearly.dates(30, KISLEV, null, it).single() }
            .first { HebrewYearly.of(it).first == 30 }
        assertEditKeeps(kislev30, HebrewYearly.DAY_29) { HebrewYearly.of(it).first == 29 }
    }

    private suspend fun assertEditKeeps(first: LocalDate, rule: String, moved: (LocalDate) -> Boolean) {
        val draft = ReminderDraft(text = "יום הולדת", date = first, time = LocalTime.of(10, 0))
            .copy(repeat = ReminderRepeat.HEBREW_YEARLY, hebrewRule = rule)
        val created = reminders.create(
            draft.text,
            at(draft.date),
            draft.repeat,
            hebrewRule = draft.withHebrewRule().hebrewRule,
        )
        // Move it on to an occurrence that its rule moved.
        var current = created
        while (!moved(Instant.ofEpochMilli(current.triggerAt).atZone(zone).toLocalDate())) {
            current =
                current.copy(
                    triggerAt = reminders.nextOccurrence(
                        current,
                        Instant.ofEpochMilli(current.triggerAt),
                    ).toEpochMilli(),
                )
        }
        reminders.update(current)
        val before = occurrences(current)

        // The editor opens it as it is, and it is saved with a new text only.
        val opened = ReminderDraft(
            id = current.id,
            text = current.text,
            date = Instant.ofEpochMilli(current.triggerAt).atZone(zone).toLocalDate(),
            time = LocalTime.of(10, 0),
            repeat = current.repeat,
            priority = current.priority,
            hebrewRule = current.hebrewRule,
        )
        val saved = opened.copy(text = "יום הולדת לסבתא").withHebrewRule(initial = opened)
        val edited = reminders.edit(
            current.id,
            saved.text,
            at(saved.date),
            saved.repeat,
            saved.priority,
            saved.hebrewRule,
        )!!
        assertEquals(created.hebrewDay to created.hebrewMonth, edited.hebrewDay to edited.hebrewMonth)
        assertEquals(rule, edited.hebrewRule)
        assertEquals(before, occurrences(edited))
    }

    private companion object {
        /** Kislev in `JewishCalendar`'s numbering. */
        const val KISLEV = 9
    }

    /** The next ten times of [reminder] from its own. */
    private fun occurrences(reminder: Reminder): List<Instant> {
        var current = reminder
        return List(10) {
            val next = reminders.nextOccurrence(current, Instant.ofEpochMilli(current.triggerAt))
            current = current.copy(triggerAt = next.toEpochMilli())
            next
        }
    }

    /**
     * A saved reminder opened on an occurrence that is not its saved date (14 Adar I of a leap year, for 14 Adar in both
     * Adars) asks about its saved date, and keeps the answer chosen for it; on another date it asks about that date.
     */
    @Test
    fun `the editor asks about the saved date while the date is unchanged`() {
        val adar1 = HebrewYearly.dates(14, HebrewYearly.ADAR, HebrewYearly.BOTH_ADARS, 5787).first()
        val initial = ReminderDraft(
            id = 7,
            text = "פורים",
            date = adar1,
            time = LocalTime.NOON,
            repeat = ReminderRepeat.HEBREW_YEARLY,
            hebrewRule = HebrewYearly.BOTH_ADARS,
            hebrewDay = 14,
            hebrewMonth = HebrewYearly.ADAR,
        )
        assertEquals(14 to HebrewYearly.ADAR, initial.storedHebrewDate(initial))
        assertEquals(HebrewYearly.BOTH_ADARS, initial.withHebrewRule(initial).hebrewRule)
        assertEquals(
            "the answer changed in the editor is saved",
            HebrewYearly.ADAR_II,
            initial.copy(hebrewRule = HebrewYearly.ADAR_II).withHebrewRule(initial).hebrewRule,
        )
        val moved = initial.copy(date = LocalDate.of(2027, 1, 5))
        assertNull("another date is not the saved one", moved.storedHebrewDate(initial))
        assertNull(moved.withHebrewRule(initial).hebrewRule)
        assertNull("a new reminder has no saved date", initial.copy(id = 0).let { it.storedHebrewDate(it) })

        // 30 Kislev, on the 29th in a short year: the short-month question, about the 30th.
        val kislev = initial.copy(hebrewDay = 30, hebrewMonth = 9, hebrewRule = HebrewYearly.NEXT_DAY)
        assertEquals(HebrewYearly.NEXT_DAY, kislev.withHebrewRule(kislev).hebrewRule)
    }
}
