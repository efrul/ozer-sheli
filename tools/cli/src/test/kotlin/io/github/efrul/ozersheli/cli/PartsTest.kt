package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.VerbForms
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.io.path.writeText

class PartsTest {
    @TempDir
    lateinit var dir: Path

    private val spec = OptionSpec(
        flags = setOf("json"),
        values = setOf("now", "out-dir"),
        repeated = setOf("alt"),
        aliases = mapOf("-o" to "out-dir"),
    )

    @Test
    fun `arguments with flags, values, repeated options, aliases and a double dash`() {
        val args = Arguments.parse(
            listOf("תזכיר", "--now=2026-12-16T08:00", "--alt", "תזכירי", "--json", "-o", "out", "--alt", "x") +
                listOf("--", "--not-an-option"),
            spec,
        )
        assertEquals(listOf("תזכיר", "--not-an-option"), args.positionals)
        assertEquals("2026-12-16T08:00", args.value("now"))
        assertEquals(listOf("תזכירי", "x"), args.values("alt"))
        assertEquals("out", args.value("out-dir"))
        assertTrue(args.flag("json"))
        assertTrue(Arguments.parse(listOf("-h"), spec).flag("help"))
        assertThrows(UsageException::class.java) { Arguments.parse(listOf("--now"), spec) }
        assertThrows(UsageException::class.java) { Arguments.parse(listOf("--json=1"), spec) }
        assertThrows(UsageException::class.java) { Arguments.parse(listOf("-x"), spec) }
        assertThrows(UsageException::class.java) { Arguments.parse(listOf("--other"), spec) }
    }

    @Test
    fun `paths are relative to the working directory, and a bad one is a usage error`() {
        val workspace = Workspace(dir, root = null)
        assertEquals(dir.resolve("skills/core.x"), workspace.path("skills/./core.x"))
        assertEquals("skills/core.x", workspace.display(workspace.path("skills/core.x")))
        assertThrows(UsageException::class.java) { workspace.path("bad\u0000path") }
    }

    @Test
    fun `the global lexicon is read from its files`() {
        val lexicon = NluWiring.DEFAULT.lexicons(Fixtures.repo(dir).resolve("nlu-data/he"))
        assertEquals(
            VerbForms(listOf("תחשב", "תחשבי", "תחשבו"), listOf("חשב", "חשבי", "חשבו"), listOf("לחשב")),
            lexicon.verbs["compute"],
        )
        assertEquals(mapOf("me" to "(לי|לנו)"), lexicon.rules)
        assertEquals(setOf("בבקשה", "אממ"), lexicon.fillers)
        assertEquals(setOf("בית", "לחם"), lexicon.traps)
        assertEquals(listOf("כש", "ברגע ש"), lexicon.triggerMarkers)
        assertEquals(listOf("אם"), lexicon.conditionMarkers)
        assertEquals(listOf("כל פעם ש"), lexicon.repeatMarkers)
        assertEquals(mapOf("כח" to 0.3, "ו" to 0.25), lexicon.confusions)

        val colors = "lists:\n  color:\n    - id: red\n      he: [אדום, אדומה]\n    - blue\n"
        val lists = NluWiring.DEFAULT.packLexicons(colors)
        assertEquals(listOf("red", "blue"), lists.lists.getValue("color").map { it.id })
        val bad = dir.resolve("bad").also { it.toFile().mkdirs() }
        bad.resolve("verbs.yaml").writeText("verbs:\n  x: [a, b]\n")
        val error = assertThrows(IllegalArgumentException::class.java) { NluWiring.DEFAULT.lexicons(bad) }
        assertTrue(error.message!!.contains("verbs.yaml: verb 'x' must have fut/imp/inf lists"), error.message)
    }

    @Test
    fun `benchmark lines and their groups`() {
        val core = BenchData.parse(
            """{"id": "a", "text": "ת", "tool": "x.y", "params": {"n": 1}, "now": "2026-12-16", "tags": ["fem"]}""",
        )
        assertEquals(BenchGroup.CORE, core.group)
        assertEquals(LocalDateTime.of(2026, 12, 16, 12, 0), core.now)
        assertEquals(setOf("n"), core.params.keys)
        assertEquals(
            BenchGroup.OUT_OF_SCOPE,
            BenchData.parse("""{"id": "b", "text": "ת", "tool": null, "tags": []}""").group,
        )
        val plan = BenchData.parse(
            """{"id": "c", "text": "ת", "plan": {"kind": "automation", "trigger": "t.x", "steps": ["a.b"]}, """ +
                """"tags": ["future"]}""",
        )
        assertEquals(BenchGroup.COMPOUND, plan.group)
        assertEquals("t.x", plan.plan!!.trigger)
        assertTrue(plan.isFuture)
        assertEquals(
            BenchGroup.NOISY,
            BenchData.parse("""{"id": "d", "text": "ת", "tool": "x.y"}""", file = "noisy.jsonl").group,
        )
        assertThrows(IllegalArgumentException::class.java) { BenchData.parse("""{"id": "e", "text": "ת"}""") }
        assertThrows(IllegalArgumentException::class.java) {
            BenchData.parse("""{"id": "f", "text": "ת", "tool": "x", "now": "מחר"}""")
        }

        val cases = BenchData.load(Fixtures.repo(dir).resolve("nlu-data/benchmark/he"))
        assertEquals(
            listOf("calc-1", "calc-2", "note-1", "note-2", "oos-1", "oos-2", "cmp-1", "cmp-2"),
            cases.map {
                it.id
            },
        )
        assertEquals(5, cases.single { it.id == "note-2" }.line)
    }

    @Test
    fun `noise is deterministic and changes the text`() {
        val case = BenchCase("rem-1", "תזכיר לי מחר בבוקר לקנות חלב", BenchGroup.CORE, tool = "reminders.create")
        val noisy = Noise.apply(case)!!
        assertEquals(noisy, Noise.apply(case))
        assertEquals("rem-1~noise", noisy.id)
        assertEquals(BenchGroup.NOISY, noisy.group)
        assertNotEquals(case.text, noisy.text)
        assertNull(Noise.apply(case.copy(text = "ok")))
    }

    @Test
    fun `results round-trip through JSON and compare with a baseline`() {
        val case = BenchCase("a", "ת", BenchGroup.CORE, tool = "x.y")
        val results = BenchResults.of(
            listOf(CaseResult(case, predicted = "x.y", correct = true, exact = true, nanos = 2_000_000)),
            "rules",
            LocalDate.of(2026, 12, 16),
            "data",
        )
        assertEquals(100.0, results.metrics.intent)
        assertEquals(2.0, results.metrics.latencyP50Ms)
        val parsed = BenchResults.parse(results.toJson().toString())
        assertEquals(results.metrics, parsed.metrics)
        assertEquals(results.intents, parsed.intents)
        assertTrue(results.regressions(parsed).isEmpty())

        val worse = BenchResults.of(
            listOf(CaseResult(case, predicted = null)),
            "rules",
            LocalDate.of(2026, 12, 16),
            "data",
        )
        assertEquals(
            listOf("intent: 100.0% → 0.0%", "exact: 100.0% → 0.0%", "intent x.y: 100.0% → 0.0%"),
            worse.regressions(parsed).map { it.format() },
        )
        assertEquals(
            listOf("intent x.y: 100.0% → 0.0%"),
            worse.regressions(parsed, metrics = false).map {
                it.format()
            },
        )
        assertThrows(IllegalArgumentException::class.java) { BenchResults.parse("""{"format": "other"}""") }
    }
}
