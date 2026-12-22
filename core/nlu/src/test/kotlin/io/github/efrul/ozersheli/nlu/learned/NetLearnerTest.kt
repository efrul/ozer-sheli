package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.Fixtures
import io.github.efrul.ozersheli.nlu.IntentKind
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.CRC32

/** The network of the app, and the tools that are learned next to it (docs/nlu/learned-layer.md §3). */
class NetLearnerTest {
    private fun bytes(net: ToolNet) = ByteArrayOutputStream().also(net::write).toByteArray()

    private fun bytes(added: AddedTools) = ByteArrayOutputStream().also(added::write).toByteArray()

    private fun LearnedTools.first(request: String) = guess(request).tools.first().toolId

    @Test
    fun `it knows requests that it did not see`() {
        val learned = LearnedTools(net)
        assertEquals("alarm.set", learned.first("אפשר להעיר אותי מחר בשש"))
        assertEquals("phone.call", learned.first("אני רוצה להתקשר לסבתא"))
        assertEquals("battery.status", learned.first("הסוללה, כמה נשאר?"))
        assertEquals("web.search", learned.first("מתכון לעוגה, תחפשו ברשת"))
    }

    @Test
    fun `the same lines give the same network on every computer`() {
        assertArrayEquals(bytes(net), bytes(NetLearner().learn(lines)))
        // A change here is a change of what the app learns: measure it (docs/nlu/learned-layer.md §6) before you accept it.
        assertEquals("1a8617f7", CRC32().apply { update(bytes(net)) }.value.toString(16))
    }

    @Test
    fun `it is read as it was written`() {
        val read = ToolNet.read(ByteArrayInputStream(bytes(net)))
        assertEquals(net.tools, read.tools)
        assertArrayEquals(bytes(net), bytes(read))
        assertEquals(LearnedTools(net).guess("טיימר לחמש דקות"), LearnedTools(read).guess("טיימר לחמש דקות"))
    }

    @Test
    fun `what is not a network of this version is refused`() {
        val bytes = bytes(net)
        assertThrows(IOException::class.java) { ToolNet.read(ByteArrayInputStream(ByteArray(0))) }
        assertThrows(IOException::class.java) { ToolNet.read(ByteArrayInputStream(bytes.copyOf(bytes.size - 1))) }
        assertThrows(IOException::class.java) {
            ToolNet.read(ByteArrayInputStream(bytes.copyOf().also { it[3]++ }))
        }
        assertThrows(IOException::class.java) { AddedTools.read(ByteArrayInputStream(bytes)) }
    }

    @Test
    fun `a tool is learned next to the network, and takes nothing of the others`() {
        val added = AddedLearner().learn(net, lines, plants)
        assertEquals(listOf("plants.water"), added.tools)
        val learned = LearnedTools(net, added)
        assertEquals("plants.water", learned.first("צריך להשקות היום את הבזיליקום"))
        assertEquals("plants.water", learned.first("לתת מים לעציצים"))
        assertEquals("alarm.set", learned.first("אפשר להעיר אותי מחר בשש"))
        assertEquals("phone.call", learned.first("אני רוצה להתקשר לסבתא"))
        val read = AddedTools.read(ByteArrayInputStream(bytes(added)))
        assertEquals(learned.guess("השקיה"), LearnedTools(net, read).guess("השקיה"))
        assertArrayEquals(bytes(added), bytes(AddedLearner().learn(net, lines, plants)))
    }

    @Test
    fun `the learning of a tool can be stopped, and only of a tool that is new`() {
        var steps = 0
        assertThrows(IllegalStateException::class.java) {
            AddedLearner { check(++steps < 3) }.learn(net, lines, plants)
        }
        assertEquals(3, steps)
        assertThrows(IllegalArgumentException::class.java) { AddedLearner().learn(net, lines, lines.take(1)) }
        assertThrows(IllegalArgumentException::class.java) { AddedLearner().learn(net, lines, emptyList()) }
    }

    private companion object {
        /** The fixture tools, learned from requests that are made from their sentences. */
        val lines: List<LearningLine> = Fixtures.intents
            .filter { it.kind == IntentKind.ACTION || it.kind == IntentKind.QUERY }
            .flatMap { tool ->
                SampleRequests(tool, Fixtures.global, emptyMap()).take(80).map { LearningLine(it, tool.toolId) }
            } +
            listOf("מה שלומך", "אני עייפה", "סתם ככה", "ספרו לי משהו", "איזה כיף").map {
                LearningLine(it, ToolNet.NONE)
            }

        val net: ToolNet by lazy { NetLearner().learn(lines) }

        val plants = listOf(
            "להשקות את העציצים",
            "תשקו את הצמחים",
            "השקיה",
            "מים לצמחים בסלון",
            "צריך להשקות את הפיקוס",
            "השקיתי היום את העציץ",
        ).map { LearningLine(it, "plants.water") }
    }
}
