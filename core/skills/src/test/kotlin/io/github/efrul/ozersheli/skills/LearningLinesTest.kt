package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.learned.LearningLine
import io.github.efrul.ozersheli.nlu.learned.ValueLine
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LearningLinesTest {
    private fun tool(
        id: String,
        kind: ToolKind,
        sentences: List<String>,
        examples: List<Example> = emptyList(),
        phrasings: List<String> = emptyList(),
        text: ParamSpec = ParamSpec(ParamType.TEXT),
    ) = Tool(
        id = id,
        kind = kind,
        name = LocalizedText("א"),
        params = mapOf("text" to text),
        run = RunSpec(builtin = "test.echo"),
        sentences = Sentences(sentences),
        examples = examples,
        phrasings = phrasings,
    )

    private val registry = registryOf(ParamSpec(ParamType.TEXT))

    private fun registryOf(text: ParamSpec) = SkillRegistry.build(
        listOf(
            InstalledPack(
                Pack(
                    id = "test.learn",
                    version = "1.0.0",
                    engine = ">=0.1.0",
                    name = LocalizedText("א"),
                    category = "tools",
                    tools = listOf(
                        tool(
                            "learn.write",
                            ToolKind.ACTION,
                            listOf("(תכתוב|תכתבי|תרשום) [לי] {text}"),
                            listOf(Example("תכתוב גלידה", mapOf("text" to JsonPrimitive("גלידה")))),
                            listOf("שלא אשכח גלידה"),
                            text,
                        ),
                        tool("learn.count", ToolKind.QUERY, listOf("כמה כתבתי")),
                        tool("learn.when", ToolKind.TRIGGER, listOf("כשכתבתי {text}")),
                    ),
                ),
            ),
        ),
        TestEnv.categories,
        builtins = TestEnv.builtins,
    )

    @Test
    fun `a tool gives its examples, its phrasings and requests made from its sentences`() {
        val lines = registry.learningLines()
        assertEquals(
            listOf(LearningLine("תכתוב גלידה", "learn.write"), LearningLine("שלא אשכח גלידה", "learn.write")),
            lines.take(2),
        )
        // What an example says stands in the sentences too, and a tool that no request asks for gives nothing.
        val made = lines.drop(2).filter { it.tool == "learn.write" }.map { it.text }
        assertTrue(made.any { it.startsWith("תרשום") && it.endsWith("גלידה") }, made.toString())
        assertEquals(made.distinct(), made)
        assertEquals(listOf("כמה כתבתי"), lines.filter { it.tool == "learn.count" }.map { it.text })
        assertFalse(lines.any { it.tool == "learn.when" }, lines.toString())
    }

    @Test
    fun `the number of made requests and the tools are chosen`() {
        assertEquals(1 + 1 + 3, registry.learningLines(made = 3) { it.id == "learn.write" }.size)
        assertTrue(registry.learningLines(MADE_REQUESTS_ADDED).size > registry.learningLines().size)
        assertEquals(setOf("learn.count"), registry.learningLines { it.id == "learn.count" }.map { it.tool }.toSet())
    }

    @Test
    fun `an example that says its params shows where the free text is`() {
        val slots = mapOf("title" to SlotSpec(SlotType.TEXT, required = true), "from" to PLACE, "to" to PLACE)
        fun lines(vararg said: Pair<String, String?>) = valueLines("קונצרט בחיפה", "events.add", slots, said.toMap())
        val line = ValueLine("קונצרט בחיפה", "events.add", SlotType.TEXT, "קונצרט")
        // Of two places nothing says which is which, and a request may say none.
        assertEquals(listOf(line), lines("title" to "קונצרט", "to" to "חיפה"))
        assertEquals(listOf(line.copy(value = null)), lines("to" to "חיפה"))
        assertEquals(emptyList<ValueLine>(), lines("title" to null), "a value that is no text")
        val note = SlotSpec(SlotType.TEXT, required = false)
        val two =
            valueLines(
                "קונצרט בחיפה",
                "a",
                mapOf("title" to slots.getValue("title"), "note" to note),
                mapOf("note" to "א"),
            )
        assertEquals(emptyList<ValueLine>(), two, "the text is of another param")
    }

    @Test
    fun `the examples of the packs are learned from`() {
        val required = registryOf(ParamSpec(ParamType.TEXT, required = true))
        assertEquals(
            listOf(ValueLine("תכתוב גלידה", "learn.write", SlotType.TEXT, "גלידה")),
            required.valueLines(),
        )
        assertEquals(emptyList<ValueLine>(), registry.valueLines(), "a text that may be left out")
    }

    private companion object {
        val PLACE = SlotSpec(SlotType.PLACE, required = true)
    }
}
