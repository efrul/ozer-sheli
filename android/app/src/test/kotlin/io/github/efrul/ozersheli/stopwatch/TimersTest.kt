package io.github.efrul.ozersheli.stopwatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class TimersTest {
    private class MovingClock(var millis: Long) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId?): Clock = this

        override fun instant(): Instant = Instant.ofEpochMilli(millis)
    }

    private class MemoryStore : TimerStore {
        override var timers: List<AppTimer> = emptyList()
    }

    private class Recorder :
        TimerDisplay,
        TimerAlarms {
        val armed = mutableMapOf<String, Long>()
        val shown = mutableMapOf<String, AppTimer>()

        override fun arm(id: String, at: Long) {
            armed[id] = at
        }

        override fun cancel(id: String) {
            armed -= id
        }

        override fun show(timer: AppTimer) {
            shown[timer.id] = timer
        }

        override fun hide(id: String) {
            shown -= id
        }
    }

    private val clock = MovingClock(1_000_000L)
    private val store = MemoryStore()
    private val out = Recorder()
    private val timers = Timers(store, clock, out, out)

    @Test
    fun `several run at once, each with its alarm, name and notification`() {
        val pasta = timers.start(10 * Timers.MINUTE, "  פסטה ")
        val eggs = timers.start(3 * Timers.MINUTE)
        assertEquals("פסטה", pasta.label)
        assertNull(eggs.label)
        assertEquals(mapOf(pasta.id to 1_600_000L, eggs.id to 1_180_000L), out.armed)
        assertEquals(2, out.shown.size)

        clock.millis += 150_000
        assertEquals(450_000L, timers.timers.value[0].left(clock.millis))
        assertEquals(0.25f, timers.timers.value[0].progress(clock.millis), 0.001f)
        assertEquals(store.timers, timers.timers.value)
    }

    @Test
    fun `a pause stops the time and its alarm, and it goes on from what was left`() {
        val t = timers.start(5 * Timers.MINUTE)
        clock.millis += 60_000
        timers.pause(t.id)
        assertFalse(t.id in out.armed)
        clock.millis += 600_000
        assertEquals(240_000L, timers.timers.value.single().left(clock.millis))

        timers.resume(t.id)
        assertEquals(clock.millis + 240_000, out.armed[t.id])
    }

    @Test
    fun `a minute more moves the end and the total, and a ringing timer starts again for a minute`() {
        val t = timers.start(2 * Timers.MINUTE)
        timers.addMinute(t.id)
        assertEquals(1_180_000L, out.armed[t.id])
        assertEquals(3 * Timers.MINUTE, timers.timers.value.single().totalMillis)

        clock.millis = 1_180_000L
        timers.ring(t.id)
        assertTrue(out.shown.getValue(t.id).ringing)
        assertEquals(0L, timers.timers.value.single().left(clock.millis))

        timers.addMinute(t.id)
        val again = timers.timers.value.single()
        assertFalse(again.ringing)
        assertEquals(clock.millis + Timers.MINUTE, out.armed[t.id])

        timers.cancel(t.id)
        assertTrue(timers.timers.value.isEmpty())
        assertTrue(out.shown.isEmpty() && out.armed.isEmpty())
    }

    @Test
    fun `one that was cancelled goes on as if it was not, and one whose time came meanwhile rings`() {
        val pasta = timers.start(10 * Timers.MINUTE, "פסטה")
        val eggs = timers.start(3 * Timers.MINUTE, "ביצים")
        clock.millis += Timers.MINUTE
        timers.cancel(pasta.id)
        timers.cancel(eggs.id)

        clock.millis += 3 * Timers.MINUTE
        timers.putBack(eggs)
        timers.putBack(pasta)
        timers.putBack(pasta)
        assertEquals(listOf(pasta, eggs).map { it.id }.toSet(), timers.timers.value.map { it.id }.toSet())
        assertEquals(mapOf(pasta.id to pasta.endsAt), out.armed)
        assertTrue(out.shown.getValue(eggs.id).ringing)
        assertEquals("it rings from now", clock.millis, out.shown.getValue(eggs.id).endsAt)
    }

    @Test
    fun `one that rings already does not start to ring again`() {
        val t = timers.start(Timers.MINUTE)
        clock.millis += Timers.MINUTE
        timers.ring(t.id)
        val ringing = timers.timers.value.single()
        clock.millis += 30_000
        timers.ring(t.id)
        assertEquals(ringing, timers.timers.value.single())
    }

    @Test
    fun `an alarm that comes early arms again instead of ringing`() {
        val t = timers.start(Timers.MINUTE)
        clock.millis += 30_000
        timers.ring(t.id)
        assertFalse(timers.timers.value.single().ringing)
        assertEquals(1_060_000L, out.armed[t.id])
    }

    @Test
    fun `after the process stops, they come back, and one that ended meanwhile rings`() {
        val short = timers.start(Timers.MINUTE, "תה")
        val long = timers.start(30 * Timers.MINUTE)
        val paused = timers.start(5 * Timers.MINUTE)
        timers.pause(paused.id)

        clock.millis += 5 * Timers.MINUTE
        val again = Recorder()
        Timers(store, clock, again, again).restore()
        assertTrue(again.shown.getValue(short.id).ringing)
        assertFalse(short.id in again.armed)
        assertEquals(long.endsAt, again.armed[long.id])
        assertFalse(again.shown.getValue(paused.id).running)
        assertEquals(3, again.shown.size)
    }
}
