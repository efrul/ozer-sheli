package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** The trigger of a command answers what is said, in every way it can be said, and how its card says it. */
class TriggerSaidTest {
    private val context =
        BuiltinContext(LocalDateTime.parse("2026-12-18T10:00"), dryRun = true, zone = ZoneId.of("Asia/Jerusalem"))

    private suspend fun answer(vararg args: Pair<String, Any?>): BuiltinResult =
        TriggerSaid().invoke(mapOf(*args), context)

    @Test
    fun `a command waits for its words`() = runTest {
        val one = answer("phrase" to "לילה טוב")
        assertEquals(
            mapOf("watch" to "said", "phrases" to listOf("לילה טוב"), "text" to "כשאומרים \"לילה טוב\""),
            one.data,
        )
        assertEquals(listOf("לילה טוב"), TriggerSaid.phrases(one.data))
        assertEquals("כשאומרים \"לילה טוב\"", answer("phrase" to " \"לילה  טוב!\" ").data["text"])
    }

    @Test
    fun `the other ways to say it are one on a line, each once`() = runTest {
        val two = answer("phrase" to "לילה טוב", "also" to "הולכים לישון\n\nלילה טוב.\n")
        assertEquals(listOf("לילה טוב", "הולכים לישון"), two.data["phrases"])
        assertEquals("כשאומרים \"לילה טוב\" או \"הולכים לישון\"", two.data["text"])
        val three = answer("phrase" to "לילה טוב", "also" to "הולכים לישון\nלישון")
        assertEquals("כשאומרים \"לילה טוב\", או בעוד 2 דרכים", three.data["text"])
    }

    @Test
    fun `without words there is nothing to wait for`() = runTest {
        assertFalse(answer().ok)
        assertFalse(answer("phrase" to " ?! ").ok)
        assertEquals(emptyList<String>(), TriggerSaid.phrases(mapOf("watch" to "place", "phrases" to listOf("בית"))))
    }
}
