package io.github.efrul.ozersheli.ui.calendar

import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** An event written in one line in the calendar's pill. */
class QuickEventTest {
    private fun of(text: String) = QuickEvent.of(text, LocalDateTime.of(2026, 12, 22, 9, 0))

    @Test
    fun `the time is taken out of the title, wherever it stands`() {
        assertEquals(QuickEvent("רופא שיניים", LocalTime.of(17, 30)), of("רופא שיניים ב-17:30"))
        assertEquals(QuickEvent("רופא שיניים", LocalTime.of(17, 30)), of("רופא שיניים 17:30"))
        assertEquals(QuickEvent("אסיפת הורים", LocalTime.of(20, 30)), of("בשמונה וחצי בערב אסיפת הורים"))
        assertEquals(QuickEvent("פגישה עם רונית", LocalTime.of(11, 0)), of("פגישה בשעה 11 עם רונית"))
    }

    @Test
    fun `without a time it is for the whole day, and what is not a time stays in the title`() {
        assertEquals(QuickEvent("יום ההולדת של נגה", null), of(" יום ההולדת  של נגה "))
        assertEquals(QuickEvent("לקנות 3 ספרים", null), of("לקנות 3 ספרים"))
        assertEquals(QuickEvent("ארוחה בבית של סבתא", null), of("ארוחה בבית של סבתא"))
        // A line that is only a time has nothing else for a title.
        assertEquals(QuickEvent("17:30", null), of("17:30"))
    }

    @Test
    fun `it is saved with the alert that a new event gets`() {
        val zone = ZoneId.of("Asia/Jerusalem")
        val day = LocalDate.of(2026, 12, 23)
        val timed = of("רופא שיניים ב-17:30").on(day, CalendarSettings(alert = 60), zone)
        assertEquals("רופא שיניים", timed.title)
        assertEquals(day.atTime(17, 30).atZone(zone).toInstant().toEpochMilli(), timed.startAt)
        assertEquals(listOf(60), timed.alerts)
        assertEquals(listOf(-540), of("יום ההולדת של נגה").on(day, CalendarSettings(), zone).alerts)
    }
}
