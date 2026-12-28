package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import io.github.efrul.ozersheli.events.DayPlan
import io.github.efrul.ozersheli.executors.DayNames
import io.github.efrul.ozersheli.executors.planData
import io.github.efrul.ozersheli.ui.calendar.DayEntry
import io.github.efrul.ozersheli.ui.calendar.EntrySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** The cards of "מה יש לי היום" (docs/design/screens.md §18), from what `calendar.events` found. */
class AgendaTest {
    private val now = LocalDateTime.parse("2026-12-16T14:00")
    private val today = now.toLocalDate()

    private val meeting = DayEntry(
        title = "פגישה עם רונית",
        source = EntrySource.OURS,
        time = LocalTime.of(14, 40),
        until = LocalTime.of(15, 30),
        id = 3,
        beginMillis = 1_000,
        endMillis = 2_000,
        place = "קפה ג'ו",
    )
    private val medicine =
        DayEntry("לקחת תרופה", EntrySource.REMINDER, LocalTime.of(20, 0), repeat = "DAILY", id = 9, beginMillis = 3_000)

    private fun data(vararg plans: DayPlan) = planData(plans.toList(), now, DayNames(HebrewDates(), CalendarDates.BOTH))

    private fun answer(say: String, data: Map<String, Any?>) =
        Response.Done(say, ResultCard("סדר היום", say, "calendar.events", data = data)).toResultUi("אחר")

    @Test
    fun `what was found is what the cards show`() {
        val agenda = AgendaAnswer.of(data(DayPlan(today, listOf(meeting, medicine))) + ("connect" to true))!!
        val day = agenda.days.single()
        assertEquals("היום", day.label)
        assertEquals("ו׳ בטבת", day.hebrew)
        assertEquals("16 בדצמבר", day.civil)
        assertEquals(listOf(meeting, medicine), day.items.map { it.entry })
        assertEquals(listOf(AgendaState.NEXT, null), day.items.map { it.state })
        assertEquals("בעוד 40 דקות", day.items.first().away)
        assertTrue(agenda.connect)
        assertFalse(agenda.isEmpty)
    }

    @Test
    fun `each day keeps its own things`() {
        val tomorrow = today.plusDays(1)
        val agenda = AgendaAnswer.of(data(DayPlan(today, listOf(medicine)), DayPlan(tomorrow, listOf(meeting))))!!
        assertEquals(listOf("היום", "מחר"), agenda.days.map { it.label })
        assertEquals(listOf(listOf(medicine), listOf(meeting)), agenda.days.map { day -> day.items.map { it.entry } })
    }

    @Test
    fun `another tool's data is not an agenda, and neither is a week with nothing`() {
        assertNull(AgendaAnswer.of(emptyMap()))
        assertNull(AgendaAnswer.of(mapOf("items" to listOf(mapOf("title" to "חלב")))))
        assertNull(AgendaAnswer.of(data()))
    }

    @Test
    fun `the cards are in place of the words, and stay until they are closed`() {
        val told = "היום יש אירוע אחד ותזכורת אחת.\n14:40 פגישה עם רונית · קפה ג'ו.\n20:00 תזכורת: לקחת תרופה."
        val data = data(DayPlan(today, listOf(meeting, medicine))) + ("text" to told)
        val day = answer(told, data)
        assertEquals("", day.title)
        assertEquals(emptyList<String>(), day.lines)
        assertFalse("a list is looked at for as long as it takes", day.autoClose)

        // In "בוקר טוב" the rest of what is said is over them.
        val morning = answer("בוקר טוב! היום ו׳ בטבת תשפ״ז, פרשת ויגש. הסוללה ב-76%. $told", data)
        assertEquals("בוקר טוב!", morning.title)
        assertEquals(listOf("היום ו׳ בטבת תשפ״ז, פרשת ויגש.", "הסוללה ב-76%."), morning.lines)
        assertEquals(2, morning.agenda?.days?.single()?.items?.size)
    }

    @Test
    fun `when a day is free is said over what it has`() {
        val told = "היום פנוי עד 14:40 ומ-15:30."
        val free = answer(told, data(DayPlan(today, listOf(meeting))) + mapOf("text" to told, "free" to true))
        assertEquals(told, free.title)
        assertEquals(listOf(meeting), free.agenda?.days?.single()?.items?.map { it.entry })
    }

    @Test
    fun `a free day is said in words`() {
        val told = "מחר אין אירועים ואין תזכורות."
        val free = answer(told, data(DayPlan(LocalDate.parse("2026-12-17"), emptyList())) + ("text" to told))
        assertEquals("מחר אין אירועים ואין תזכורות.", free.title)
        assertTrue(free.agenda!!.isEmpty)
    }
}
