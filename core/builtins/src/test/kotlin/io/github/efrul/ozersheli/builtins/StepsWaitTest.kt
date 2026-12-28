package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalDateTime

class StepsWaitTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T10:00"), dryRun = false)

    @Test
    fun `it says how long, and that a long one goes on later`() = runTest {
        val long = StepsWait().invoke(mapOf("duration" to 300), context)
        assertEquals(Duration.ofMinutes(5), long.pause)
        assertEquals("ההמשך בעוד 5 דקות.", long.data["text"])
        val short = StepsWait().invoke(mapOf("duration" to 10), context)
        assertEquals("", short.data["text"])
        assertEquals(false, short.data["long"])
    }

    @Test
    fun `until a time, and what comes then`() = runTest {
        val until = StepsWait().invoke(mapOf("until" to "2026-12-18T12:00"), context)
        assertEquals(Duration.ofHours(2), until.pause)
        assertEquals("ההמשך ב-12:00.", until.data["text"])
        val back = context.copy(next = StepsRestore().id)
        assertEquals(
            "בעוד 20 דקות הכול יחזור למה שהיה.",
            StepsWait().invoke(mapOf("duration" to 1200), back).data["text"],
        )
        val later = StepsWait().invoke(mapOf("until" to "2026-12-20T17:00"), back)
        assertEquals("מחרתיים ב-17:00 הכול יחזור למה שהיה.", later.data["text"])
        for (time in listOf("2026-12-18T09:00", "2026-12-28T09:00")) {
            assertFalse(StepsWait().invoke(mapOf("until" to time), context).ok, time)
        }
    }

    @Test
    fun `from a second to a day`() = runTest {
        for (seconds in listOf(0, 86_401)) assertFalse(StepsWait().invoke(mapOf("duration" to seconds), context).ok)
    }
}
