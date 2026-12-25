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
 * "לאיזה נועם?" is asked with a row for each contact (docs/design/screens.md §18), and is answered by words as well as
 * by a tap ([Response.Done.asksWhich]): the pack of the calls itself, over contacts in memory.
 */
class WhichRowTest {
    /** Each contact's name, and where its number is. */
    private val contacts = listOf("נועם לוי" to "נייד", "נועם כהן" to "נייד", "נועם כהן" to "בית")

    private val dialed = FakeBuiltin("phone.dial") { args ->
        BuiltinResult(data = mapOf("text" to "מתקשרים אל ${args["name"]} ${args["number"]}."))
    }
    private val undone = mutableListOf<String>()
    private val notes = FakeBuiltin("notes.create") { args -> BuiltinResult(undo = { undone += "${args["text"]}" }) }

    /** As the app finds them: by a part of the name, and with the number when two have the same one. */
    private val finder = FakeBuiltin("contacts.find") { args ->
        val query = args["query"] as String
        val found = contacts.filter { (name, kind) -> query in "$name $kind" }
        val items = found.map { (name, kind) ->
            val same = found.count { it.first == name } > 1
            mapOf("name" to name, "detail" to kind, "request" to "להתקשר ל$name" + if (same) " $kind" else "")
        }
        BuiltinResult(
            data = mapOf(
                "found" to found.isNotEmpty(),
                "ambiguous" to (found.size > 1),
                "name" to found.firstOrNull()?.first,
                "phone" to found.firstOrNull()?.second,
                "items" to items,
                "text" to "לאיזה $query? ${found.joinToString(" או ") { it.first }}?",
            ),
        )
    }

    private fun call(name: String) =
        listOf(interpretation("phone.call", "contact" to SlotValue.Entity(SlotType.CONTACT, name)))

    private val engine = DefaultAssistantEngine(
        TableRecognizer(
            mapOf(
                "תתקשר לנועם" to call("נועם"),
                "להתקשר לנועם לוי" to call("נועם לוי"),
                "להתקשר לנועם כהן בית" to call("נועם כהן בית"),
                "תרשום לקנות חלב" to listOf(interpretation("notes.create", "text" to SlotValue.Text("לקנות חלב"))),
            ),
        ),
        SkillRegistry.build(
            listOf(
                InstalledPack(PackLoader.load(Path.of("../../skills/core.calls")).pack!!),
                InstalledPack(EngineFixtures.pack),
            ),
            builtins = EngineFixtures.specs,
        ),
        listOf(finder, dialed, notes),
        RecordingLauncher(),
    )

    private suspend fun say(text: String, vararg alternatives: String, later: Long = 0) =
        engine.handle(Request(text, alternatives = alternatives.toList(), now = NOW.plusSeconds(later)))

    private fun done(response: Response) = assertInstanceOf(Response.Done::class.java, response)

    private suspend fun ask() {
        val asked = done(say("תתקשר לנועם"))
        assertTrue(asked.asksWhich, asked.toString())
        assertEquals(contacts.map { it.first }, asked.rows.map { it.title })
        assertTrue(dialed.calls.isEmpty())
    }

    @Test
    fun `a name, words that only one row has, or its place pick it`() = runTest {
        for (said in listOf("נועם לוי", "לוי", "ללוי", "אל נועם לוי", "הראשון")) {
            ask()
            val answer = done(say(said))
            assertEquals("מתקשרים אל נועם לוי נייד.", answer.say, said)
            assertFalse(answer.asksWhich)
            dialed.calls.clear()
        }
        for (said in listOf("כהן בבית", "בבית", "השלישי")) {
            ask()
            assertEquals("מתקשרים אל נועם כהן בית.", done(say(said)).say, said)
            dialed.calls.clear()
        }
    }

    @Test
    fun `another way that it was heard picks too`() = runTest {
        ask()
        assertEquals("מתקשרים אל נועם לוי נייד.", done(say("לו היא", "לוי")).say)
    }

    @Test
    fun `words that fit two rows, and a question of long ago, pick none`() = runTest {
        ask()
        assertInstanceOf(Response.NotUnderstood::class.java, say("כהן"))
        ask()
        assertInstanceOf(Response.NotUnderstood::class.java, say("לוי", later = 3600))
        assertTrue(dialed.calls.isEmpty())
    }

    @Test
    fun `another request is one, and cancelling only closes the question`() = runTest {
        done(say("תרשום לקנות חלב"))
        ask()
        assertEquals("בסדר, ביטלתי.", done(say("בטל")).say)
        assertTrue(undone.isEmpty(), "what was done before the question stays: $undone")
        assertInstanceOf(Response.NotUnderstood::class.java, say("לוי"))
        ask()
        done(say("תרשום לקנות חלב"))
        assertEquals(2, notes.calls.size)
        assertInstanceOf(Response.NotUnderstood::class.java, say("לוי"))
    }
}
