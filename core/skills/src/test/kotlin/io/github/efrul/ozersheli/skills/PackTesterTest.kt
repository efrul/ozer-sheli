package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.SlotValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.LocalTime

/** A recognizer that answers from a table, and records the contexts it was called with. */
class TableRecognizer(
    private val single: Map<String, List<Interpretation>> = emptyMap(),
    private val compound: Map<String, CompoundInterpretation> = emptyMap(),
) : Recognizer {
    val contexts = mutableListOf<Pair<String, RecognitionContext>>()

    override fun recognize(text: String, context: RecognitionContext): List<Interpretation> {
        contexts += text to context
        return single[text].orEmpty()
    }

    override fun recognizeCompound(text: String, context: RecognitionContext): CompoundInterpretation? {
        contexts += text to context
        return compound[text]
    }
}

class PackTesterTest {
    private val yaml =
        """
        format: ozer-pack/1
        id: test.alarm
        version: 1.0.0
        engine: ">=0.1.0"
        name: { he: "שעון" }
        category: time/alarms
        tools:
          - id: test.alarm.set
            name: { he: "שעון מעורר" }
            params:
              time: { type: time, required: true }
              label: { type: text, default: "" }
            run: { builtin: test.echo }
            sentences: { he: ["תעיר אותי [ב]{time}"] }
            examples:
              - text: "תעיר אותי בשבע"
                params: { time: "07:00" }
              - text: "תעיר אותי מחר בשש"
                now: "2026-12-16T22:00"
                params: { time: "6:00", label: "" }
              - "תעיר אותי עכשיו"
              - text: "תעיר אותי בשמונה"
                params: { time: "08:00" }
            negatives: ["מה השעה", "תבטל את השעון"]
        """.trimIndent()

    private fun set(time: String, score: Double = 0.95) =
        Interpretation("test.alarm.set", mapOf("time" to SlotValue.Time(LocalTime.parse(time), time)), score)

    @Test
    fun `examples, negatives and the report`() {
        val recognizer =
            TableRecognizer(
                single =
                mapOf(
                    "תעיר אותי בשבע" to listOf(set("07:00")),
                    "תעיר אותי מחר בשש" to listOf(set("06:00", 0.9)),
                    "תעיר אותי עכשיו" to
                        listOf(Interpretation("test.timer.set", emptyMap(), 0.9), set("07:00", 0.7)),
                    "תעיר אותי בשמונה" to listOf(set("20:00")),
                    "מה השעה" to listOf(Interpretation("test.alarm.set", emptyMap(), 0.62)),
                    "תבטל את השעון" to listOf(set("07:00", 0.4)),
                ),
            )
        val report = PackTester(recognizer).test(TestEnv.parse(yaml))
        assertEquals(6, report.total)
        val byText = report.results.associateBy { it.text }
        assertTrue(byText.getValue("תעיר אותי בשבע").passed)
        assertTrue(byText.getValue("תעיר אותי מחר בשש").passed, byText.getValue("תעיר אותי מחר בשש").format())
        with(byText.getValue("תעיר אותי עכשיו")) {
            assertFalse(passed)
            assertTrue(message!!.contains("expected test.alarm.set; the tool ranked #2"), message)
            assertTrue(actual!!.startsWith("test.timer.set 0.90"), actual)
        }
        with(byText.getValue("תעיר אותי בשמונה")) {
            assertFalse(passed)
            assertEquals("param 'time': expected \"08:00\", got \"20:00\"", message)
        }
        with(byText.getValue("מה השעה")) {
            assertFalse(passed)
            assertEquals(TestCaseKind.NEGATIVE, kind)
        }
        assertTrue(byText.getValue("תבטל את השעון").passed)
        assertEquals(3, report.failures.size)
        assertEquals("$.tools[0].examples[3]", byText.getValue("תעיר אותי בשמונה").path)
        // The example's own `now` is used; others get the fixed default.
        val nows = recognizer.contexts.associate { it.first to it.second.now }
        assertEquals(LocalDateTime.parse("2026-12-16T22:00"), nows["תעיר אותי מחר בשש"])
        assertEquals(PackTester.DEFAULT_NOW, nows["תעיר אותי בשבע"])
    }

    @Test
    fun `weak passes are marked`() {
        val recognizer =
            TableRecognizer(
                single =
                mapOf(
                    "תעיר אותי בשבע" to listOf(set("07:00", 0.7)),
                    "תעיר אותי מחר בשש" to
                        listOf(set("06:00", 0.9), Interpretation("test.timer.set", emptyMap(), 0.88)),
                ),
            )
        val report = PackTester(recognizer).test(TestEnv.parse(yaml))
        val byText = report.results.associateBy { it.text }
        assertTrue(byText.getValue("תעיר אותי בשבע").let { it.passed && it.weak })
        assertTrue(byText.getValue("תעיר אותי מחר בשש").let { it.passed && it.weak })
        assertEquals(2, report.weak.size)
    }

