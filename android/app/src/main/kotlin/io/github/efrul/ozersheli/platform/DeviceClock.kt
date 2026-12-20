package io.github.efrul.ozersheli.platform

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * The system clock in the device's time zone as it is at each reading.
 *
 * `Clock.systemDefaultZone()` keeps the zone it was made in, and a change of time zone (a trip abroad) does not restart
 * the process, which the listening service can keep alive for days: until it restarted, requests would be understood,
 * reminders set and times shown in the zone the phone left. Android updates the process's default time zone when the
 * device's changes, and this reads it every time.
 */
object DeviceClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()

    override fun withZone(zone: ZoneId): Clock = system(zone)

    override fun instant(): Instant = Instant.now()

    override fun millis(): Long = System.currentTimeMillis()

    override fun toString(): String = "DeviceClock"
}
