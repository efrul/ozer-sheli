package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.Zmanim
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.LocalDateTime

enum class TestCaseKind { EXAMPLE, NEGATIVE, TEST }

/**
 * The outcome of one example, negative or `tests.yaml` case.
 *
 * @property toolId the tool the example or negative belongs to, or the tool a test expects.
 * @property path location of the case in its file (`$.tools[0].examples[3]`, `$.tests[1]`).
 * @property message why the case failed, or a note on a weak pass.
 * @property actual what the recognizer produced, for the report.
 * @property weak passed, but the engine would ask "did you mean" instead of running the tool directly.
 */
data class TestCaseResult(
    val packId: String,
    val kind: TestCaseKind,
    val toolId: String?,
    val path: String,
    val text: String,
    val passed: Boolean,
    val message: String? = null,
    val actual: String? = null,
    val weak: Boolean = false,
    val file: String? = null,
    val line: Int? = null,
) {
    fun format(): String {
        val where = listOfNotNull(file, line?.toString()).joinToString(":")
        val status = if (passed) (if (weak) "weak" else "ok") else "FAIL"
        val label = kind.name.lowercase()
        return buildString {
            append("$status $label")
            if (toolId != null) append(" [$toolId]")
            append(" \"$text\"")
            if (message != null) append(": $message")
            if (actual != null && !passed) append(" (got: $actual)")
            if (where.isNotEmpty()) append(" at $where $path")
        }
    }
}

data class PackTestReport(val results: List<TestCaseResult>) {
    val failures: List<TestCaseResult> get() = results.filter { !it.passed }
    val weak: List<TestCaseResult> get() = results.filter { it.passed && it.weak }
    val total: Int get() = results.size
    val passedCount: Int get() = results.count { it.passed }
    val isSuccess: Boolean get() = failures.isEmpty()

    fun forPack(packId: String): PackTestReport = PackTestReport(results.filter { it.packId == packId })

    operator fun plus(other: PackTestReport): PackTestReport = PackTestReport(results + other.results)
}

/**
 * Runs pack tests (docs/skills-system/pack-format.md §5.8, §6) against a [Recognizer] that knows the tools:
 * - an example passes when the best interpretation is its tool, scores at least `suggestThreshold`, and has the
 *   expected params (partial; a param the request leaves out counts with its default);
 * - a negative fails when the best interpretation is its tool with a score of at least `suggestThreshold`;
 * - a `tests.yaml` case checks the single tool and params, or the compound plan (`trigger`, `conditions`, `steps` in
 *   order), with `context.lastTool` as the previous tool.
 *
 * Examples without `now` use [defaultNow], so relative dates are stable.
 */