    @Test
    fun `a trigger and a condition that read the same words make no weak pass`() {
        val device =
            """
            format: ozer-pack/1
            id: test.device
            version: 1.0.0
            engine: ">=0.4.0"
            name: { he: "מכשיר" }
            category: automation
            tools:
              - id: test.charging.trigger
                kind: trigger
                name: { he: "כשמחברים טעינה" }
                run: { builtin: test.echo }
                sentences: { he: ["הטלפון (בטעינה|נטען)"] }
                examples: ["הטלפון בטעינה"]
              - id: test.charging.condition
                kind: condition
                name: { he: "בזמן טעינה" }
                run: { builtin: test.echo }
                sentences: { he: ["הטלפון (בטעינה|נטען)"] }
                examples: ["הטלפון בטעינה", "הטלפון נטען"]
              - id: test.battery.condition
                kind: condition
                name: { he: "סוללה" }
                run: { builtin: test.echo }
                sentences: { he: ["הטלפון נטען"] }
            """.trimIndent()
        fun reading(toolId: String) = Interpretation(toolId, emptyMap(), 0.99)
        val recognizer =
            TableRecognizer(
                single =
                mapOf(
                    // The marker chooses ("כשהטלפון בטעינה", "אם הטלפון בטעינה"): no "did you mean".
                    "הטלפון בטעינה" to listOf(reading("test.charging.condition"), reading("test.charging.trigger")),
                    // Two conditions: a request with "אם" could not tell them apart.
                    "הטלפון נטען" to listOf(reading("test.charging.condition"), reading("test.battery.condition")),
                ),
            )
        val loaded = TestEnv.parse(device)
        val report = PackTester(recognizer, toolLookup = { loaded.pack?.tool(it) }).test(loaded)
        val byText = report.results.associateBy { it.text }
        // Both read "הטלפון בטעינה" equally, and either may be listed first: the example passes for each of them.
        assertEquals(2, report.results.count { it.text == "הטלפון בטעינה" && it.passed && !it.weak })
        assertTrue(byText.getValue("הטלפון נטען").let { it.passed && it.weak })
    }

    @Test
    fun `tests yaml cases use context and compound plans`() {
        val loaded = TestEnv.notesPack()
        val notes = loaded.pack!!
        val create = Interpretation("test.notes.create", mapOf("text" to SlotValue.Text("לקנות לחם")), 0.9)
        val count = Interpretation("test.notes.count", emptyMap(), 0.9)
        val recognizer =
            TableRecognizer(
                single = mapOf("ותרשום גם לקנות לחם" to listOf(create)),
                compound =
                mapOf(
                    "תרשום פתק לקנות חלב ואז תגיד כמה פתקים יש" to
                        CompoundInterpretation(CompoundKind.IMMEDIATE, steps = listOf(create, count), score = 0.88),
                ),
            )
        val withoutTools =
            LoadedPack(
                loaded.origin,
                notes.copy(tools = emptyList()),
                loaded.canonicalJson,
                emptyList(),
                tests = loaded.tests,
                testsFile = loaded.testsFile,
            )
        val report = PackTester(recognizer).test(withoutTools)
        assertEquals(2, report.total)
        assertTrue(report.isSuccess, report.results.joinToString("\n") { it.format() })
        val followUp = recognizer.contexts.first { it.first == "ותרשום גם לקנות לחם" }.second
        assertEquals("test.notes.create", followUp.lastToolId)
        assertEquals(loaded.testsFile, report.results[0].file)
        assertEquals(TestCaseKind.TEST, report.results[1].kind)
    }

    @Test
    fun `plan mismatches are explained`() {
        val loaded = TestEnv.notesPack()
        val create = Interpretation("test.notes.create", mapOf("text" to SlotValue.Text("לקנות חלב")), 0.9)
        val recognizer =
            TableRecognizer(
                compound =
                mapOf(
                    "תרשום פתק לקנות חלב ואז תגיד כמה פתקים יש" to
                        CompoundInterpretation(
                            CompoundKind.AUTOMATION,
                            trigger = create,
                            steps = listOf(create),
                            score = 0.9,
                        ),
                ),
            )
        val result = PackTester(recognizer).test(loaded).results.first {
            it.kind == TestCaseKind.TEST &&
                it.text.contains("ואז")
        }
        assertFalse(result.passed)
        assertTrue(result.message!!.contains("trigger: expected none, got test.notes.create"), result.message)
        assertTrue(
            result.message!!.contains("steps: expected [test.notes.create, test.notes.count], got [test.notes.create]"),
            result.message,
        )
    }

    @Test
    fun `recognizer errors fail the case`() {
        val failing =
            object : Recognizer {
                override fun recognize(text: String, context: RecognitionContext): List<Interpretation> = error("boom")

                override fun recognizeCompound(text: String, context: RecognitionContext): CompoundInterpretation? =
                    error("boom")
            }
        val report = PackTester(failing).test(TestEnv.parse(yaml))
        assertTrue(report.results.all { !it.passed && it.message == "recognizer error: boom" })
    }
}
