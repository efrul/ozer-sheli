package io.github.efrul.ozersheli.ui.zmanim

import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** The bell's reminder rings by the place's clock, also on a phone in another time zone. */
class ZmanimReminderTest {
    @Test
    fun `a reminder before sunset in Jerusalem rings at that moment, wherever the phone is`() {
        val day = LocalDate.of(2026, 12, 16)
        val place = ZmanimPlaces.JERUSALEM
        val sunset = DayZmanim.sunset(day, place)!!
        val at = reminderAt(day, sunset, 20, place.zone)
        assertEquals(sunset.minusMinutes(20), at.atZone(place.zone).toLocalTime())
        val inNewYork = at.atZone(ZoneId.of("America/New_York")).toLocalTime()
        assertEquals(sunset.minusMinutes(20).minusHours(7), inNewYork)
    }
}