class PackTester(
    private val recognizer: Recognizer,
    private val config: NluConfig = NluConfig(),
    private val defaultNow: LocalDateTime = DEFAULT_NOW,
    /** Looks up tools of other packs (for `tests.yaml` cases that expect them). */
    private val toolLookup: (String) -> Tool? = { null },
    /** The apps installed on the phone being imagined: `{app}` alone matches their names (stage1-rules.md §2.3). */
    private val apps: InstalledApps = InstalledApps.NONE,
    /** Other names the imagined phone knows, by kind: the saved automations (U64). */
    private val known: Map<String, InstalledApps> = emptyMap(),
    /** When the zmanim are at the imagined phone: a time may be said by one ("לפני השקיעה"). */
    private val zmanim: Zmanim? = null,
) {
    fun test(packs: List<LoadedPack>): PackTestReport = PackTestReport(packs.flatMap { test(it).results })

    fun test(loaded: LoadedPack): PackTestReport {
        val pack = loaded.pack ?: return PackTestReport(emptyList())
        val results = ArrayList<TestCaseResult>()
        pack.tools.forEachIndexed { t, tool ->
            if (tool.hebrewSentences.isEmpty()) return@forEachIndexed
            val toolPath = JsonPath.ROOT.key("tools").index(t)
            tool.examples.forEachIndexed { i, example ->
                val path = toolPath.key("examples").index(i).value
                results +=
                    example(
                        pack,
                        tool,
                        example,
                    ).copy(path = path, file = loaded.origin.packFile, line = loaded.lineOf(path))
            }
            tool.negatives.forEachIndexed { i, negative ->
                val path = toolPath.key("negatives").index(i).value
                results +=
                    negative(
                        pack,
                        tool,
                        negative,
                    ).copy(path = path, file = loaded.origin.packFile, line = loaded.lineOf(path))
            }
        }
        loaded.tests?.tests?.forEachIndexed { i, case ->
            val path = JsonPath.ROOT.key("tests").index(i).value
            results += testCase(pack, case).copy(path = path, file = loaded.testsFile, line = loaded.testsLineOf(path))
        }
        return PackTestReport(results)
    }

    private fun kindsOf(tool: Tool): Set<IntentKind> =
        if (tool.kind == ToolKind.TRIGGER || tool.kind == ToolKind.CONDITION) {
            setOf(IntentKind.TRIGGER, IntentKind.CONDITION)
        } else {
            setOf(IntentKind.ACTION, IntentKind.QUERY)
        }

    /**
     * Whether a trigger and a condition, which a request tells apart by its marker ("כש", "אם"), are [top] and
     * [other]: the same words read by both make no "did you mean" (docs/nlu/stage1-rules.md §5).
     */
    private fun markerChooses(top: Tool?, other: Interpretation): Boolean {
        val kinds = setOf(top?.kind ?: return false, toolLookup(other.toolId)?.kind ?: return false)
        return kinds == setOf(ToolKind.TRIGGER, ToolKind.CONDITION)
    }

    private fun parseNow(text: String?): LocalDateTime =
        text?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: defaultNow

    private fun recognize(text: String, context: RecognitionContext): Result<List<Interpretation>> =
        runCatching { recognizer.recognize(text, context).sortedByDescending { it.score } }

    private fun context(now: LocalDateTime, tool: Tool) =
        RecognitionContext(now = now, kinds = kindsOf(tool), apps = apps, known = known, zmanim = zmanim)

    private fun example(pack: Pack, tool: Tool, example: Example): TestCaseResult {
        val now = parseNow(example.now)
        val base = TestCaseResult(pack.id, TestCaseKind.EXAMPLE, tool.id, "", example.text, passed = false)
        val found =
            recognize(example.text, context(now, tool))
        return checkSingle(base, tool, example.params, found, now)
    }

    private fun negative(pack: Pack, tool: Tool, negative: Negative): TestCaseResult {
        val now = parseNow(negative.now)
        val base = TestCaseResult(pack.id, TestCaseKind.NEGATIVE, tool.id, "", negative.text, passed = false)
        val found =
            recognize(negative.text, context(now, tool))
        found.exceptionOrNull()?.let {
            return base.copy(message = "recognizer error: ${it.message ?: it::class.simpleName}")
        }
        val top = found.getOrThrow().firstOrNull()
        return if (top != null && top.toolId == tool.id && top.score >= config.suggestThreshold) {
            base.copy(message = "matched the tool it must not match", actual = describe(top))
        } else {
            base.copy(passed = true, actual = top?.let { describe(it) })
        }
    }

    private fun testCase(pack: Pack, case: PackTestCase): TestCaseResult {
        val now = parseNow(case.now)
        val context = RecognitionContext(
            now = now,
            lastToolId = case.context?.previousTool,
            apps = apps,
            known = known,
            zmanim = zmanim,
        )
        val base =
            TestCaseResult(
                pack.id,
                TestCaseKind.TEST,
                case.tool ?: case.plan?.steps?.joinToString(" → "),
                "",
                case.text,
                passed = false,
            )
        val plan = case.plan
        if (plan != null) return checkPlan(base, plan, case.text, context)
        val toolId = case.tool ?: return base.copy(message = "the case has neither `tool` nor `plan`")
        val tool = pack.tool(toolId) ?: toolLookup(toolId)
        val kinds = tool?.let { kindsOf(it) }
        val found = recognize(case.text, context.copy(kinds = kinds))
        return checkSingle(base, tool, case.params, found, now, toolId)
    }

    private fun checkSingle(
        base: TestCaseResult,
        tool: Tool?,
        expected: Map<String, JsonElement>,
        found: Result<List<Interpretation>>,
        now: LocalDateTime,
        toolId: String = tool!!.id,
    ): TestCaseResult {
        found.exceptionOrNull()?.let {
            return base.copy(message = "recognizer error: ${it.message ?: it::class.simpleName}")
        }
        val ranked = found.getOrThrow()
        val first = ranked.firstOrNull() ?: return base.copy(message = "nothing was recognized")
        // A trigger and a condition that read the same words as well are told apart by the marker ("כש", "אם"), not
        // by their order here: either may come first.
        val tied = ranked.firstOrNull { it.toolId == toolId && it.score == first.score }
        val candidates = if (tied != null && first.toolId != toolId &&
            markerChooses(tool ?: toolLookup(toolId), first)
        ) {
            listOf(tied) + (ranked - tied)
        } else {
            ranked
        }
        val top = candidates.first()
        if (top.toolId != toolId) {
            val rank = candidates.indexOfFirst { it.toolId == toolId }
            val note = if (rank >
                0
            ) {
                "the tool ranked #${rank + 1} (${"%.2f".format(candidates[rank].score)})"
            } else {
                "the tool was not recognized"
            }
            return base.copy(message = "expected $toolId; $note", actual = describe(top))
        }
        if (top.score < config.suggestThreshold) {
            return base.copy(
                message = "score ${"%.2f".format(top.score)} is below ${config.suggestThreshold}",
                actual = describe(top),
            )
        }
        val mismatches = paramMismatches(tool, expected, top, now)
        if (mismatches.isNotEmpty()) return base.copy(message = mismatches.joinToString("; "), actual = describe(top))
        val mine = tool ?: toolLookup(toolId)
        val second = candidates.drop(1).firstOrNull { it.toolId != top.toolId && !markerChooses(mine, it) }
        val margin = top.score - (second?.score ?: 0.0)
        val weak = !config.isClearWinner(top, second)
        return base.copy(
            passed = true,
            weak = weak,
            actual = describe(top),
            message = if (weak) {
                "would ask \"did you mean\" (score ${"%.2f".format(
                    top.score,
                )}, margin ${"%.2f".format(margin)})"
            } else {
                null
            },
        )
    }

    private fun paramMismatches(
        tool: Tool?,
        expected: Map<String, JsonElement>,
        top: Interpretation,
        now: LocalDateTime,
    ): List<String> {
        val actual = ParamValues.toJson(top.params)
        return expected.mapNotNull { (name, value) ->
            val spec = tool?.params?.get(name)
            val got = actual[name] ?: spec?.default
            if (ParamValues.matches(value, got, spec?.type, now)) {
                null
            } else {
                "param '$name': expected ${CanonicalJson.encode(value)}, got ${got?.let {
                    CanonicalJson.encode(it)
                } ?: "nothing"}"
            }
        }
    }

    private fun checkPlan(
        base: TestCaseResult,
        plan: PlanExpectation,
        text: String,
        context: RecognitionContext,
    ): TestCaseResult {
        val compound =
            try {
                recognizer.recognizeCompound(text, context)
            } catch (e: Exception) {
                return base.copy(message = "recognizer error: ${e.message ?: e::class.simpleName}")
            }
        if (compound == null) {
            // A single-part request can still satisfy a one-step plan.
            if (plan.trigger == null && plan.conditions.isEmpty() && plan.steps.size == 1 &&
                (plan.kind == null || plan.kind == "immediate")
            ) {
                val found = recognize(text, context.copy(kinds = setOf(IntentKind.ACTION, IntentKind.QUERY)))
                val top = found.getOrNull()?.firstOrNull()
                return if (top != null && top.toolId == plan.steps[0] && top.score >= config.suggestThreshold) {
                    base.copy(passed = true, actual = describe(top))
                } else {
                    base.copy(
                        message = "expected a plan with ${plan.steps[0]}",
                        actual =
                        top?.let { describe(it) } ?: "nothing",
                    )
                }
            }
            return base.copy(message = "expected a compound request, but it was not split")
        }
        val problems = ArrayList<String>()
        plan.kind?.let { kind ->
            val actualKind = compound.kind.name.lowercase()
            if (kind != actualKind) problems += "kind: expected $kind, got $actualKind"
        }
        val trigger = compound.trigger?.toolId
        if (plan.trigger != trigger) problems += "trigger: expected ${plan.trigger ?: "none"}, got ${trigger ?: "none"}"
        val conditions = compound.conditions.map(::condition)
        if (plan.conditions != conditions && (plan.conditions.isNotEmpty() || conditions.isNotEmpty())) {
            problems += "conditions: expected ${plan.conditions}, got $conditions"
        }
        val steps = compound.steps.map { it.toolId }
        if (plan.steps != steps) problems += "steps: expected ${plan.steps}, got $steps"
        if (compound.score <
            config.suggestThreshold
        ) {
            problems +=
                "score ${"%.2f".format(compound.score)} is below ${config.suggestThreshold}"
        }
        return if (problems.isEmpty()) {
            base.copy(
                passed = true,
                actual = describe(compound),
            )
        } else {
            base.copy(message = problems.joinToString("; "), actual = describe(compound))
        }
    }

    companion object {
        /** Reference time of examples without `now` (a Wednesday). */
        val DEFAULT_NOW: LocalDateTime = LocalDateTime.of(2026, 12, 16, 12, 0)

        fun describe(interpretation: Interpretation): String {
            val params = ParamValues.toJson(interpretation.params)
            val shown = if (params.isEmpty()) "" else " " + CanonicalJson.encode(JsonObject(params))
            return "${interpretation.toolId} ${"%.2f".format(interpretation.score)}$shown"
        }

        /** A condition as an expected plan writes it: its tool id, after `not ` when it is said in the negative. */
        fun condition(interpretation: Interpretation): String =
            if (interpretation.negated) "$NOT${interpretation.toolId}" else interpretation.toolId

        /** The tool id of a condition as an expected plan writes it ([condition]). */
        fun toolOf(condition: String): String = condition.removePrefix(NOT)

        private const val NOT = "not "

        fun describe(compound: CompoundInterpretation): String {
            val parts = ArrayList<String>()
            compound.trigger?.let { parts += "trigger ${it.toolId}" }
            if (compound.conditions.isNotEmpty()) {
                parts +=
                    "if ${compound.conditions.joinToString(", ", transform = ::condition)}"
            }
            parts += "steps ${compound.steps.joinToString(" → ") { it.toolId }}"
            val kind = if (compound.kind == CompoundKind.AUTOMATION) "automation" else "immediate"
            return "$kind: ${parts.joinToString("; ")} (${"%.2f".format(compound.score)})"
        }
    }
}
