package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.Fixtures
import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The requests that are made from the sentences of a tool (docs/nlu/learned-layer.md §3). */
class SampleRequestsTest {
    private val none = emptyMap<String, List<String>>()

    private fun take(sentence: String, count: Int, slots: Map<String, SlotSpec> = emptyMap(), lexicon: Lexicon) =
        SampleRequests(IntentSpec("test.tool", sentences = listOf(sentence), slots = slots), lexicon, none).take(count)

    @Test
    fun `the rules read them as the tool they were made from`() {
        val tools = Fixtures.intents.filter { it.kind == IntentKind.ACTION || it.kind == IntentKind.QUERY }
        val misread = tools.flatMap { tool ->
            SampleRequests(tool, Fixtures.global, none).take(30).filter { request ->
                Fixtures.recognizer.recognize(request, Fixtures.context).none { it.toolId == tool.toolId }
            }.map { "${tool.toolId}: $it" }
        }
        // "תזכירו לי לקנות לחם מחר" and the like: a few are said in a way that another tool takes.
        assertTrue(misread.size <= tools.size * 30 / 20, misread.joinToString("\n"))
    }

    @Test
    fun `they are not alike, and the same each time`() {
        val tool = Fixtures.intents.first { it.toolId == "reminders.create" }
        val requests = SampleRequests(tool, Fixtures.global, none).take(50)
        assertEquals(50, requests.distinct().size)
        assertEquals(requests, SampleRequests(tool, Fixtures.global, none).take(50))
    }

    @Test
    fun `every way to say it is made, and no more`() {
        val lexicon = Lexicon(rules = mapOf("thing" to "פנס|אור"))
        assertEquals(
            setOf("הדלק פנס", "הדלק אור", "הדלק פנס עכשיו", "הדלק אור עכשיו"),
            take("הדלק <thing> [עכשיו]", 100, lexicon = lexicon).toSet(),
        )
    }

    @Test
    fun `parts that are written together stay together`() {
        val slots = mapOf("who" to SlotSpec(SlotType.CONTACT), "what" to SlotSpec(SlotType.TEXT))
        val tool = IntentSpec("test.tool", sentences = listOf("כתוב ל {who} [ש]{what}"), slots = slots)
        val said = mapOf("who" to listOf("דנה"), "what" to listOf("אני בדרך"))
        val requests = SampleRequests(tool, Lexicon(), said).take(100)
        assertTrue("כתוב לדנה שאני בדרך" in requests, requests.toString())
        assertTrue("כתוב לדנה אני בדרך" in requests, requests.toString())
        assertTrue(requests.all { it.startsWith("כתוב ל") && !it.startsWith("כתוב ל ") }, requests.toString())
    }

    @Test
    fun `a text that starts with a given word says one of the examples that do, or the word alone`() {
        val lexicon = Lexicon(rules = mapOf("meeting" to "פגישה|ישיבה"))
        val slots = mapOf("title" to SlotSpec(SlotType.TEXT))
        val tool = IntentSpec("test.tool", sentences = listOf("קבע {title:meeting} מחר"), slots = slots)
        val said = mapOf("title" to listOf("פגישה עם דני", "יום הולדת"))
        assertEquals(
            setOf("קבע פגישה עם דני מחר", "קבע ישיבה מחר"),
            SampleRequests(tool, lexicon, said).take(100).toSet(),
        )
    }

    @Test
    fun `values come from the examples of the tool, and from the lists of its pack`() {
        val slots = mapOf("what" to SlotSpec(SlotType.TEXT), "mode" to SlotSpec(SlotType.ENUM, list = "modes"))
        val pack = Fixtures.devicePack.copy(lists = mapOf("modes" to Fixtures.devicePack.lists.getValue("places")))
        val tool = IntentSpec("test.tool", sentences = listOf("{what} {mode}"), slots = slots, lexicon = pack)
        val requests = SampleRequests(tool, Lexicon(), mapOf("what" to listOf("כלניות"))).take(60)
        assertTrue(requests.count { it.startsWith("כלניות ") } > 3, requests.toString())
        val modes = pack.lists.getValue("modes").flatMap { it.synonyms }
        assertTrue(requests.all { request -> modes.any { request.endsWith(" $it") } }, requests.toString())
    }

    @Test
    fun `a sentence that cannot be read is left out, and a rule that refers to itself ends`() {
        val circle = Lexicon(rules = mapOf("a" to "עוד <a>"))
        assertEquals(emptyList<String>(), take("הדלק (פנס", 10, lexicon = Lexicon()))
        assertEquals(1, take("<a>", 10, lexicon = circle).size)
        assertEquals(
            emptyList<String>(),
            SampleRequests(IntentSpec("t", sentences = emptyList()), circle, none).take(5),
        )
    }
}
