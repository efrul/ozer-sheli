package io.github.efrul.ozersheli.platform

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

class DeviceClockTest {
    private val original = TimeZone.getDefault()

    @After
    fun restore() = TimeZone.setDefault(original)

    @Test
    fun followsTheDeviceTimeZoneWhenItChanges() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Jerusalem"))
        assertEquals(ZoneId.of("Asia/Jerusalem"), DeviceClock.zone)

        // What Android does in a running process when the device moves to another time zone.
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        assertEquals(ZoneId.of("America/New_York"), DeviceClock.zone)
        val local = LocalDateTime.now(DeviceClock)
        val expected = LocalDateTime.now(ZoneId.of("America/New_York"))
        assertTrue("$local vs $expected", java.time.Duration.between(local, expected).abs().seconds < 5)
    }

    @Test
    fun readsTheSystemTime() {
        val before = Instant.now()
        val now = DeviceClock.instant()
        assertTrue(!now.isBefore(before) && now.isBefore(before.plusSeconds(5)))
        assertEquals(ZoneId.of("UTC"), DeviceClock.withZone(ZoneId.of("UTC")).zone)
    }
}
