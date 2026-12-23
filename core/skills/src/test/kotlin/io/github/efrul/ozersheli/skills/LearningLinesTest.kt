package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.learned.LearningLine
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
    ) = Tool(
        id = id,
        kind = kind,
        name = LocalizedText("א"),
        params = mapOf("text" to ParamSpec(ParamType.TEXT)),
        run = RunSpec(builtin = "test.echo"),
        sentences = Sentences(sentences),
        examples = examples,
        phrasings = phrasings,
    )

    private val registry = SkillRegistry.build(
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
}
