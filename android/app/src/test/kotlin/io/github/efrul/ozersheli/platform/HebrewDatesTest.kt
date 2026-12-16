package io.github.efrul.ozersheli.platform

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class HebrewDatesTest {
    private val zone = ZoneId.of("Asia/Jerusalem")

    @Test
    fun `formats the Hebrew calendar date with Hebrew numerals`() {
        assertEquals("ו׳ בטבת תשפ״ז", HebrewDates.hebrewDate(LocalDate.of(2026, 12, 16), zone))
    }

    @Test
    fun `gives the widget the Hebrew date in parts, without what needs KosherJava`() {
        val day = HebrewDates.dayInfo(LocalDate.of(2026, 12, 16), zone)
        assertEquals("ו׳", day.day)
        assertEquals("טבת", day.month)
        assertEquals("תשפ״ז", day.year)
        assertEquals("ו׳ בטבת תשפ״ז", day.full)
        assertEquals(HebrewDates.hebrewDate(LocalDate.of(2026, 12, 16), zone), day.full)
        assertNull(day.parsha)
        assertNull(day.candleLighting)
        assertNull(day.nextZman)
        // A leap year's second Adar keeps its number.
        assertEquals("אדר ב׳", HebrewDates.dayInfo(LocalDate.of(2027, 3, 20), zone).month)
    }

    @Test
    fun `relative times read naturally`() {
        val now = LocalDateTime.of(2026, 12, 16, 12, 0) // Wednesday
        assertEquals("20:00", HebrewDates.relative(now.withHour(20), now, "מחר"))
        assertEquals("מחר 06:30", HebrewDates.relative(LocalDateTime.of(2026, 12, 17, 6, 30), now, "מחר"))
        assertEquals("יום שישי 09:00", HebrewDates.relative(LocalDateTime.of(2026, 12, 18, 9, 0), now, "מחר"))
        assertEquals("24 בדצמבר 09:00", HebrewDates.relative(LocalDateTime.of(2026, 12, 24, 9, 0), now, "מחר"))
    }

    @Test
    fun `greets by the hour`() {
        assertEquals(R.string.greeting_morning, HebrewDates.greeting(LocalTime.of(7, 0)))
        assertEquals(R.string.greeting_noon, HebrewDates.greeting(LocalTime.of(13, 0)))
        assertEquals(R.string.greeting_evening, HebrewDates.greeting(LocalTime.of(19, 0)))
        assertEquals(R.string.greeting_night, HebrewDates.greeting(LocalTime.of(2, 0)))
    }
}
