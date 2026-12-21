package io.github.efrul.ozersheli.stopwatch

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.executors.StopwatchStart
import io.github.efrul.ozersheli.executors.StopwatchStatus
import io.github.efrul.ozersheli.executors.StopwatchStop
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class StopwatchTest {
    private class MovingClock(var millis: Long) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId?): Clock = this

        override fun instant(): Instant = Instant.ofEpochMilli(millis)
    }

    private class MemoryStore : StopwatchStore {
        override var state = StopwatchState.OFF
    }

    private class RecordingDisplay : StopwatchDisplay {
        val shown = mutableListOf<String>()

        override fun show(state: StopwatchState) {
            shown += if (state.running) "running ${state.runningSince!! - state.banked}" else "paused ${state.banked}"
        }

        override fun showStopped(elapsedMillis: Long) {
            shown += "stopped $elapsedMillis"
        }

        override fun hide() {
            shown += "hidden"
        }
    }

    private val clock = MovingClock(1_000_000L)
    private val store = MemoryStore()
    private val display = RecordingDisplay()
    private val stopwatch = Stopwatch(store, clock, display)
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T10:00"))

    @Test
    fun `start, how long, stop, with its notification`() = runTest {
        val start = StopwatchStart(stopwatch).invoke(emptyMap(), context)
        assertEquals("הפעלתי סטופר.", start.data["text"])
        assertEquals(listOf("running 1000000"), display.shown)

        clock.millis += 192_400 // 3 minutes, 12.4 seconds
        assertEquals(
            "הסטופר פועל: 3 דקות ו-12 שניות.",
            StopwatchStatus(stopwatch).invoke(emptyMap(), context).data["text"],
        )
        // Asked again while it runs: it says so and goes on.
        val again = StopwatchStart(stopwatch).invoke(emptyMap(), context)
        assertFalse(again.data["started"] as Boolean)
        assertEquals("הסטופר כבר פועל: 3 דקות ו-12 שניות.", again.data["text"])

        val stop = StopwatchStop(stopwatch).invoke(emptyMap(), context)
        assertEquals("עצרתי את הסטופר: 3 דקות ו-12 שניות.", stop.data["text"])
        assertEquals("03:12", stop.data["clock"])
        assertEquals(StopwatchState.OFF, store.state)
        assertEquals("stopped 192400", display.shown.last())

        assertEquals("הסטופר לא פועל.", StopwatchStop(stopwatch).invoke(emptyMap(), context).data["text"])
        assertEquals("הסטופר לא פועל.", StopwatchStatus(stopwatch).invoke(emptyMap(), context).data["text"])
    }

    @Test
    fun `undo of a start forgets it, and undo of a stop runs on as it was`() = runTest {
        val start = StopwatchStart(stopwatch).invoke(emptyMap(), context)
        start.undo!!.invoke()
        assertEquals(StopwatchState.OFF, store.state)
        assertEquals("hidden", display.shown.last())

        StopwatchStart(stopwatch).invoke(emptyMap(), context)
        clock.millis += 60_000
        val stop = StopwatchStop(stopwatch).invoke(emptyMap(), context)
        clock.millis += 30_000
        stop.undo!!.invoke()
        assertEquals(90_000L, stopwatch.elapsedMillis())
        assertTrue(display.shown.last().startsWith("running"))
    }

    @Test
    fun `it runs from the stored start, so a closed app does not lose it`() {
        store.state = StopwatchState(runningSince = clock.millis - 3_725_000)
        val reopened = Stopwatch(store, clock, RecordingDisplay())
        assertEquals(3_725_000L, reopened.elapsedMillis())
        assertEquals("1:02:05", Stopwatch.clockText(3_725_000))
        // A clock set back does not give a minus.
        store.state = StopwatchState(runningSince = clock.millis + 5_000)
        assertEquals(0L, Stopwatch(store, clock, RecordingDisplay()).elapsedMillis())
    }

    @Test
    fun `a new process shows it again while it runs, and nothing once it was stopped`() {
        stopwatch.start()
        // A force stop took the notification, and the process that comes back knows only the stored start.
        val shown = RecordingDisplay()
        val reopened = Stopwatch(store, clock, shown)
        reopened.restore()
        assertEquals(listOf("running 1000000"), shown.shown)

        reopened.stop()
        shown.shown.clear()
        reopened.restore()
        assertTrue(shown.shown.isEmpty())
    }

    @Test
    fun `a pause keeps the time, laps count from the last one, and it goes on after the pause`() = runTest {
        stopwatch.start()
        clock.millis += 62_000
        assertTrue(stopwatch.lap())
        clock.millis += 10_000
        assertTrue(stopwatch.pause())
        assertFalse("a paused stopwatch marks no lap", stopwatch.lap())
        clock.millis += 600_000 // ten minutes paused: they do not count
        assertEquals(72_000L, stopwatch.elapsedMillis())
        assertEquals(
            "הסטופר מושהה על דקה ו-12 שניות.",
            StopwatchStatus(stopwatch).invoke(emptyMap(), context).data["text"],
        )

        val resumed = StopwatchStart(stopwatch).invoke(emptyMap(), context)
        assertTrue(resumed.data["started"] as Boolean)
        clock.millis += 8_000
        stopwatch.lap()
        assertEquals(listOf(62_000L, 80_000L), store.state.laps)
        assertEquals(listOf(62_000L, 18_000L), store.state.lapLengths)
        assertEquals(0L, store.state.currentLap(clock.millis))

        // Undo of the start goes back to the pause, with its laps.
        resumed.undo!!.invoke()
        assertFalse(stopwatch.running)
        assertEquals(72_000L, stopwatch.elapsedMillis())
        assertEquals(listOf(62_000L), store.state.laps)
        assertEquals("paused 72000", display.shown.last())

        stopwatch.reset()
        assertNull(stopwatch.elapsedMillis())
        assertEquals("hidden", display.shown.last())
    }

    @Test
    fun `a stopwatch stored by 0_3, a start alone, runs on`() {
        store.state = StopwatchState(runningSince = 500_000L)
        val reopened = Stopwatch(store, clock, RecordingDisplay())
        assertTrue(reopened.running)
        assertEquals(500_000L, reopened.elapsedMillis())
    }

    @Test
    fun `a dry run changes nothing`() = runTest {
        val dry = BuiltinContext(LocalDateTime.parse("2026-12-18T10:00"), dryRun = true)
        StopwatchStart(stopwatch).invoke(emptyMap(), dry)
        assertEquals(StopwatchState.OFF, store.state)
        assertTrue(display.shown.isEmpty())
    }
}
