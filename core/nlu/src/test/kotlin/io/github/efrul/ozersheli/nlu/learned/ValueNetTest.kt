package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.ValueSpan
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Where the free text of a request is, learned from requests of two tools that are written here. */
class ValueNetTest {
    private val things = listOf("לקנות חלב", "לשלם חשבון", "להתקשר לרופא", "להוציא את הכלב", "לבשל ארוחה גדולה", "לנוח")
    private val people = listOf("אמא", "דני", "סבתא", "יוסי כהן", "רחל", "המורה של נועה")

    private val lines = things.flatMap { thing ->
        listOf("אסור לי לשכוח $thing", "שלא אשכח $thing בבקשה", "תזכיר לי $thing", "חשוב $thing מחר").map {
            ValueLine(it, "remind", SlotType.TEXT, thing)
        }
    } + people.flatMap { person ->
        listOf("תתקשר ל$person", "צריך לדבר עם $person", "חייבת להתקשר ל$person עכשיו").map {
            ValueLine(it, "call", SlotType.CONTACT, person)
        }
    } + listOf("תזכיר לי", "אסור לי לשכוח", "תזכיר לי משהו").map { ValueLine(it, "remind", SlotType.TEXT, null) }

    private val net = ValueLearner().learn(lines)

    private fun ValueNet.find(
        text: String,
        tool: String = "remind",
        type: SlotType = SlotType.TEXT,
        taken: Set<Int> = emptySet(),
        most: Int = 10,
    ) = locate(tool, type, text.split(' '), taken, most)

    @Test
    fun `finds a value that it never saw, by the words around it`() {
        assertEquals(ValueSpan(3..4, afterLetter = false), net.find("אסור לי לשכוח לכבס חולצות"))
        assertEquals(ValueSpan(1..1, afterLetter = true), net.find("תתקשר לשרה", "call", SlotType.CONTACT))
        assertEquals(ValueSpan(3..3, afterLetter = false), net.find("צריך לדבר עם שרה", "call", SlotType.CONTACT))
    }

    @Test
    fun `a request may say no value`() {
        assertNull(net.find("תזכיר לי"))
        assertNull(net.find(""))
        assertNull(net.find("תזכיר לי לנוח", type = SlotType.TIME))
    }

    @Test
    fun `other values are no part of it, and it is not too long`() {
        assertEquals(2..3, net.find("תזכיר לי לקנות חלב")?.words)
        assertEquals(2..2, net.find("תזכיר לי לקנות חלב", taken = setOf(3))?.words)
        assertEquals(1, net.find("תזכיר לי לקנות חלב", most = 1)?.words?.count() ?: 1)
    }

    @Test
    fun `a tool that was not learned is read by what is alike in all of them`() {
        assertEquals(3..4, net.find("אסור לי לשכוח לקנות חלב", tool = "added")?.words)
    }

    @Test
    fun `the same lines give the same file, which is read back`() {
        fun bytes(net: ValueNet) = ByteArrayOutputStream().also(net::write).toByteArray()
        val file = bytes(net)
        assertArrayEquals(file, bytes(ValueLearner().learn(lines)))
        val read = ValueNet.read(file.inputStream())
        assertEquals(net.find("אסור לי לשכוח לכבס חולצות"), read.find("אסור לי לשכוח לכבס חולצות"))
        assertThrows(IOException::class.java) { ValueNet.read(byteArrayOf(1, 2, 3, 4, 5).inputStream()) }
    }

    @Test
    fun `a line whose value is not in it teaches nothing`() {
        val wrong = ValueLine("תזכיר לי לקנות חלב", "remind", SlotType.TEXT, "גבינה")
        assertNull(ValueLearner().learn(listOf(wrong)).find("תזכיר לי לקנות חלב"))
    }

    @Test
    fun `of the slots of a tool, one of each type is looked for, if it must be there`() {
        val text = SlotSpec(SlotType.TEXT, required = true)
        val place = SlotSpec(SlotType.PLACE, required = true)
        assertEquals(
            mapOf(SlotType.TEXT to "text"),
            ValueLine.slots(
                mapOf(
                    "text" to text,
                    "from" to place,
                    "to" to place,
                ),
            ),
        )
        val time = SlotSpec(SlotType.TIME, required = true)
        assertEquals(
            emptyMap<SlotType, String>(),
            ValueLine.slots(mapOf("a" to text.copy(required = false), "b" to time)),
        )
    }
}
