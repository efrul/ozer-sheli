package io.github.efrul.ozersheli.platform

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.widgets.hebrewdate.Zman
import io.github.efrul.ozersheli.zmanimPlaceOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `gives the widget the Hebrew date in parts, the parsha, candle lighting and the next zman`() {
        val wednesday = LocalDateTime.of(2026, 12, 16, 8, 30)
        val day = HebrewDates.dayInfo(wednesday, zone)
        assertEquals("ו׳", day.day)
        assertEquals("טבת", day.month)
        assertEquals("תשפ״ז", day.year)
        assertEquals("ו׳ בטבת תשפ״ז", day.full)
        assertEquals(HebrewDates.hebrewDate(LocalDate.of(2026, 12, 16), zone), day.full)
        assertEquals("ויגש", day.parsha)
        assertNull(day.holiday)
        assertEquals(LocalDateTime.of(2026, 12, 18, 15, 57), day.candleLighting)
        assertEquals("סוף שמע גר״א", day.nextZman?.name)
        assertEquals("ו׳ בטבת תשפ״ז · פרשת ויגש", HebrewDates.hebrewHeader(day))
        // A leap year's second Adar keeps its number.
        assertEquals("אדר ב׳", HebrewDates.dayInfo(LocalDateTime.of(2027, 3, 20, 12, 0), zone).month)
    }

    @Test
    fun `from candle lighting to havdalah the next zman is the end of Shabbat`() {
        val friday = HebrewDates.dayInfo(LocalDateTime.of(2026, 12, 18, 16, 0), zone)
        assertEquals(Zman("צאת השבת", LocalDateTime.of(2026, 12, 19, 17, 19)), friday.nextZman)
        assertEquals(LocalDate.of(2026, 12, 25), friday.candleLighting?.toLocalDate())
        assertEquals("ויגש", HebrewDates.dayInfo(LocalDateTime.of(2026, 12, 19, 12, 0), zone).parsha)
        // Once Shabbat is out, next week's parsha.
        assertEquals("ויחי", HebrewDates.dayInfo(LocalDateTime.of(2026, 12, 19, 18, 0), zone).parsha)
    }

    @Test
    fun `the Hebrew date turns at sunset`() {
        // Sunset in Jerusalem on 16.12.2026 is at 16:41, from the height of the city.
        val before = HebrewDates.dayInfo(LocalDateTime.of(2026, 12, 16, 16, 40), zone)
        assertFalse(before.evening)
        assertEquals("ו׳ בטבת תשפ״ז", before.full)
        assertEquals(LocalDateTime.of(2026, 12, 16, 16, 41), before.turnsAt)
        // On a plain it is four and a half minutes earlier.
        val plain = zmanimPlaceOf(null).copy(byElevation = false)
        assertTrue(HebrewDates.dayInfo(LocalDateTime.of(2026, 12, 16, 16, 40), zone, plain).evening)
        val evening = HebrewDates.dayInfo(LocalDateTime.of(2026, 12, 16, 20, 0), zone)
        assertTrue(evening.evening)
        assertEquals(LocalDate.of(2026, 12, 16), evening.date)
        assertEquals("ז׳ בטבת תשפ״ז", evening.full)
        assertEquals("ליל ז׳ בטבת תשפ״ז · פרשת ויגש", HebrewDates.hebrewHeader(evening))
        assertEquals(LocalDate.of(2026, 12, 17), evening.turnsAt?.toLocalDate())
        // Hanukkah begins on Friday evening, 4.12.2026.
        assertEquals("א׳ חנוכה", HebrewDates.dayInfo(LocalDateTime.of(2026, 12, 4, 18, 0), zone).holiday)
    }

    @Test
    fun `a holiday takes the parsha's place on the dashboard`() {
        val hanukkah = HebrewDates.dayInfo(LocalDateTime.of(2026, 12, 7, 12, 0), zone)
        assertEquals("ג׳ חנוכה", hanukkah.holiday)
        assertEquals("כ״ז בכסלו תשפ״ז · ג׳ חנוכה", HebrewDates.hebrewHeader(hanukkah))
    }

    @Test
    fun `zmanim follow the city chosen in settings`() {
        val noon = LocalDateTime.of(2026, 12, 18, 12, 0)
        // Tel Aviv lights 18 minutes before sunset, Jerusalem 40.
        val telAviv = HebrewDates.dayInfo(noon, zone, zmanimPlaceOf("tel_aviv"))
        assertEquals(LocalDateTime.of(2026, 12, 18, 16, 21), telAviv.candleLighting)
        assertEquals(ZmanimPlaces.JERUSALEM, zmanimPlaceOf(null))
        assertEquals(ZmanimPlaces.JERUSALEM, zmanimPlaceOf("atlantis"))
    }

    @Test
    fun `times follow the device's time zone`() {
        // Noon in London is 14:00 in Jerusalem, where candles are lit at 15:57: 13:57 in London.
        val london = HebrewDates.dayInfo(LocalDateTime.of(2026, 12, 18, 12, 0), ZoneId.of("Europe/London"))
        assertEquals(LocalDateTime.of(2026, 12, 18, 13, 57), london.candleLighting)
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
