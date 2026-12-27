package io.github.efrul.ozersheli.ui.reminders

import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.slots.SaidWhen
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** A new reminder whose line says when, beside what is chosen by hand (docs/design/screens.md §5). */
class ReminderWritingTest {
    private val now = LocalDateTime.of(2026, 12, 22, 19, 30)
    private val today = now.toLocalDate()
    private val new = ReminderWriting(ReminderDraft.new(now), now)

    private fun ReminderWriting.typed(line: String) =
        changed(shown.copy(text = line)).copy(said = SaidWhen.of(line, now, TimePreference.FUTURE))

    private fun at(line: String) = new.typed(line).shown.at

    @Test
    fun `an hour is the next one, and a day alone is its morning`() {
        assertEquals(today.atTime(20, 0), at("לקנות חלב בשמונה"))
        assertEquals(today.plusDays(1).atTime(7, 0), at("לקנות חלב בשבע"))
        assertEquals(today.plusDays(1).atTime(8, 0), at("לקנות חלב מחר בשמונה"))
        assertEquals(today.plusDays(1).atTime(9, 0), at("לקנות חלב מחר"))
        assertEquals("today, in the next round hour", today.atTime(20, 0), at("לקנות חלב היום"))
        assertEquals("nothing said", new.draft.at, at("לקנות חלב"))
    }

    @Test
    fun `what was chosen by hand stays`() {
        val said = new.typed("לקנות חלב מחר בשמונה")
        val later = said.changed(said.shown.copy(time = LocalTime.of(17, 30)))
        assertEquals(today.plusDays(1).atTime(17, 30), later.shown.at)
        assertEquals(today.plusDays(2).atTime(17, 30), later.typed("לקנות חלב מחרתיים בשמונה").shown.at)
    }

    @Test
    fun `it comes back as it was said, and every year only by the Hebrew date`() {
        assertEquals(ReminderRepeat.DAILY, new.typed("לקחת כדור כל יום בשמונה").shown.repeat)
        assertEquals(ReminderRepeat.WEEKLY, new.typed("להוציא פחים כל יום ראשון בשבע").shown.repeat)
        val memorial = new.typed("אזכרה לסבא כל שנה בי״ז בתמוז").shown
        assertEquals(ReminderRepeat.HEBREW_YEARLY, memorial.repeat)
        assertEquals(LocalDate.of(2027, 7, 22), memorial.date)
        assertEquals(ReminderRepeat.NONE, new.typed("יום הולדת לנועה 15.1 כל שנה").shown.repeat)
    }

    @Test
    fun `the last day of every month is on it, typed or chosen`() {
        val typed = new.typed("לשלם שכירות בסוף כל חודש בתשע").shown
        assertEquals(ReminderRepeat.MONTH_END, typed.repeat)
        assertEquals(LocalDate.of(2026, 12, 31).atTime(9, 0), typed.at)
        val start = new.typed("לקנות פרחים כל ראש חודש").shown
        assertEquals(ReminderRepeat.HEBREW_MONTHLY to LocalDate.of(2027, 1, 9), start.repeat to start.date)

        val chosen = new.changed(new.shown.copy(repeat = ReminderRepeat.HEBREW_MONTH_END))
        assertEquals(LocalDate.of(2027, 1, 8), chosen.shown.date)
        val back = chosen.changed(chosen.shown.copy(repeat = ReminderRepeat.DAILY))
        assertEquals("another repeat gives its day back", new.shown.date, back.shown.date)
        // On the last day itself, after the hour, it starts next month.
        val evening = LocalDate.of(2026, 12, 31).atTime(21, 0)
        val draft =
            ReminderDraft(date = evening.toLocalDate(), time = LocalTime.of(8, 0), repeat = ReminderRepeat.MONTH_END)
        assertEquals(LocalDate.of(2027, 1, 31), draft.onMonthEnd(evening).date)
    }
}
