package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.learned.LearningLine
import io.github.efrul.ozersheli.nlu.learned.ToolNet
import io.github.efrul.ozersheli.nlu.learned.ValueNet
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.appendText
import kotlin.io.path.bufferedReader
import kotlin.io.path.createDirectories
import kotlin.io.path.inputStream
import kotlin.io.path.readBytes
import kotlin.io.path.readLines
import kotlin.io.path.writeText

/** `ozer learn`, and `--learned` of `ozer run` and `ozer bench`, on the fixture repository. */
class LearnedLayerTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `learn writes the network and its lines, the same on every run`() {
        val repo = Fixtures.repo(dir)
        val run = runCli(repo, "learn", "-o", "build/learned")
        assertEquals(ExitCode.OK, run.code, run.toString())
        assertTrue(run.out.contains("Learned 2 tools from "), run.out)
        val net = repo.resolve("build/learned/net.bin")
        assertEquals(
            setOf("sample.calc", "sample.note", ToolNet.NONE, "none/coffee"),
            net.inputStream().use(ToolNet::read).tools.toSet(),
        )

        val lines = repo.resolve("build/learned/lines.tsv").bufferedReader().use(LearningLine::readAll)
        // An example, a request written in each of two ways, one that no tool answers, two of people, and those made from
        // the sentences.
        assertTrue(LearningLine("כמה זה שבע כפול שש", "sample.calc") in lines, lines.toString())
        assertTrue(LearningLine("שלא אשכח להתקשר לרופא", "sample.note") in lines, lines.toString())
        assertTrue(LearningLine("יש לי בראש משהו שאסור לשכוח", "sample.note") in lines, lines.toString())
        assertTrue(LearningLine("ספר לי סיפור", ToolNet.NONE) in lines, lines.toString())
        assertTrue(LearningLine("כמה זה עשר ועוד חמש", "sample.calc") in lines, lines.toString())
        assertTrue(LearningLine("תכין לי קפה", "none/coffee") in lines, lines.toString())
        assertTrue(lines.count { it.tool == "sample.note" } > 12, lines.toString())

