package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotValue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText

class RecognizerCommandsTest {
    @TempDir
    lateinit var dir: Path

    private fun calc(expression: String, score: Double = 0.95) =
        Interpretation("sample.calc", mapOf("expression" to SlotValue.Text(expression)), score)

    private fun note(text: String, score: Double = 0.93) =
        Interpretation("sample.note", mapOf("text" to SlotValue.Text(text)), score)

    /** Answers the examples and negatives of core.sample by keyword. */
    private val keywords = FakeRecognizer(
        keywords = mapOf(
            "פתק" to "sample.note",
            "כמה זה" to "sample.calc",
            "חשב" to "sample.calc",
        ),
    )

    @Test
    fun `test, run and bench say clearly when no recognizer is available`() {
        val repo = Fixtures.repo(dir)
        val unwired = NluWiring(
            recognizers = RecognizerFactory { _, _, _ -> throw RecognizerUnavailableException(NluWiring.NOT_WIRED) },
        )
        for (command in listOf(arrayOf("test"), arrayOf("run", "כמה זה 2 ועוד 3"), arrayOf("bench"))) {
            val run = runCli(repo, *command, wiring = unwired)
            assertEquals(ExitCode.FAILURE, run.code, run.toString())
            assertTrue(run.err.contains("not wired into this build of ozer"), run.err)
        }
    }

    @Test
    fun `test runs examples and negatives against the recognizer`() {
        val repo = Fixtures.repo(dir)
        val run = runCli(repo, "test", wiring = keywords.wiring())
        assertEquals(ExitCode.FAILURE, run.code, run.toString())
        // The keyword recognizer gives no params, so the two examples that list params fail.
        assertTrue(run.out.contains("core.sample: 24 passed, 2 failed"), run.out)
        assertTrue(run.out.contains("FAIL example [sample.calc] \"כמה זה 2 ועוד 3\": param 'expression'"), run.out)
        assertTrue(run.out.contains("at skills/core.sample/pack.yaml:"), run.out)

        // Pack lexicons stay with their tools; the global lexicon comes from nlu-data/he alone.
        assertEquals(setOf("compute"), keywords.lexicon!!.verbs.keys)
        assertEquals("(לי|לנו)", keywords.lexicon!!.rules["me"])
        assertEquals(listOf("ואז", "ואחר כך"), keywords.lexicon!!.sequenceConnectors)
        val specs = keywords.intents.associateBy { it.toolId }
        assertEquals(setOf("sample.calc", "sample.note"), specs.keys)
        assertEquals(setOf("jot"), specs.getValue("sample.note").lexicon.verbs.keys)
        assertTrue(specs.getValue("sample.calc").lexicon === specs.getValue("sample.note").lexicon)
        assertNotSame(keywords.lexicon, specs.getValue("sample.note").lexicon)

        val exact = FakeRecognizer(
            table = mapOf(
                "כמה זה 2 ועוד 3" to listOf(calc("2 ועוד 3")),
                "תרשום פתק לקנות חלב" to listOf(note("לקנות חלב")),
            ),
            keywords = mapOf("פתק" to "sample.note", "כמה זה" to "sample.calc", "חשב" to "sample.calc"),
        )
        val passing = runCli(repo, "test", "skills/core.sample", "-v", wiring = exact.wiring())
        assertEquals(ExitCode.OK, passing.code, passing.toString())
        assertTrue(passing.out.contains("Tested 1 pack: 26 cases, 26 passed, 0 failed"), passing.out)
        assertTrue(passing.out.contains("ok negative [sample.note] \"תמחק הכל\""), passing.out)
    }

