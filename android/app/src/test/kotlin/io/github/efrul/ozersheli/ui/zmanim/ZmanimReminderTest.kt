package io.github.efrul.ozersheli.ui.zmanim

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.model.Reminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** The reminders that the zmanim screen sets and finds again by their text and their time. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ZmanimReminderTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val day = LocalDate.of(2026, 12, 16)
    private val place = ZmanimPlaces.JERUSALEM
    private val sunset = DayZmanim.sunset(day, place)!!
    private val row = ZmanRow("sunset", "שקיעה", null, sunset)

    /** The reminder rings by the place's clock, also on a phone in another time zone. */
    @Test
    fun `a reminder before sunset in Jerusalem rings at that moment, wherever the phone is`() {
        val at = reminderAt(day, sunset, 20, place.zone)
        assertEquals(sunset.minusMinutes(20), at.atZone(place.zone).toLocalTime())
        val inNewYork = at.atZone(ZoneId.of("America/New_York")).toLocalTime()
        assertEquals(sunset.minusMinutes(20).minusHours(7), inNewYork)
    }

    private fun found(text: String, minutes: Int, row: ZmanRow = this.row): Int? {
        val at = reminderAt(day, row.time, minutes, place.zone).toEpochMilli()
        return minutesBefore(app, Reminder(id = 1, text = text, triggerAt = at, createdAt = 0), row, day, place.zone)
    }

    @Test
    fun `any time before a zman, or after it, is found on its row`() {
        assertEquals(0, found("שקיעה", 0))
        assertEquals(20, found("שקיעה בעוד 20 דקות", 20))
        assertEquals(45, found("שקיעה בעוד 45 דקות", 45))
        assertEquals(90, found("שקיעה בעוד שעה וחצי", 90))
        assertEquals(-15, found("רבע שעה אחרי שקיעה", -15))
        // The day before, and the day after.
        assertEquals(20 * 60, found("שקיעה בעוד 20 שעות", 20 * 60))
        assertEquals(-10 * 60, found("10 שעות אחרי שקיעה", -10 * 60))
        // One opinion's time.
        val shema = ZmanRow("sof_zman_shma", "סוף זמן קריאת שמע", "גר״א", sunset.minusHours(7))
        assertEquals(10, found("סוף זמן קריאת שמע, גר״א בעוד 10 דקות", 10, shema))
    }

    @Test
    fun `one that an earlier version set is found too`() {
        assertEquals(30, found("שקיעה בעוד 30 דקות", 30))
    }

    @Test
    fun `another reminder of that day is not on the row`() {
        assertNull("another text", found("לקחת כביסה", 20))
        assertNull("the text of another time", found("שקיעה בעוד 20 דקות", 25))
        assertNull("on another hour", found("שקיעה", 90))
    }
}
