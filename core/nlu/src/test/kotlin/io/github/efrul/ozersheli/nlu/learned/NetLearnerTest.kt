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
        assertEquals("cebed9f5", CRC32().apply { update(bytes(net)) }.value.toString(16))
    }

    @Test
    fun `a tool is not less likely because fewer lines were found for it`() {
        fun lines(tool: String, count: Int, heard: Boolean) = List(count) { LearningLine("בקשה $it", tool, heard) }
        val written = lines("torch.set", 10, false) + lines("music.play", 40, false) + lines("web.search", 160, false)
        val tools = listOf("music.play", ToolNet.NONE, "none/coffee", "torch.set", "web.search")
        val less = StrictMath.log(2.0).toFloat()
        // Ten lines count as forty, and the requests that nothing answers are not raised.
        val nothing = lines(ToolNet.NONE, 40, false) + lines("none/coffee", 40, false)
        assertArrayEquals(floatArrayOf(less, 0f, 0f, less, 0f), (written + nothing).raises(tools), SAME)
        // People were heard asking for music and for a search: the torch gets more, or their requests take its own.
        val people = lines("music.play", 120, true) + lines("web.search", 480, true)
        assertArrayEquals(
            floatArrayOf(less, 0f, 0f, StrictMath.log(4.0).toFloat() + 1, 0f),
            (written + nothing + people).raises(tools),
            SAME,
        )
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
    fun `a new tool starts from what the network knows of its topic`() {
        val coffee = listOf("בא לי הפוך", "אפשר אספרסו כפול", "קפוצ'ינו גדול בבקשה", "מתחשק לי נס עם חלב", "אין קפה?")
            .map { LearningLine(it, "none/coffee") }
        val net = NetLearner().learn(lines + coffee)
        val before = LearnedTools(net).guess("מתחשק לי הפוך גדול")
        assertTrue(before.none > 0.9, before.toString())
        assertTrue(before.tools.none { "coffee" in it.toolId }, before.toString())

        // Its pack does not have these words. The lines are also of the time that no tool answered these requests.
        fun learn(vararg requests: String) =
            AddedLearner().learn(net, lines + coffee, requests.map { LearningLine(it, "my.tool") })
        val added = learn("תכין לי אספרסו", "קפוצ'ינו עם חלב")
        val after = LearnedTools(net, added).guess("מתחשק לי הפוך גדול")
        assertEquals("my.tool", after.tools.first().toolId)
        assertTrue(after.tools.first().probability > 0.9, after.toString())
        val read = AddedTools.read(ByteArrayInputStream(bytes(added)))
        assertEquals(after, LearnedTools(net, read).guess("מתחשק לי הפוך גדול"))

        // A tool of something else leaves the topic as it was.
        val other = LearnedTools(net, learn("להשקות את העציצים", "מים לצמחים בסלון"))
        assertTrue(other.guess("מתחשק לי הפוך גדול").none > 0.9)
    }

    @Test
    fun `a new tool takes over all the topics that its requests are of`() {
        val on = listOf("תדליק את השקע", "להפעיל את השקע בסלון", "שקע המטבח, להדליק", "שהשקע של הדוד יעבוד")
            .map { LearningLine(it, "none/plug_on") }
        val off = listOf("תכבה את השקע", "לנתק את השקע בסלון", "שקע המטבח, לכבות", "שהשקע של הדוד יפסיק לעבוד")
            .map { LearningLine(it, "none/plug_off") }
        val net = NetLearner().learn(lines + on + off)
        val requests = listOf("תדליק את השקע", "תכבה את השקע", "להדליק את השקע", "לכבות את השקע")
        val added = AddedLearner().learn(net, lines + on + off, requests.map { LearningLine(it, "plug.set") })
        assertEquals(listOf(listOf("none/plug_off", "none/plug_on")), added.topics)
        val learned = LearnedTools(net, added)
        val read = LearnedTools(net, AddedTools.read(ByteArrayInputStream(bytes(added))))
        for (request in listOf("שהשקע של הדוד יעבוד", "לנתק את השקע בסלון")) {
            assertEquals("plug.set", learned.first(request))
            assertEquals(learned.guess(request), read.guess(request))
        }
    }

    @Test
    fun `a phone gets a few lines of every tool, from all that it has`() {
        fun lines(tool: String, count: Int) = List(count) { LearningLine("בקשה $it", tool) }
        val nothing = lines(ToolNet.NONE, 400) + lines("none/coffee", 600)
        val few = (lines("music.play", 1000) + nothing + lines("torch.set", 7)).few()
        val counts = few.groupingBy { it.tool }.eachCount()
        assertEquals(mapOf("music.play" to 40, ToolNet.NONE to 160, "none/coffee" to 240, "torch.set" to 7), counts)
        val music = few.filter { it.tool == "music.play" }.map { it.text.removePrefix("בקשה ").toInt() }
        assertEquals(List(40) { it * 25 + 24 }, music)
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
        const val SAME = 1e-5f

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