    @Test
    fun `run shows the understanding, the plan and the dry run`() {
        val repo = Fixtures.repo(dir)
        val recognizer = FakeRecognizer(
            table = mapOf(
                "כמה זה 2 ועוד 3" to listOf(calc("2 ועוד 3")),
                "תרשום פתק לקנות חלב" to listOf(note("לקנות חלב")),
                "פתק" to listOf(Interpretation("sample.note", emptyMap(), 0.7)),
            ),
        )
        val calc = runCli(repo, "run", "כמה זה 2 ועוד 3", "--now", "2026-12-16T08:00", wiring = recognizer.wiring())
        assertEquals(ExitCode.OK, calc.code, calc.toString())
        assertTrue(calc.out.contains("1. sample.calc 0.95 {\"expression\":\"2 ועוד 3\"}"), calc.out)
        assertTrue(calc.out.contains("\"ir\": \"ozer-plan/1\""), calc.out)
        assertTrue(calc.out.contains("builtin calc.evaluate {\"expression\":\"2 ועוד 3\"}"), calc.out)
        assertTrue(calc.out.contains("done: 2 ועוד 3 = 5"), calc.out)

        // Platform builtins do not run: they are printed with a sample result.
        val note = runCli(repo, "run", "תרשום", "פתק", "לקנות", "חלב", "--json", wiring = recognizer.wiring())
        assertEquals(ExitCode.OK, note.code, note.toString())
        val json = Json.parseToJsonElement(note.out) as JsonObject
        assertEquals("תרשום פתק לקנות חלב", json["text"]!!.jsonPrimitive.content)
        val call = json["calls"]!!.jsonArray.single().jsonObject
        assertEquals("notes.create", call["builtin"]!!.jsonPrimitive.content)
        assertEquals("false", call["pure"]!!.jsonPrimitive.content)
        val response = (json["responses"] as JsonArray).single().jsonObject
        assertEquals("done", response["type"]!!.jsonPrimitive.content)
        assertEquals("רשמתי: לקנות חלב", response["say"]!!.jsonPrimitive.content)
        assertEquals(
            "sample.note",
            json["plans"]!!.jsonArray.single().jsonObject["steps"]!!.jsonArray[0].jsonObject["call"]!!
                .jsonPrimitive.content,
        )

        // A medium score asks first; the dry run then confirms, and the missing text is asked for.
        val unsure = runCli(repo, "run", "פתק", "--now", "2026-12-16", wiring = recognizer.wiring())
        assertEquals(ExitCode.OK, unsure.code, unsure.toString())
        assertTrue(unsure.out.contains("Time:    2026-12-16T12:00"), unsure.out)
        assertTrue(unsure.out.contains("needs confirmation:"), unsure.out)
        assertTrue(unsure.out.contains("After confirming:"), unsure.out)
        assertTrue(unsure.out.contains("needs input for 'text': מה לרשום?"), unsure.out)

        // Each --reply is said next, in the same conversation: here it answers the question.
        val replied = runCli(repo, "run", "פתק", "--reply", "לקנות חלב", "--json", wiring = recognizer.wiring())
        assertEquals(ExitCode.OK, replied.code, replied.toString())
        val dialog = Json.parseToJsonElement(replied.out) as JsonObject
        assertEquals("needs_input", dialog["responses"]!!.jsonArray.last().jsonObject["type"]!!.jsonPrimitive.content)
        val reply = dialog["replies"]!!.jsonArray.single().jsonObject
        assertEquals("לקנות חלב", reply["text"]!!.jsonPrimitive.content)
        val answered = reply["responses"]!!.jsonArray.single().jsonObject
        assertEquals("רשמתי: לקנות חלב", answered["say"]!!.jsonPrimitive.content)
        val printed = runCli(repo, "run", "פתק", "--reply", "לקנות חלב", wiring = recognizer.wiring())
        assertTrue(printed.out.contains("Reply: לקנות חלב"), printed.out)
        assertTrue(printed.out.contains("done: רשמתי: לקנות חלב"), printed.out)
        assertEquals(ExitCode.USAGE, runCli(repo, "run", "פתק", "--reply", " ", wiring = recognizer.wiring()).code)

        assertEquals(ExitCode.USAGE, runCli(repo, "run", "x", "--now", "מחר", wiring = recognizer.wiring()).code)
        assertEquals(ExitCode.USAGE, runCli(repo, "run", wiring = recognizer.wiring()).code)
    }

    private fun benchRecognizer() = FakeRecognizer(
        table = mapOf(
            "כמה זה 2 ועוד 3" to listOf(calc("2 ועוד 3")),
            "תחשב לי 4 כפול 5" to listOf(calc("4 כפול 5", score = 0.9)),
            "תרשום פתק לקנות חלב" to listOf(note("לקנות חלב")),
            "רשמי לי פתק להתקשר לסבתא" to listOf(note("להתקשר")),
            "תזמין לי מונית" to listOf(note("מונית", score = 0.9)),
        ),
        compounds = mapOf(
            "כמה זה 2 ועוד 3 ואז תרשום פתק לקנות חלב" to CompoundInterpretation(
                CompoundKind.IMMEDIATE,
                steps = listOf(calc("2 ועוד 3"), note("לקנות חלב")),
                score = 0.9,
            ),
        ),
    )

