package io.github.efrul.ozersheli.executors

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.stopwatch.AppTimer
import io.github.efrul.ozersheli.stopwatch.TimerAlarms
import io.github.efrul.ozersheli.stopwatch.TimerDisplay
import io.github.efrul.ozersheli.stopwatch.TimerStore
import io.github.efrul.ozersheli.stopwatch.Timers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** `timers.*`: the assistant's own timers by voice, on a phone without a clock app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class TimersBuiltinsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")

    private val clock = object : Clock() {
        var now: Instant = LocalDateTime.parse("2026-12-22T14:00").atZone(zone).toInstant()

        override fun getZone(): ZoneId = this@TimersBuiltinsTest.zone

        override fun withZone(zone: ZoneId?): Clock = this

        override fun instant(): Instant = now
    }

    private object Nowhere : TimerDisplay, TimerAlarms {
        override fun show(timer: AppTimer) = Unit

        override fun hide(id: String) = Unit

        override fun arm(id: String, at: Long) = Unit

        override fun cancel(id: String) = Unit
    }

    private val timers = Timers(
        object : TimerStore {
            override var timers: List<AppTimer> = emptyList()
        },
        clock,
        Nowhere,
        Nowhere,
    )

    private val at get() = BuiltinContext(LocalDateTime.ofInstant(clock.now, zone))

    private suspend fun start(vararg args: Pair<String, Any?>, dryRun: Boolean = false): BuiltinResult =
        TimersStart(timers, clock).invoke(mapOf(*args), BuiltinContext(at.now, dryRun = dryRun))

    private suspend fun stop(vararg args: Pair<String, Any?>): BuiltinResult =
        TimersStop(timers, clock).invoke(mapOf(*args), at)

    private suspend fun change(vararg args: Pair<String, Any?>): BuiltinResult =
        TimersChange(timers, clock).invoke(mapOf(*args), at)

    private suspend fun left(vararg args: Pair<String, Any?>): BuiltinResult =
        TimersLeft(timers, clock).invoke(mapOf(*args), at)

    private fun later(seconds: Long) {
        clock.now = clock.now.plusSeconds(seconds)
        timers.timers.value.filter { it.running && it.endsAt!! <= clock.millis() }.forEach { timers.ring(it.id) }
    }

    private val BuiltinResult.text get() = data["text"]

    @Suppress("UNCHECKED_CAST")
    private val BuiltinResult.rows get() = data["items"] as List<Map<String, Any?>>

    @Test
    fun `it starts, says for how long and under which name, and undo takes it back`() = runTest {
        val plain = start("duration" to 600L)
        assertEquals("הפעלתי טיימר ל-10 דקות.", plain.text)
        assertEquals("14:10", plain.data["until"])
        assertEquals("הפעלתי את הטיימר \"פסטה\" לחצי שעה.", start("duration" to 1800L, "label" to "פסטה").text)
        assertEquals(2, timers.timers.value.size)

        plain.undo!!()
        assertEquals("פסטה", timers.timers.value.single().label)

        start("duration" to 60L, dryRun = true)
        assertEquals("a dry run starts nothing", 1, timers.timers.value.size)
        assertFalse(start().ok)
        assertFalse(start("duration" to 0L).ok)
    }

    @Test
    fun `how much is left, of one, of the one that was named, and of a paused or an ended one`() = runTest {
        assertEquals("אין טיימר פעיל.", left().text)
        start("duration" to 600L, "label" to "פסטה")
        later(348)
        assertEquals("הטיימר \"פסטה\" יצלצל בעוד 4 דקות ו-12 שניות, ב-14:10.", left().text)
        assertTrue("one timer is a sentence", left().rows.isEmpty())

        start("duration" to 180L)
        val both = left()
        assertEquals("יש 2 טיימרים. הטיימר יצלצל בעוד 3 דקות, ב-14:08.", both.text)
        assertEquals(listOf("טיימר", "פסטה"), both.rows.map { it["name"] })
        assertEquals(listOf("עוד 3 דק׳", "עוד 5 דק׳"), both.rows.map { it["left"] })
        assertEquals("10 דקות, עד 14:10", both.rows.last()["detail"])

        val named = left("label" to "הפסטה")
        assertEquals("הטיימר \"פסטה\" יצלצל בעוד 4 דקות ו-12 שניות, ב-14:10.", named.text)
        assertEquals("לא מצאתי טיימר בשם \"עוגה\".", left("label" to "עוגה").text)

        timers.pause(timers.timers.value.first { it.label == null }.id)
        assertEquals("הטיימר מושהה על 3 דקות.", left("duration" to 180L).text)
        later(252)
        assertEquals("הזמן של הטיימר \"פסטה\" נגמר.", left("label" to "פסטה").text)
    }

    @Test
    fun `the only one stops, and undo starts it from where it was`() = runTest {
        assertEquals("אין טיימר פעיל.", stop().text)
        start("duration" to 600L)
        val end = timers.timers.value.single().endsAt
        later(60)
        val stopped = stop()
        assertEquals("ביטלתי את הטיימר.", stopped.text)
        assertTrue(timers.timers.value.isEmpty())
        later(60)
        stopped.undo!!()
        assertEquals(end, timers.timers.value.single().endsAt)
    }

    @Test
    fun `of several it asks which one, and each row's request says which`() = runTest {
        start("duration" to 600L, "label" to "פסטה")
        start("duration" to 1800L)
        val asked = stop()
        assertEquals("יש 2 טיימרים. איזה לבטל?", asked.text)
        assertEquals(0, asked.data["stopped"])
        assertEquals(
            listOf("לבטל את הטיימר בשם פסטה", "לבטל את הטיימר של חצי שעה"),
            asked.rows.map { it["stop"] },
        )
        assertEquals(2, timers.timers.value.size)

        assertEquals("ביטלתי את הטיימר \"פסטה\".", stop("label" to "הפסטה").text)
        assertEquals("ביטלתי את הטיימר.", stop("duration" to 1800L).text)
        assertTrue(timers.timers.value.isEmpty())
    }

    @Test
    fun `the one that rings is the one to stop, and there is nothing to take back`() = runTest {
        start("duration" to 600L)
        start("duration" to 60L, "label" to "תה")
        later(60)
        val stopped = stop()
        assertEquals("עצרתי את הטיימר \"תה\".", stopped.text)
        assertNull(stopped.undo)
        assertEquals(600_000L, timers.timers.value.single().totalMillis)
    }

    @Test
    fun `more time, a pause and going on, each of which can be taken back`() = runTest {
        assertEquals("אין טיימר פעיל.", change("do" to "add", "by" to 300L).text)
        start("duration" to 600L)
        val more = change("do" to "add", "by" to 300L)
        assertEquals("הוספתי 5 דקות לטיימר, והוא יצלצל ב-14:15.", more.text)
        more.undo!!()
        assertEquals("הטיימר יצלצל בעוד 10 דקות, ב-14:10.", left().text)

        later(60)
        assertEquals("השהיתי את הטיימר. נשארו 9 דקות.", change("do" to "pause").text)
        assertEquals("אין טיימר שרץ עכשיו.", change("do" to "pause").text)
        later(600)
        assertEquals("הטיימר ממשיך, ויצלצל ב-14:20.", change("do" to "resume").text)

        // With another one it has to be said which; the one that rings is the one that is meant.
        start("duration" to 60L, "label" to "תה")
        assertEquals("יש 2 טיימרים. איזה מהם?", change("do" to "add", "by" to 60L).text)
        assertEquals("לא מצאתי טיימר בשם \"עוגה\".", change("do" to "pause", "label" to "עוגה").text)
        later(60)
        assertEquals("הוספתי דקה לטיימר \"תה\", והוא יצלצל ב-14:13.", change("do" to "add", "by" to 60L).text)
        assertFalse(change("do" to "add").ok)
    }

    @Test
    fun `taking back a change does not bring back a timer that was stopped since`() = runTest {
        start("duration" to 600L)
        val more = change("do" to "add", "by" to 300L)
        timers.cancel(timers.timers.value.single().id)
        more.undo!!()
        assertTrue(timers.timers.value.isEmpty())
    }

    @Test
    fun `every one of them, when asked`() = runTest {
        repeat(3) { start("duration" to 600L + it) }
        val stopped = stop("which" to "all")
        assertEquals("ביטלתי 3 טיימרים.", stopped.text)
        assertTrue(timers.timers.value.isEmpty())
        stopped.undo!!()
        assertEquals(3, timers.timers.value.size)
    }
}
