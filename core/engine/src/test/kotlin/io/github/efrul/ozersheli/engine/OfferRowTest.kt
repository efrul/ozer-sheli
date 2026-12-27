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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path

/**
 * An answer that ends with a question about what it said (pack-format.md §5.11): "לחייג לאחת מהן?" after the last calls, as
 * the owner asked. The pack of the calls itself, over a call log and contacts in memory.
 */
class OfferRowTest {
    /** Who called, the newest first; null is a withheld number, which nobody can call back. */
    private var log: List<String?> = listOf("נועם לוי", "רונית", null, "נועם כהן")

    private val dialed =
        FakeBuiltin("phone.dial") { args -> BuiltinResult(data = mapOf("text" to "אל ${args["name"]}.")) }

    private val finder = FakeBuiltin("contacts.find") { args ->
        val name = args["query"] as String
        BuiltinResult(data = mapOf("found" to true, "ambiguous" to false, "name" to name, "phone" to "1", "text" to ""))
    }

    /** As the app answers: a row for each call, and what to ask when there is someone to call. */
    private val calls = FakeBuiltin("calllog.last") { args ->
        val many = args["many"].toString() == "true"
        val names = if (many) log else log.take(1)
        val whom = names.filterNotNull().distinct()
        val rows = names.map {
            mapOf(
                "name" to (it ?: "מספר חסוי"),
                "detail" to "היום",
                "callTo" to it?.let { n -> "ל$n" },
            )
        }
        BuiltinResult(
            data = mapOf(
                "text" to "השיחות האחרונות:\n${names.joinToString(", ") { it ?: "מספר חסוי" }}.",
                "callTo" to names.first()?.let { "ל$it" },
                "rows" to if (many) rows else emptyList(),
                "ask" to if (whom.size > 1) "לחייג לאחת מהן?" else whom.singleOrNull()?.let { "להתקשר ל$it?" },
            ),
        )
    }

    private fun call(name: String) =
        listOf(interpretation("phone.call", "contact" to SlotValue.Entity(SlotType.CONTACT, name)))

    private val engine = DefaultAssistantEngine(
        TableRecognizer(
            mapOf(
                "מה השיחות האחרונות" to listOf(interpretation("calls.last", "many" to SlotValue.Enum("true", ""))),
                "מה השיחה האחרונה" to listOf(interpretation("calls.last")),
                "להתקשר לנועם לוי" to call("נועם לוי"),
                "להתקשר לנועם כהן" to call("נועם כהן"),
                "להתקשר לרונית" to call("רונית"),
                "תתקשר לשנייה" to call("שנייה"),
                "תתקשר לאבא" to call("אבא"),
            ),
        ),
        SkillRegistry.build(
            listOf(
                InstalledPack(PackLoader.load(Path.of("../../skills/core.calls")).pack!!),
                InstalledPack(EngineFixtures.pack),
            ),
            builtins = EngineFixtures.specs,
        ),
        listOf(calls, finder, dialed),
        RecordingLauncher(),
    )

    private suspend fun say(text: String) =
        assertInstanceOf(Response.Done::class.java, engine.handle(Request(text, now = NOW)), text)

    private fun called() = dialed.calls.map { it["name"] }.also { dialed.calls.clear() }

    private suspend fun ask(): Response.Done = say("מה השיחות האחרונות").also {
        assertEquals("לחייג לאחת מהן?", it.ask)
        assertTrue(it.say.endsWith("\nלחייג לאחת מהן?"), it.say)
        assertTrue(it.asksWhich)
    }

    @Test
    fun `one of the calls is called by its place, by its name, or by a whole request`() = runTest {
        val picks = mapOf(
            "הראשונה" to "נועם לוי",
            "לראשונה" to "נועם לוי",
            "לוי" to "נועם לוי",
            "לרונית" to "רונית",
            "השנייה" to "רונית",
            "תתקשר לשנייה" to "רונית",
            "לרביעית" to "נועם כהן",
        )
        for ((said, name) in picks) {
            ask()
            assertEquals("אל $name.", say(said).say, said)
            assertEquals(listOf(name), called(), said)
        }
        // A name that is not there is another request.
        ask()
        say("תתקשר לאבא")
        assertEquals(listOf("אבא"), called())
    }

    @Test
    fun `yes to several asks which, and no calls nobody`() = runTest {
        ask()
        val which = say("כן")
        assertTrue(which.asksWhich, which.say)
        assertEquals(4, which.rows.size)
        assertEquals(emptyList<Any?>(), called())
        say("השנייה")
        assertEquals(listOf("רונית"), called())

        for (no in listOf("לא", "לא, תודה", "אף אחת", "לא עכשיו")) {
            ask()
            assertEquals("בסדר.", say(no).say, no)
            // It is not open any more.
            assertFalse(engine.handle(Request("השנייה", now = NOW)) is Response.Done, no)
        }
        assertEquals(emptyList<Any?>(), called())
    }

    @Test
    fun `yes to the only one calls, also when it is under the answer and not in a row`() = runTest {
        log = listOf("רונית", null)
        assertEquals("להתקשר לרונית?", say("מה השיחות האחרונות").ask)
        say("כן")
        assertEquals(listOf("רונית"), called())

        val last = say("מה השיחה האחרונה")
        assertEquals("להתקשר לרונית?" to 0, last.ask to last.rows.size)
        say("כן בבקשה")
        assertEquals(listOf("רונית"), called())
    }

    @Test
    fun `nothing is asked when there is nobody to call`() = runTest {
        log = listOf(null, null)
        for (request in listOf("מה השיחות האחרונות", "מה השיחה האחרונה")) {
            val answer = say(request)
            assertEquals(null, answer.ask, request)
            assertFalse(answer.asksWhich, request)
            assertFalse("?" in answer.say, answer.say)
        }
    }
}