    @Test
    fun `bench reports every metric, by intent and by tag`() {
        val repo = Fixtures.repo(dir)
        val run =
            runCli(
                repo,
                "bench",
                "--out",
                "build/bench.json",
                "--report",
                "build/bench.md",
                wiring = benchRecognizer().wiring(),
            )
        assertEquals(ExitCode.OK, run.code, run.toString())
        assertTrue(run.out.contains("NLU benchmark (rules): 8 lines: core 4, out of scope 2, compound 2"), run.out)
        assertTrue(run.out.contains("No baseline: nothing to compare with"), run.out)

        val results = Json.parseToJsonElement(repo.resolve("build/bench.json").readText()).jsonObject
        assertEquals("ozer-bench/1", results["format"]!!.jsonPrimitive.content)
        val metrics = results["metrics"]!!.jsonObject
        fun metric(name: String) = metrics[name]!!.jsonPrimitive.content
        assertEquals("100.0", metric("intent"))
        assertEquals("75.0", metric("exact"))
        assertEquals("75.0", metric("slotF1"))
        assertEquals("50.0", metric("rejection"))
        assertEquals("100.0", metric("plans"))
        assertEquals("0.0", metric("futurePlans"))
        assertEquals("null", metric("noisyIntent"))
        val intents = results["intents"]!!.jsonObject
        assertEquals("50.0", intents["sample.note"]!!.jsonObject["exact"]!!.jsonPrimitive.content)
        assertEquals("50.0", intents[BenchResults.OUT_OF_SCOPE]!!.jsonObject["accuracy"]!!.jsonPrimitive.content)
        val masc = results["tags"]!!.jsonObject["masc"]!!.jsonObject
        assertEquals("4", masc["lines"]!!.jsonPrimitive.content)
        assertEquals("0.0", masc["rejection"]!!.jsonPrimitive.content)
        val failures = results["failures"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }
        assertEquals(listOf("note-2", "oos-2", "cmp-2"), failures)

        val report = repo.resolve("build/bench.md").readText()
        assertTrue(report.contains("| Intent accuracy | 100.0% | – | ≥ 95% |"), report)
        assertTrue(report.contains("| `sample.note` | 2 | 100.0% | 50.0% | – |"), report)
        assertTrue(report.contains("## By tag"), report)
        assertTrue(report.contains("| `oos-2` | תזמין לי מונית | not executed |"), report)
    }

    @Test
    fun `bench fails on a drop of more than one point against the baseline`() {
        val repo = Fixtures.repo(dir)
        val wiring = benchRecognizer().wiring()
        assertEquals(
            ExitCode.OK,
            runCli(repo, "bench", "--out", "nlu-data/benchmark/baseline.json", wiring = wiring).code,
        )
        // The default baseline is nlu-data/benchmark/baseline.json: the same results pass.
        val same = runCli(repo, "bench", wiring = wiring)
        assertEquals(ExitCode.OK, same.code, same.toString())
        assertTrue(same.out.contains("No regression against nlu-data/benchmark/baseline.json"), same.out)

        val baseline = repo.resolve("nlu-data/benchmark/baseline.json")
        baseline.writeText(
            baseline.readText()
                .replace("\"rejection\": 50.0", "\"rejection\": 51.0")
                .replace("\"exact\": 75.0", "\"exact\": 76.5"),
        )
        val worse = runCli(repo, "bench", "--report", "report.md", wiring = wiring)
        assertEquals(ExitCode.FAILURE, worse.code, worse.toString())
        assertTrue(worse.out.contains("exact: 76.5% → 75.0%"), worse.out)
        assertFalse(worse.out.contains("rejection: 51.0%"), worse.out)
        assertTrue(repo.resolve("report.md").readText().contains("## Regressions (more than one point)"))

        // --pack compares intents only; future lines never count.
        val onePack = runCli(repo, "bench", "--pack", "core.sample", wiring = wiring)
        assertEquals(ExitCode.OK, onePack.code, onePack.toString())
        assertEquals(ExitCode.USAGE, runCli(repo, "bench", "--pack", "core.nothing", wiring = wiring).code)
        assertEquals(ExitCode.FAILURE, runCli(repo, "bench", "--baseline", "missing.json", wiring = wiring).code)
    }

