package io.github.efrul.ozersheli.stub

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class StubAssistantEngineTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneId.of("Asia/Jerusalem"))

    private class Recording(override val id: String, private val data: Map<String, Any?> = emptyMap()) : Builtin {
        val calls = mutableListOf<Map<String, Any?>>()
        var undone = false

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            calls += args
            return BuiltinResult(data = data + args, undo = { undone = true })
        }
    }

    private val notes = Recording("notes.create")
    private val lists = Recording("lists.add", mapOf("items" to listOf("חלב", "לחם")))
    private val show = Recording("lists.show", mapOf("summary" to "ברשימת קניות: חלב"))
    private val torch = Recording("torch.set")
    private val engine = StubAssistantEngine(listOf(notes, lists, show, torch), clock)

    @Test
    fun `runs the few requests it knows through the builtins`() = runTest {
        val note = engine.handle(Request("פתק: לקנות פרחים"))
        assertTrue(note is Response.Done)
        assertEquals("לקנות פרחים", notes.calls.single()["text"])

        val added = engine.handle(Request("להוסיף חלב ולחם לקניות"))
        assertTrue(added is Response.Done)
        assertEquals("קניות", lists.calls.single()["list"])
        assertEquals("חלב ולחם", lists.calls.single()["items"])

        engine.undo()
        assertTrue(lists.undone)

        val shown = engine.handle(Request("מה ברשימת הקניות?")) as Response.Done
        assertEquals("ברשימת קניות: חלב", shown.say)

        engine.handle(Request("לכבות את הפנס"))
        assertEquals("off", torch.calls.single()["state"])
    }

    @Test
    fun `asks, offers choices, and says when it does not understand`() = runTest {
        assertTrue(engine.handle(Request("תזכורת לקנות חלב")) is Response.NeedsInput)
        assertTrue(engine.handle(Request("קניות")) is Response.DidYouMean)
        val confirm = engine.handle(Request("שלח לאמא שאני בדרך")) as Response.NeedsConfirmation
        assertTrue(engine.confirm(confirm.token) is Response.Failed)
        assertEquals(
            StubAssistantEngine.NOT_UNDERSTOOD,
            (engine.handle(Request("מה מזג האוויר")) as Response.NotUnderstood).say,
        )
    }
}