        assertEquals(ExitCode.OK, runCli(repo, "learn", "-o", "build/again").code)
        assertArrayEquals(net.readBytes(), repo.resolve("build/again/net.bin").readBytes())
        assertTrue(run.out.contains(Regex("Learned where a free text is from \\d+ requests: ")), run.out)
        val values = repo.resolve("build/learned/values.bin").readBytes()
        assertArrayEquals(values, repo.resolve("build/again/values.bin").readBytes())
        val said = ValueNet.read(values.inputStream())
            .locate("sample.note", SlotType.TEXT, "אני חייב לזכור להביא מעיל".split(' '), emptySet(), most = 5)
        assertEquals(3..4, said?.words)
    }

    @Test
    fun `run and bench show what the layer does`() {
        val repo = Fixtures.repo(dir)
        assertEquals(ExitCode.OK, runCli(repo, "learn", "-o", "learned").code)
        val run = runCli(repo, "run", "כמה זה 2 ועוד 3", "--learned", "learned")
        assertEquals(ExitCode.OK, run.code, run.toString())
        assertTrue(run.out.contains(Regex("learned layer: sample\\.\\w+ [01]\\.\\d\\d")), run.out)
        val json = Json.parseToJsonElement(runCli(repo, "run", "כמה זה 2 ועוד 3", "--learned", "learned", "--json").out)
        assertEquals(2, json.jsonObject["guess"]!!.jsonObject["tools"]!!.jsonArray.size)
        val without = Json.parseToJsonElement(runCli(repo, "run", "כמה זה 2 ועוד 3", "--json").out)
        assertTrue("guess" !in without.jsonObject)

        val bench = runCli(repo, "bench", "--learned", "learned")
        assertTrue(bench.out.contains("What the assistant does, without the learned layer → with it:"), bench.out)
        assertTrue(bench.out.contains(Regex("runs the tool +\\d+\\.\\d% → \\d+\\.\\d%")), bench.out)
        assertTrue(
            bench.out.contains(Regex("The whole assistant, as in the app, \\d+ requests:\\n  right +\\d")),
            bench.out,
        )
        assertTrue(bench.out.contains(Regex("  text, \\d+ lines: found \\d+\\.\\d%, wrong ")), bench.out)
    }

    @Test
    fun `bench takes guesses made elsewhere, and writes what is done with them`() {
        val repo = Fixtures.repo(dir)
        assertEquals(ExitCode.OK, runCli(repo, "learn", "-o", "learned", "--lines", "all.tsv").code)
        val lines = repo.resolve("all.tsv").readLines()
        assertTrue("none/coffee\theard\tתכין לי קפה" in lines, lines.toString())
        assertTrue("sample.note\twritten\tשלא אשכח להתקשר לרופא" in lines, lines.toString())

        runCli(repo, "bench", "--rows", "rows.jsonl")
        val texts = repo.resolve("rows.jsonl").readLines()
            .map { Json.parseToJsonElement(it).jsonObject.getValue("text").jsonPrimitive.content }
        val guesses = texts.joinToString("") {
            val text = JsonPrimitive(it).toString()
            """{"text": $text, "tools": {"sample.note": 0.95, "sample.calc": 0.05}, "none": 0.0}""" + "\n"
        }
        val file = repo.resolve("guesses").createDirectories().resolve("mine.jsonl")
        file.writeText(guesses)
        runCli(repo, "bench", "--learned", "learned", "--guesses", "guesses", "--decisions", "does")
        assertTrue(repo.resolve("does/alone.jsonl").readLines().size == texts.size)
        assertTrue(repo.resolve("does/learned.jsonl").readLines().size == texts.size)
        val does = repo.resolve("does/mine.jsonl").readLines().map { Json.parseToJsonElement(it).jsonObject }
        assertEquals(texts, does.map { it.getValue("text").jsonPrimitive.content })
        assertTrue(does.all { it.getValue("does").jsonPrimitive.content in setOf("run", "part", "ask") }, "$does")

        file.writeText("{}\n")
        val broken = runCli(repo, "bench", "--guesses", "guesses", "--decisions", "does")
        assertTrue(broken.err.contains("mine.jsonl:1: cannot be read"), broken.err)
    }

    @Test
    fun `bench adds each skill by itself to a network that never learned it`() {
        val repo = Fixtures.repo(dir)
        assertEquals(ExitCode.OK, runCli(repo, "learn", "-o", "learned").code)
        val added = arrayOf("bench", "--added", "nlu-data/benchmark/added")
        val bench = runCli(repo, *added, "--learned", "learned", "-v")
        assertEquals(ExitCode.OK, bench.code, bench.toString())
        assertTrue(bench.out.contains("(nlu-data/benchmark/added): 2, asked for in 3 requests"), bench.out)
        // Both are asked for in words of their packs, so that also this small network finds them.
        for ((skill, requests) in listOf("coffee.make" to 2, "plants.water" to 1)) {
            val found = Regex("$skill +first guess 100\\.0%, offered 100\\.0% of $requests")
            assertTrue(bench.out.contains(found), bench.out)
        }

        assertEquals(ExitCode.USAGE, runCli(repo, *added).code)
        repo.resolve("nlu-data/benchmark/added/asked.jsonl")
            .appendText("""{"id": "added-4", "text": "תדליק את הדוד", "tool": "boiler.on"}""" + "\n")
        val unknown = runCli(repo, *added, "--learned", "learned")
        assertEquals(ExitCode.FAILURE, unknown.code, unknown.toString())
        assertTrue(unknown.err.contains("no pack here has 'boiler.on'"), unknown.err)
    }

    @Test
    fun `what cannot be read is said with its line`() {
        val repo = Fixtures.repo(dir)
        val tools = repo.resolve("nlu-data/phrasings/tools.jsonl")
        tools.appendText("""{"tool": "sample.gone", "text": "משהו"}""" + "\n")
        val gone = runCli(repo, "learn", "-o", "learned")
        assertEquals(ExitCode.FAILURE, gone.code, gone.toString())
        assertTrue(gone.err.contains("tools.jsonl:5: no installed pack has 'sample.gone'"), gone.err)
        tools.writeText("not a row\n")
        val broken = runCli(repo, "learn", "-o", "learned")
        assertTrue(broken.err.contains("tools.jsonl:1: cannot be read"), broken.err)
        tools.writeText("")
        repo.resolve("nlu-data/phrasings/massive-values.tsv").writeText("4\n")
        val values = runCli(repo, "learn", "-o", "learned")
        assertTrue(values.err.contains("massive-values.tsv:1: cannot be read"), values.err)

        assertEquals(ExitCode.USAGE, runCli(repo, "learn").code)
        val missing = runCli(repo, "run", "כמה זה 2 ועוד 3", "--learned", "nowhere")
        assertEquals(ExitCode.FAILURE, missing.code, missing.toString())
        assertTrue(missing.err.contains("Run ozer learn"), missing.err)
    }
}
