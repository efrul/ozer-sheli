package io.github.efrul.ozersheli.nlu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

/** The name of a tool as a request (docs/nlu/stage1-rules.md §2.8). */
class ToolNamesTest {
    private val context = RecognitionContext(LocalDateTime.of(2026, 12, 16, 14, 0))
    private val recognizer = RuleRecognizer(
        listOf(
            IntentSpec(
                "navigate.to",
                sentences = listOf("ניווט ל{destination}"),
                slots = mapOf("destination" to SlotSpec(SlotType.PLACE, required = true)),
                names = listOf("ניווט ליעד"),
            ),
            IntentSpec(
                "bus.line_at",
                sentences = listOf("קו {line} ב{stop}"),
                slots = mapOf(
                    "line" to SlotSpec(SlotType.INTEGER, required = true),
                    "stop" to SlotSpec(SlotType.PLACE, required = true),
                ),
                names = listOf("קו בתחנה לפי שם"),
            ),
            IntentSpec(
                "notes.create",
                sentences = listOf("תרשום {text}"),
                slots = mapOf("text" to SlotSpec(SlotType.TEXT, required = true)),
                names = listOf("פתק חדש"),
            ),
            IntentSpec("help", sentences = listOf("עזרה"), names = listOf("מה אפשר לבקש")),
            IntentSpec("help.more", sentences = listOf("עוד עזרה"), names = listOf("עזרה")),
            IntentSpec("at.sunset", IntentKind.TRIGGER, sentences = listOf("בשקיעה"), names = listOf("שעה ביום")),
        ),
        Lexicon(),
    )

    private fun read(text: String) = recognizer.recognize(text, context).firstOrNull()

    @Test
    fun `a name is the tool, with its values missing`() {
        val trip = read("ניווט ליעד")!!
        assertEquals("navigate.to", trip.toolId)
        assertEquals(listOf("destination"), trip.missing)
        assertTrue(trip.params.isEmpty())
        // A place is still one.
        assertEquals("אילת", (read("ניווט לאילת")!!.params.getValue("destination") as SlotValue.Entity).query)
    }

    @Test
    fun `values after a colon go to the slots by their order`() {
        val line = read("קו בתחנה לפי שם: 71, 1202")!!
        assertEquals("bus.line_at", line.toolId)
        assertEquals(71.0, (line.params.getValue("line") as SlotValue.Number).value)
        assertEquals("1202", (line.params.getValue("stop") as SlotValue.Entity).query)
        assertEquals(emptyList<String>(), line.missing)
        assertEquals(listOf("line"), read("קו בתחנה לפי שם: הדקל")!!.missing)
        assertEquals("חלב, ביצים", (read("פתק חדש: חלב, ביצים")!!.params.getValue("text") as SlotValue.Text).value)
    }

    @Test
    fun `a sentence of a tool wins over a name, and a trigger has none`() {
        assertEquals("help", read("עזרה")!!.toolId)
        assertEquals("help", read("מה אפשר לבקש")!!.toolId)
        assertTrue(recognizer.recognize("שעה ביום", context).isEmpty())
    }
}
