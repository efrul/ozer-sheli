package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.LaterSteps
import io.github.efrul.ozersheli.engine.Restore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/** "תשימו על שקט לשעה": what is changed for a time, and what comes back at its end (`change.hold`, `change.back`). */
class HoldBuiltinsTest {
    private val now = BuiltinContext(LocalDateTime.parse("2026-12-28T14:00"))

    /** A thing with a state, as the builtins of the ringer, of "נא לא להפריע" and of the torch are. */
    private class Thing(override val id: String, val arg: String, var state: String) : Builtin {
        var opens = false

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            if (opens) return BuiltinResult(data = mapOf("via" to "panel", "text" to "פתחתי את ההגדרות."))
            val value = args.getValue(arg).toString()
            val before = state
            val via = if (before == value) "none" else "root"
            val data = mapOf("text" to "$id: $value.", "via" to via)
            if (context.dryRun || args["from"]?.let { it != before } == true) return BuiltinResult(data = data)
            state = value
            return BuiltinResult(data = data, undo = { state = before }, restore = Restore(id, mapOf(arg to before)))
        }
    }

    private val ringer = Thing("ringer.set", "mode", "normal")
    private val dnd = Thing("dnd.set", "state", "off")
    private val torch = Thing("torch.set", "state", "off")
    private val wifi = Thing("device.toggle", "on", "on")
    private val holdable = Holdable(ringer, dnd, torch, wifi)

    private val waiting = linkedMapOf<String, Pair<LaterSteps, String>>()
    private var kept = 0
    private val hold = ChangeHold(
        holdable,
        later = { later, label ->
            val id = "later-${kept++}"
            waiting[id] = later to label
            { waiting.remove(id) }
        },
        waiting = { waiting.mapNotNull { (id, run) -> WaitingBack.of(id, run.first.plan) } },
        cancel = ::cancel,
        zone = { ZoneId.of("Asia/Jerusalem") },
    )

    private fun cancel(id: String): () -> Unit {
        val run = waiting.remove(id) ?: return {}
        return { waiting[id] = run }
    }

    private suspend fun ask(what: String, value: String, time: Pair<String, Any?> = "duration" to 3600L) =
        hold.invoke(mapOf("what" to what, "value" to value, time), now)

    /** The time of what waits has come. */
    private suspend fun end() {
        val run = waiting.values.single().first
        waiting.clear()
        val step = run.plan.steps.single()
        assertEquals(ChangeBack.ID, step.call)
        val args = step.args.mapValues { (_, v) -> v.toString().trim('"') }
        assertTrue(ChangeBack(holdable).invoke(args, now).ok)
    }

    @Test
    fun `quiet for an hour, and then the ring is back`() = runTest {
        val result = ask("ringer", "silent")
        assertEquals("ringer.set: silent, עד 15:00.", result.data["text"])
        assertEquals("silent", ringer.state)
        val (later, label) = waiting.values.single()
        assertEquals(Duration.ofHours(1), later.after)
        assertEquals("חזרה לצלצול", label)
        assertNull("an automation has its own end", result.restore)
        end()
        assertEquals("normal", ringer.state)
    }

    @Test
    fun `until a time, also of another day`() = runTest {
        assertEquals("dnd.set: on, עד 20:00.", ask("dnd", "on", "until" to "2026-12-28T20:00").data["text"])
        assertEquals("ringer.set: silent, ל-30 שניות.", ask("ringer", "silent", "duration" to 30L).data["text"])
        assertEquals("ringer.set: silent, לשתי דקות.", ask("ringer", "silent", "duration" to 120L).data["text"])
        waiting.clear()
        ask("dnd", "on", "until" to "2026-12-28T20:00")
        assertEquals(Duration.ofHours(6), waiting.values.single().first.after)
        val text = ask("dnd", "on", "until" to "2026-12-29T07:00").data["text"]
        assertEquals("dnd.set: on, עד מחר ב-07:00.", text)
        assertEquals("the end of the earlier one is gone", 1, waiting.size)
        end()
        assertEquals("off", dnd.state)
    }

    @Test
    fun `a new time replaces the end, and still puts back what was before the first`() = runTest {
        ringer.state = "vibrate"
        ask("ringer", "silent")
        ask("ringer", "silent", "duration" to 7200L)
        assertEquals(Duration.ofHours(2), waiting.values.single().first.after)
        end()
        assertEquals("vibrate", ringer.state)
    }

    @Test
    fun `what was so already ends as the opposite`() = runTest {
        ringer.state = "silent"
        ask("ringer", "silent")
        end()
        assertEquals("normal", ringer.state)
        wifi.state = "off"
        ask("wifi", "off")
        assertEquals("הפעלה: וויפי", waiting.values.single().second)
        end()
        assertEquals("on", wifi.state)
    }

    @Test
    fun `changed by hand since, the ringer stays`() = runTest {
        ask("ringer", "silent")
        ringer.state = "vibrate"
        end()
        assertEquals("vibrate", ringer.state)
    }

    @Test
    fun `undo takes back the change and its end`() = runTest {
        ask("torch", "on").undo!!.invoke()
        assertEquals("off", torch.state)
        assertTrue(waiting.isEmpty())
    }

    @Test
    fun `undo of a new time brings back the end of the earlier one`() = runTest {
        ask("ringer", "silent")
        ask("ringer", "silent", "duration" to 7200L).undo!!.invoke()
        assertEquals("silent", ringer.state)
        assertEquals(Duration.ofHours(1), waiting.values.single().first.after)
        end()
        assertEquals("normal", ringer.state)
    }

    @Test
    fun `a setting that only its screen changes gets no end`() = runTest {
        wifi.opens = true
        assertEquals("פתחתי את ההגדרות.", ask("wifi", "off").data["text"])
        assertTrue(waiting.isEmpty())
    }

    @Test
    fun `no time, one that passed, and one that is too far change nothing`() = runTest {
        assertEquals("change.hold: missing time", ask("ringer", "silent", "until" to null).error)
        assertEquals(ChangeHold.TOO_LONG, ask("ringer", "silent", "until" to "2026-12-28T13:00").error)
        assertEquals(ChangeHold.TOO_LONG, ask("ringer", "silent", "duration" to 8 * 86_400L).error)
        assertEquals("normal", ringer.state)
    }
}
