package io.github.efrul.ozersheli.ui.home

import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.prefs.HomeZmanChip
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
            ZmanChip("חצות היום 11:35", candles = false, ask = "מתי חצות היום"),
            ZmanChip.of(HomeZmanChip.NEXT, day, now, words) { null },
        )
        assertEquals(
            ZmanChip("שישי 16:05", candles = true, ask = "מתי הדלקת נרות"),
            ZmanChip.of(HomeZmanChip.CANDLES, day, now, words) { null },
        )
        assertNull(ZmanChip.of(HomeZmanChip.OFF, day, now, words) { null })

        // After nightfall nothing is left today: tomorrow's first zman, said with its day.
        val night = now.withHour(22)
        val tomorrow = day.copy(nextZman = Zman("זריחה", LocalDateTime.of(2026, 12, 17, 6, 38)))
        assertEquals(
            ZmanChip("זריחה מחר 06:38", candles = false, ask = "מתי זריחה מחר"),
            ZmanChip.of(HomeZmanChip.NEXT, day.copy(nextZman = null), night, words) { tomorrow },
        )
    }
}