    @Test
    fun `bench compares another data folder with its own baseline`() {
        val repo = Fixtures.repo(dir)
        val wiring = benchRecognizer().wiring()
        val other = repo.resolve("nlu-data/benchmark/other").createDirectories()
        repo.resolve("nlu-data/benchmark/he").listDirectoryEntries("*.jsonl").forEach {
            it.copyTo(other.resolve(it.fileName.toString()))
        }
        // A main baseline that the other folder's results would fail against.
        runCli(repo, "bench", "--out", "nlu-data/benchmark/baseline.json", wiring = wiring)
        val main = repo.resolve("nlu-data/benchmark/baseline.json")
        main.writeText(main.readText().replace("\"exact\": 75.0", "\"exact\": 90.0"))

        val first = runCli(repo, "bench", "--data", "nlu-data/benchmark/other", wiring = wiring)
        assertEquals(ExitCode.OK, first.code, first.toString())
        assertTrue(first.out.contains("No baseline: nothing to compare with"), first.out)

        val out = "nlu-data/benchmark/other/baseline.json"
        runCli(repo, "bench", "--data", "nlu-data/benchmark/other", "--out", out, wiring = wiring)
        val again = runCli(repo, "bench", "--data", "nlu-data/benchmark/other", wiring = wiring)
        assertEquals(ExitCode.OK, again.code, again.toString())
        assertTrue(again.out.contains("No regression against $out"), again.out)
        // The default folder still uses the main baseline.
        assertEquals(ExitCode.FAILURE, runCli(repo, "bench", wiring = wiring).code)
    }

    @Test
    fun `bench adds noisy variants on request`() {
        val repo = Fixtures.repo(dir)
        val run = runCli(repo, "bench", "--noise", "--out", "noisy.json", wiring = benchRecognizer().wiring())
        assertEquals(ExitCode.OK, run.code, run.toString())
        val results = Json.parseToJsonElement(repo.resolve("noisy.json").readText()).jsonObject
        assertEquals("4", results["lines"]!!.jsonObject["noisy"]!!.jsonPrimitive.content)
        // The table recognizer knows only the clean texts.
        assertEquals("0.0", results["metrics"]!!.jsonObject["noisyIntent"]!!.jsonPrimitive.content)
    }

    @Test
    fun `bench writes what the rules read in every line on request`() {
        val repo = Fixtures.repo(dir)
        val partial = note("מונית", score = 0.9).copy(missing = listOf("date"), unparsed = listOf("בשמונה"))
        val recognizer = FakeRecognizer(
            table = mapOf(
                "כמה זה 2 ועוד 3" to listOf(note("2 ועוד 3", score = 0.4), calc("2 ועוד 3")),
                "תזמין לי מונית" to listOf(partial),
            ),
        )
        val run = runCli(repo, "bench", "--rows", "build/rows.jsonl", wiring = recognizer.wiring())
        assertEquals(ExitCode.OK, run.code, run.toString())
        assertTrue(run.out.contains("Wrote build/rows.jsonl"), run.out)

        // One object per line, in the order of the benchmark, without the two compound lines.
        val rows = repo.resolve("build/rows.jsonl").readLines().map { Json.parseToJsonElement(it).jsonObject }
        val ids = rows.map { it["id"]!!.jsonPrimitive.content }
        assertEquals(listOf("calc-1", "calc-2", "note-1", "note-2", "oos-1", "oos-2"), ids)
        fun row(id: String) = rows[ids.indexOf(id)]

        // Every reading, best first, with its values.
        assertEquals(
            """{"id":"calc-1","group":"core","text":"כמה זה 2 ועוד 3","normalized":"כמה זה 2 ועוד 3",""" +
                """"tool":"sample.calc","executed":true,""" +
                """"readings":[{"tool":"sample.calc","score":0.95,"params":{"expression":"2 ועוד 3"},""" +
                """"missing":[],"unparsed":[]},{"tool":"sample.note","score":0.4,"params":{"text":"2 ועוד 3"},""" +
                """"missing":[],"unparsed":[]}]}""",
            row("calc-1").toString(),
        )
        // Nothing was read here: an empty list, and the line is still there.
        assertEquals("false", row("note-2")["executed"]!!.jsonPrimitive.content)
        assertTrue(row("note-2")["readings"]!!.jsonArray.isEmpty())
        // What is missing from a reading, or did not fit in it, is kept: a model must not run such a line either (U12).
        val taxi = row("oos-2")
        assertEquals("outOfScope", taxi["group"]!!.jsonPrimitive.content)
        assertEquals("null", taxi["tool"].toString())
        val reading = taxi["readings"]!!.jsonArray.single().jsonObject
        assertEquals("""["date"]""", reading["missing"].toString())
        assertEquals("""["בשמונה"]""", reading["unparsed"].toString())
    }
}
