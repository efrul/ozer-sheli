package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.AutomationRunner
import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TriggerEveryTest {
    private suspend fun ask(now: String, vararg args: Pair<String, Any?>) = TriggerEvery().invoke(
        mapOf(*args),
        BuiltinContext(LocalDateTime.parse(now), zone = ZoneId.of("Asia/Jerusalem")),
    )

    /** The first [count] times after [now], each asked again at the one before it, as the app does. */
    private suspend fun times(now: String, count: Int, vararg args: Pair<String, Any?>): List<Any?> {
        val found = ArrayList<Any?>()
        var at = now
        repeat(count) {
            at = ask(at, *args).data.getValue("next").toString()
            found += at
        }
        return found
    }

    @Test
    fun `hours are counted from the morning, and the night is out`() = runTest {
        assertEquals(
            listOf("2026-12-16T20:00", "2026-12-16T22:00", "2026-12-17T08:00", "2026-12-17T10:00"),
            times("2026-12-16T18:20", 4, "every" to "2h"),
        )
        val answer = ask("2026-12-16T18:20", "every" to "2h").data
        assertEquals("כל שעתיים, מ-08:00 עד 22:00", answer["text"])
        assertEquals(true, answer["repeats"])
        assertNull(answer[AutomationRunner.KEEP])
    }

    @Test
    fun `between hours that are said, past midnight, all day, and on some days`() = runTest {
        assertEquals(
            listOf("2026-12-16T09:45", "2026-12-16T10:00", "2026-12-17T09:00"),
            times("2026-12-16T09:30", 3, "every" to "15m", "from" to "09:00", "to" to "10:00"),
        )
        assertEquals(
            listOf("2026-12-17T01:00", "2026-12-17T22:00"),
            times("2026-12-17T00:10", 2, "every" to "3h", "from" to "22:00", "to" to "02:00"),
        )
        assertEquals(
            listOf("2026-12-16T20:00", "2026-12-17T00:00", "2026-12-17T04:00"),
            times("2026-12-16T18:00", 3, "every" to "4h", "round" to "day"),
        )
        assertEquals("כל 4 שעות, גם בלילה", ask("2026-12-16T18:00", "every" to "4h", "round" to "day").data["text"])
        // From Thursday evening to Sunday.
        val work = arrayOf("every" to "1h", "days" to listOf(1, 2, 3, 4, 5))
        assertEquals("2026-12-20T08:00", ask("2026-12-17T22:00", *work).data["next"])
        assertEquals("כל שעה בימי חול, מ-08:00 עד 22:00", ask("2026-12-17T22:00", *work).data["text"])
    }

    @Test
    fun `days, weeks and months are counted from a day that is kept`() = runTest {
        val first = ask("2026-12-16T18:00", "every" to "2d", "time" to "07:00").data
        assertEquals("2026-12-17T07:00", first["next"])
        assertEquals(mapOf("start" to "2026-12-17"), first[AutomationRunner.KEEP])
        assertEquals("כל יומיים, ב-07:00", first["text"])
        val kept = arrayOf("every" to "2d", "time" to "07:00", "start" to "2026-12-17")
        assertEquals(listOf("2026-12-19T07:00", "2026-12-21T07:00"), times("2026-12-18T12:00", 2, *kept))
        assertNull(ask("2026-12-18T12:00", *kept).data[AutomationRunner.KEEP])

        val weeks = arrayOf("every" to "2w", "start" to "2026-12-20")
        assertEquals(listOf("2026-12-20T08:00", "2027-01-03T08:00"), times("2026-12-16T18:00", 2, *weeks))
        assertEquals("כל שבועיים ביום ראשון, ב-08:00", ask("2026-12-16T18:00", *weeks).data["text"])
        val week = ask("2026-12-16T18:00", "every" to "1w", "start" to "2026-12-20").data
        assertEquals("כל שבוע ביום ראשון, ב-08:00", week["text"])
        assertEquals("כל שנתיים, ב-08:00", ask("2026-12-16T18:00", "every" to "24mo").data["text"])

        val week = arrayOf("every" to "1w", "start" to "2026-12-20")
        assertEquals(listOf("2026-12-20T08:00", "2026-12-27T08:00"), times("2026-12-16T18:00", 2, *week))
        assertEquals("כל שבוע ביום ראשון, ב-08:00", ask("2026-12-16T18:00", *week).data["text"])

        val months = arrayOf("every" to "3mo", "start" to "2026-11-30")
        assertEquals(listOf("2027-02-28T08:00", "2027-05-30T08:00"), times("2026-12-16T18:00", 2, *months))
    }

    @Test
    fun `not too often, and no other words`() = runTest {
        for (every in listOf(
            "5m",
            "0h",
            "30h",
            "1y",
            "שעה",
        )) {
            assertFalse(ask("2026-12-16T18:00", "every" to every).ok, every)
        }
    }
}
