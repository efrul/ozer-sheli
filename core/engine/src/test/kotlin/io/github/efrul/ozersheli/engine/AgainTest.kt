package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.LocalDateTime

/** "שוב פעם", and "עוד קצת" after the volume or the brightness (docs/nlu/README.md, "הקשר ודיאלוג"). */
class AgainTest {
    private val moved = mutableListOf<String>()

    private fun builtin(id: String) = FakeBuiltin(id) { args ->
        moved += (listOf(id) + args.values.map { it.toString() }.filter { it.isNotEmpty() }).joinToString(" ")
        BuiltinResult(data = mapOf("text" to "בוצע"), undo = { moved += "undo" })
    }

    private fun direction(tool: String, id: String) =
        listOf(interpretation(tool, "direction" to SlotValue.Enum(id, id)))

    private fun call(name: String) =
        listOf(interpretation("phone.call", "contact" to SlotValue.Entity(SlotType.CONTACT, name)))

    private val finder = FakeBuiltin("contacts.find") { args ->
        BuiltinResult(data = mapOf("found" to true, "ambiguous" to false, "name" to args["query"], "phone" to "1"))
    }

    private val dialed = FakeBuiltin("phone.dial") { BuiltinResult(data = mapOf("text" to "התקשרתי.")) }

    private val again = listOf(interpretation("assistant.repeat"))

    private val engine = DefaultAssistantEngine(
        TableRecognizer(
            mapOf(
                "תגביר" to direction("volume.adjust", "up"),
                "תנמיך" to direction("volume.adjust", "down"),
                "עוצמה 50" to listOf(interpretation("volume.set", "level" to SlotValue.Number(50.0, "50"))),
                "תוריד את הבהירות" to direction("brightness.set", "down"),
                "מה הסוללה" to listOf(interpretation("battery.status")),
                "שוב פעם" to again,
                "עוד פעם" to again,
                "תעתיקו את זה" to listOf(interpretation("answer.copy")),
                "תתקשרו לדני" to call("דני"),
            ),
        ),
        SkillRegistry.build(
            listOf("core.device", "core.assistant", "core.calls").map {
                InstalledPack(PackLoader.load(Path.of("../../skills/$it")).pack!!)
            },
            builtins = EngineFixtures.specs,
        ),
        listOf("volume.adjust", "volume.set", "brightness.set", "battery.status", "clipboard.write")
            .map(::builtin) + listOf(finder, dialed),
        RecordingLauncher(),
    )

    private suspend fun ask(text: String, at: LocalDateTime = NOW) = engine.handle(Request(text, now = at))

    @Test
    fun `again does the last action once more`() = runTest {
        ask("תגביר")
        assertInstanceOf(Response.Done::class.java, ask("שוב פעם"))
        ask("תעשו את זה עוד פעם, בבקשה")
        assertEquals(List(3) { "volume.adjust up" }, moved)
    }

    @Test
    fun `after a request that was not understood, again asks before it calls`() = runTest {
        ask("תתקשרו לדני")
        assertInstanceOf(Response.Done::class.java, ask("שוב פעם"), "right after the call it is the call")
        assertEquals(2, dialed.calls.size)
        assertInstanceOf(Response.NotUnderstood::class.java, ask("בלה בלה"))
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, ask("שוב פעם"))
        assertEquals("התקשרות לאיש קשר: דני. לבצע?", asked.summary)
        // Said once more, it is the question that is asked again, and "לא" calls nobody.
        assertEquals(asked, ask("עוד פעם"))
        ask("לא")
        assertEquals(2, dialed.calls.size)
        assertInstanceOf(Response.NeedsConfirmation::class.java, ask("שוב פעם"))
        assertInstanceOf(Response.Done::class.java, ask("כן"))
        assertEquals(3, dialed.calls.size)
        assertInstanceOf(Response.Done::class.java, ask("שוב פעם"), "the call is again what was done last")
        assertEquals(4, dialed.calls.size)
    }

    @Test
    fun `after a request that was not understood, what reaches nobody is done again without asking`() = runTest {
        ask("תגביר")
        assertInstanceOf(Response.NotUnderstood::class.java, ask("בלה בלה"))
        assertInstanceOf(Response.Done::class.java, ask("שוב פעם"))
        assertEquals(List(2) { "volume.adjust up" }, moved)
    }

    @Test
    fun `after what is not an action, again says the answer again`() = runTest {
        ask("תגביר")
        val answer = assertInstanceOf(Response.Done::class.java, ask("מה הסוללה")).say
        assertEquals(answer, assertInstanceOf(Response.Done::class.java, ask("שוב פעם")).say)
        assertEquals(1, moved.count { it.startsWith("volume") })
    }

    @Test
    fun `what was undone, or done long ago, is not done again`() = runTest {
        ask("תגביר")
        ask("בטל")
        engine.undo()
        ask("שוב פעם")
        assertEquals(1, moved.count { it == "volume.adjust up" })
        ask("תגביר")
        ask("שוב פעם", NOW.plusMinutes(20))
        assertEquals(2, moved.count { it == "volume.adjust up" })
    }

    @Test
    fun `a bit more goes the same way, less goes down, and too much goes back`() = runTest {
        ask("תגביר")
        for (words in listOf("עוד קצת", "קצת יותר", "פחות", "עוד", "יותר מדי")) ask(words)
        assertEquals(listOf("up", "up", "up", "down", "down", "up").map { "volume.adjust $it" }, moved)
    }

    @Test
    fun `a level is moved from where it was set`() = runTest {
        ask("עוצמה 50")
        ask("קצת פחות")
        ask("תוריד את הבהירות")
        ask("עוד קצת")
        assertEquals("volume.adjust down", moved[1])
        assertEquals(listOf("brightness.set down", "brightness.set down"), moved.drop(2))
    }

    @Test
    fun `the answer is copied, and stays the answer`() = runTest {
        assertInstanceOf(Response.Failed::class.java, ask("תעתיקו את זה"))
        val answer = assertInstanceOf(Response.Done::class.java, ask("מה הסוללה")).say
        assertEquals("העתקתי את התשובה.", assertInstanceOf(Response.Done::class.java, ask("תעתיקו את זה")).say)
        ask("תעתיקו את זה")
        assertEquals(List(2) { "clipboard.write $answer" }, moved.filter { it.startsWith("clipboard") })
    }
}
