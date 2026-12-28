package io.github.efrul.ozersheli.ui.calendar

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.widgets.WidgetMark
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The month widget shows what the calendar shows. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class WidgetMonthTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val wednesday = LocalDate.of(2026, 12, 16)

    private fun month(basis: MonthBasis, shown: CalendarDates) =
        CalendarModel.month(basis, wednesday, HebrewDates(inIsrael = true)) { date ->
            if (date ==
                wednesday
            ) {
                listOf(DayMark.EVENT, DayMark.HEBREW, DayMark.DEVICE, DayMark.REMINDER)
            } else {
                emptyList()
            }
        }.forWidget(shown, app.resources)

    private fun day(date: LocalDate, basis: MonthBasis, shown: CalendarDates) =
        month(basis, shown).weeks.flatten().single { it.date == date }

    @Test
    fun bothDatesTheMonthsFirst() {
        val day = day(wednesday, MonthBasis.GREGORIAN, CalendarDates.BOTH)
        assertEquals("16", day.main)
        assertEquals("ו׳", day.other)
        assertEquals("דצמבר 2026", month(MonthBasis.GREGORIAN, CalendarDates.BOTH).title)
        assertEquals("כסלו–טבת תשפ״ז", month(MonthBasis.GREGORIAN, CalendarDates.BOTH).subtitle)
        assertEquals("ו׳", day(wednesday, MonthBasis.HEBREW, CalendarDates.BOTH).main)
    }

    @Test
    fun oneKindOfDatesLeavesNothingOfTheOther() {
        val month = month(MonthBasis.HEBREW, CalendarDates.HEBREW)
        assertEquals("טבת תשפ״ז", month.title)
        assertNull(month.subtitle)
        assertTrue(month.weeks.flatten().all { it.other == null })
    }

    @Test
    fun holidaysAndMarksAreThoseOfTheCalendar() {
        val chanuka = day(LocalDate.of(2026, 12, 8), MonthBasis.GREGORIAN, CalendarDates.BOTH)
        assertTrue(chanuka.holiday)
        assertTrue(chanuka.description, chanuka.description.contains("חנוכה"))
        val marks = day(wednesday, MonthBasis.GREGORIAN, CalendarDates.BOTH).marks
        assertEquals(listOf(WidgetMark.EVENT, WidgetMark.EVENT, WidgetMark.DEVICE), marks)
    }

    @Test
    fun theArrowsGoToTheMonthsAroundThisOne() {
        WidgetShots.monthBasis(app, "HEBREW")
        val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)
        val titles = runBlocking { listOf(-1, 0, 1).map { graph.month(wednesday, it)?.title } }
        assertEquals(listOf("כסלו תשפ״ז", "טבת תשפ״ז", "שבט תשפ״ז"), titles)
    }
}
