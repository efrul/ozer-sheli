package io.github.efrul.ozersheli.ui.home

import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.prefs.HomeZmanChip
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDayInfo
import io.github.efrul.ozersheli.widgets.hebrewdate.Zman
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class HomeStateTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val words = HebrewDates.DayWords(today = "היום", tomorrow = "מחר", yesterday = "אתמול")

    // Wednesday 16.12.2026, 08:30.
    private val now = LocalDateTime.of(2026, 12, 16, 8, 30)

    private fun reminder(id: Long, at: LocalDateTime, repeat: ReminderRepeat = ReminderRepeat.NONE) = Reminder(
        id = id,
        text = "תזכורת $id",
        triggerAt = at.atZone(zone).toInstant().toEpochMilli(),
        repeat = repeat,
        createdAt = 0L,
    )

    @Test
    fun `next up has the time, its day, what it is, and the next alarm in its place`() {
        val items = HomeUiState.upcoming(
            now,
            zone,
            words,
            listOf(
                reminder(1, now.withHour(9).withMinute(0)),
                reminder(2, now.withHour(17).withMinute(30), ReminderRepeat.WEEKLY),
                reminder(3, now.plusDays(1).withHour(8).withMinute(0)),
            ),
            alarm = now.plusDays(1).withHour(6).withMinute(45),
        )
        assertEquals(listOf("09:00", "17:30", "06:45"), items.map { it.time })
        assertEquals(listOf("היום", "היום", "מחר"), items.map { it.day })
        assertEquals(listOf(UpcomingKind.REMINDER, UpcomingKind.REPEATING, UpcomingKind.ALARM), items.map { it.kind })
        assertEquals(HomeUiState.ALARM_ID, items.last().id)

        // An overdue reminder stays first, with its day; a later one is a weekday or a date.
        val later = HomeUiState.upcoming(
            now,
            zone,
            words,
            listOf(
                reminder(4, now.minusDays(1).withHour(20).withMinute(0)),
                reminder(5, now.plusDays(2).withHour(10).withMinute(0)),
                reminder(6, now.plusDays(10).withHour(10).withMinute(0)),
            ),
            alarm = null,
        )
        assertEquals(listOf("אתמול", "יום שישי", "26 בדצמבר"), later.map { it.day })
        assertEquals(listOf(true, false, false), later.map { it.overdue })
    }

    @Test
    fun `next up has the calendar's coming events between the reminders, with minutes when one is close`() {
        fun event(id: Long, title: String, start: LocalDateTime, allDay: Boolean = false) = CalendarEntry(
            title = title,
            start = start,
            end = start.plusHours(1),
            allDay = allDay,
            eventId = id,
            beginMillis = start.atZone(zone).toInstant().toEpochMilli(),
            endMillis = start.plusHours(1).atZone(zone).toInstant().toEpochMilli(),
        )
        val standup = event(40, "ישיבת צוות", now.withMinute(49).withSecond(30))
        val items = HomeUiState.upcoming(
            now,
            zone,
            words,
            listOf(reminder(1, now.withHour(17).withMinute(30))),
            alarm = null,
            events = listOf(
                standup,
                event(41, "", now.withHour(12)),
                // A whole day has no time to show, and a meeting that began is not coming.
                event(42, "יום הולדת", now.toLocalDate().atStartOfDay(), allDay = true),
                event(43, "שיחה", now.minusMinutes(10)),
            ),
        )
        assertEquals(listOf("08:49", "12:30", "17:30"), items.map { it.time })
        assertEquals(listOf(UpcomingKind.EVENT, UpcomingKind.EVENT, UpcomingKind.REMINDER), items.map { it.kind })
        assertEquals("19 minutes and a half: in 20", 20L, items[0].minutesAway)
        assertNull("more than an hour away", items[1].minutesAway)
        assertEquals(CalendarEventRef(40, standup.beginMillis, standup.endMillis), items[0].event)
        assertEquals("ישיבת צוות", items[0].text)
        assertNull(items[2].event)
    }

    @Test
    fun `the zmanim chip shows the next zman, candle lighting, or nothing`() {
        val day = HebrewDayInfo(
            date = LocalDate.of(2026, 12, 16),
            day = "ו׳",
            month = "טבת",
            year = "תשפ״ז",
            candleLighting = LocalDateTime.of(2026, 12, 18, 16, 5),
            nextZman = Zman("חצות היום", now.withHour(11).withMinute(35)),
        )
        assertEquals(
            ZmanChip("חצות היום 11:35", candles = false, date = now.toLocalDate()),
            ZmanChip.of(HomeZmanChip.NEXT, day, now, words) { null },
        )
        assertEquals(
            ZmanChip("שישי 16:05", candles = true, date = LocalDate.of(2026, 12, 18)),
            ZmanChip.of(HomeZmanChip.CANDLES, day, now, words) { null },
        )
        assertNull(ZmanChip.of(HomeZmanChip.OFF, day, now, words) { null })

        // After nightfall nothing is left today: tomorrow's first zman, said with its day.
        val night = now.withHour(22)
        val tomorrow = day.copy(nextZman = Zman("זריחה", LocalDateTime.of(2026, 12, 17, 6, 38)))
        assertEquals(
            ZmanChip("זריחה מחר 06:38", candles = false, date = LocalDate.of(2026, 12, 17)),
            ZmanChip.of(HomeZmanChip.NEXT, day.copy(nextZman = null), night, words) { tomorrow },
        )
    }
}
