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
    fun `from a second to a day`() = runTest {
        for (seconds in listOf(0, 86_401)) assertFalse(StepsWait().invoke(mapOf("duration" to seconds), context).ok)
    }
}
