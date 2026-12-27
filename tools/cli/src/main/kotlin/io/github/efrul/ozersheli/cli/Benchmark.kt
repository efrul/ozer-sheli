package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.builtins.PlaceZmanim
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.engine.Decision
import io.github.efrul.ozersheli.engine.Decisions
import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.ToolGuesser
import io.github.efrul.ozersheli.nlu.learned.ValueLine
import io.github.efrul.ozersheli.skills.CanonicalJson
import io.github.efrul.ozersheli.skills.PackTester
import io.github.efrul.ozersheli.skills.ParamValues
import io.github.efrul.ozersheli.skills.PlanExpectation
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeParseException
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.random.Random

/** The groups of benchmark lines (docs/nlu/evaluation.md §2). */
enum class BenchGroup {
    /** A single request with its expected tool and (partial) params. */
    CORE,

    /** Out of scope (`"tool": null`): must not be executed. */
    OUT_OF_SCOPE,

    /** A compound request with an expected plan. */
    COMPOUND,

    /** A noisy variant of a core line (`noisy.jsonl` or `--noise`): only the tool is checked. */
    NOISY,
}

/** One benchmark line. */
data class BenchCase(
    val id: String,
    val text: String,
    val group: BenchGroup,
    val tool: String? = null,
    /** Expected params; only these keys are checked. */
    val params: Map<String, JsonElement> = emptyMap(),
    val plan: PlanExpectation? = null,
    val now: LocalDateTime? = null,
    val tags: List<String> = emptyList(),
    val file: String = "",
    val line: Int = 0,
) {
    /** Compound lines that need triggers or conditions the engine does not have yet: reported, not scored. */
    val isFuture: Boolean get() = FUTURE in tags

    companion object {
        const val FUTURE = "future"
    }
}

/** The outcome of one line. */
data class CaseResult(
    val case: BenchCase,
    /** The tool the assistant would pick (score ≥ suggest threshold), or null. */
    val predicted: String? = null,
    val score: Double? = null,
    /** Would run without asking ([io.github.efrul.ozersheli.nlu.NluConfig.isClearWinner]). */
    val executed: Boolean = false,
    /** CORE and NOISY: the right tool. COMPOUND: the right plan. OUT_OF_SCOPE: not executed. */
    val correct: Boolean = false,
    /** CORE: the right tool and every expected param. */
    val exact: Boolean = false,
    val slotTruePositives: Int = 0,
    val slotFalsePositives: Int = 0,
    val slotFalseNegatives: Int = 0,
    /** What went wrong, for the report. */
    val reason: String? = null,
    /** What the recognizer produced, for the report. */
    val actual: String? = null,
    /** Every reading of a single request, best first (at most five), for `--rows`. Empty for COMPOUND. */
    val readings: List<Interpretation> = emptyList(),
    val nanos: Long = 0,
)

/**
 * Reads benchmark files: every `*.jsonl` in a directory, one JSON object per line (docs/nlu/evaluation.md §2).
 * A line with `plan` is COMPOUND, a line with `"tool": null` is OUT_OF_SCOPE, lines of `noisy.jsonl` are NOISY.
 */
object BenchData {
    /** The closed tag list of nlu-data/benchmark/README.md. */
    val TAGS: Set<String> = setOf(
        "masc", "fem", "plural", "infinitive", "first-person", "short", "indirect", "polite", "slang", "filler",
        "english-mix", "asr", "typo", "digits", "words-num", "relative-time", "absolute-time", "out-of-scope",
        "near-miss", "sequence", "automation", "future", "hebrew-date",
    )

    /** Reads [dir]. Throws [CliFailure] naming the file and line of a malformed line or a repeated id. */
    fun load(dir: Path): List<BenchCase> {
        if (!dir.isDirectory()) throw CliFailure("$dir: no such benchmark directory")
        val files = Files.list(dir).use { stream -> stream.filter { it.extension == "jsonl" }.toList() }
            .sortedWith(
                compareBy({
                    FILE_ORDER.indexOf(it.name).let { i ->
                        if (i <
                            0
                        ) {
                            FILE_ORDER.size
                        } else {
                            i
                        }
                    }
                }, { it.name }),
            )
        if (files.isEmpty()) throw CliFailure("$dir: no *.jsonl files")
        val cases = files.flatMap(::loadFile)
        val repeated = cases.groupBy { it.id }.filterValues { it.size > 1 }.keys
        if (repeated.isNotEmpty()) throw CliFailure("repeated benchmark ids: ${repeated.joinToString()}")
        return cases
    }

    private fun loadFile(file: Path): List<BenchCase> = file.readLines().mapIndexedNotNull { index, text ->
        if (text.isBlank()) return@mapIndexedNotNull null
        try {
            parse(text, file.name, index + 1)
        } catch (e: SerializationException) {
            throw CliFailure("${file.name}:${index + 1}: invalid JSON (${e.message?.lineSequence()?.first()})")
        } catch (e: IllegalArgumentException) {
            throw CliFailure("${file.name}:${index + 1}: ${e.message}")
        }
    }

    /** Parses one line. Throws [IllegalArgumentException] when a required key is missing or malformed. */
    fun parse(text: String, file: String = "", line: Int = 0): BenchCase {
        val obj = Json.parseToJsonElement(text) as? JsonObject ?: throw IllegalArgumentException("not a JSON object")
        val id = obj.string("id") ?: throw IllegalArgumentException("missing 'id'")
        val utterance = obj.string("text") ?: throw IllegalArgumentException("$id: missing 'text'")
        val tags = (obj["tags"] as? JsonArray)?.map { (it as? JsonPrimitive)?.content.orEmpty() }.orEmpty()
        val now = obj.string("now")?.let { parseNow(it) ?: throw IllegalArgumentException("$id: bad 'now' ($it)") }
        val planObj = obj["plan"] as? JsonObject
        val params = (obj["params"] as? JsonObject).orEmpty()
        return when {
            planObj != null -> BenchCase(
                id,
                utterance,
                BenchGroup.COMPOUND,
                plan = plan(planObj),
                now = now,
                tags = tags,
                file = file,
                line = line,
            )

            "tool" !in obj -> throw IllegalArgumentException("$id: needs 'tool' or 'plan'")

            obj["tool"] is JsonNull -> BenchCase(
                id,
                utterance,
                BenchGroup.OUT_OF_SCOPE,
                now = now,
                tags = tags,
                file = file,
                line = line,
            )

            else -> BenchCase(
                id,
                utterance,
                if (file == NOISY_FILE) BenchGroup.NOISY else BenchGroup.CORE,
                tool = obj.string("tool") ?: throw IllegalArgumentException("$id: 'tool' must be a string or null"),
                params = params,
                now = now,
                tags = tags,
                file = file,
                line = line,
            )
        }
    }

    private const val NOISY_FILE = "noisy.jsonl"

    /** Known files first, in the order of docs/nlu/evaluation.md §2; others after them by name. */
    private val FILE_ORDER = listOf("core.jsonl", NOISY_FILE, "oos.jsonl", "compound.jsonl")

    private fun plan(obj: JsonObject): PlanExpectation = PlanExpectation(
        kind = obj.string("kind"),
        trigger = obj.string("trigger"),
        conditions = (obj["conditions"] as? JsonArray)?.map { (it as JsonPrimitive).content }.orEmpty(),
        steps = (obj["steps"] as? JsonArray)?.map { (it as JsonPrimitive).content }.orEmpty(),
    )

    private fun parseNow(text: String): LocalDateTime? = try {
        if ('T' in text) LocalDateTime.parse(text) else LocalDate.parse(text).atTime(12, 0)
    } catch (_: DateTimeParseException) {
        null
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}

/**
 * Typing and speech-recognition noise (docs/nlu/evaluation.md §3), one variant per line, the same on every run:
 * a sound-alike letter (א/ע, כ/ח, ט/ת, ק/כ), a final letter written as a regular one, a missing space, or a
 * proclitic written apart ("ב סלון").
 */
object Noise {
    private val SOUND_ALIKE = mapOf('א' to 'ע', 'ע' to 'א', 'כ' to 'ח', 'ח' to 'כ', 'ט' to 'ת', 'ת' to 'ט', 'ק' to 'כ')
    private val FINALS = mapOf('ם' to 'מ', 'ן' to 'נ', 'ץ' to 'צ', 'ף' to 'פ', 'ך' to 'כ')
    private const val PROCLITICS = "בלמהוכש"
    private const val MIN_SPLIT_LENGTH = 4

    /** A noisy variant of [case] (NOISY, params dropped), or null when no noise applies to its text. */
    fun apply(case: BenchCase): BenchCase? {
        val random = Random(case.id.hashCode())
        val kinds = listOf(::soundAlike, ::finalLetter, ::missingSpace, ::detachedProclitic)
        val variants = kinds.mapNotNull { it(case.text, random) }.filter { it != case.text }
        val text = variants.randomOrNull(random) ?: return null
        return case.copy(id = "${case.id}~noise", text = text, group = BenchGroup.NOISY, params = emptyMap())
    }

    private fun soundAlike(text: String, random: Random): String? {
        val positions = text.indices.filter { text[it] in SOUND_ALIKE }
        val at = positions.randomOrNull(random) ?: return null
        return text.substring(0, at) + SOUND_ALIKE.getValue(text[at]) + text.substring(at + 1)
    }

    private fun finalLetter(text: String, random: Random): String? {
        val positions = text.indices.filter { text[it] in FINALS }
        val at = positions.randomOrNull(random) ?: return null
        return text.substring(0, at) + FINALS.getValue(text[at]) + text.substring(at + 1)
    }

    private fun missingSpace(text: String, random: Random): String? {
        val positions = text.indices.filter { text[it] == ' ' && it > 0 && it < text.length - 1 }
        val at = positions.randomOrNull(random) ?: return null
        return text.removeRange(at, at + 1)
    }

    private fun detachedProclitic(text: String, random: Random): String? {
        val words = text.split(' ')
        val candidates = words.indices.filter { words[it].length >= MIN_SPLIT_LENGTH && words[it][0] in PROCLITICS }
        val at = candidates.randomOrNull(random) ?: return null
        val word = words[at]
        return (words.take(at) + "${word[0]} ${word.substring(1)}" + words.drop(at + 1)).joinToString(" ")
    }
}

/**
 * Scores benchmark lines against a recognizer, the way the assistant decides (docs/nlu/evaluation.md §4):
 * a single request picks the best tool at or above the suggest threshold; an out-of-scope line is correct when it
 * would not be executed (below the execute threshold, or a margin too small to run without asking); a compound line
 * is correct when the plan's kind, trigger, conditions and steps match.
 */
class BenchRunner(
    private val recognizer: Recognizer,
    private val registry: SkillRegistry,
    private val config: NluConfig = NluConfig(),
    /** The apps the benchmark's phone has installed ([Project.installedApps]). */
    private val apps: InstalledApps = InstalledApps.NONE,
    /** Other names the benchmark's phone knows ([Project.knownNames]). */
    private val known: Map<String, InstalledApps> = emptyMap(),
) {
    private val zmanim = PlaceZmanim(ZmanimPlaces.JERUSALEM)

    fun run(cases: List<BenchCase>): List<CaseResult> {
        cases.take(WARM_UP).forEach { runCatching { evaluate(it) } }
        return cases.map(::evaluate)
    }

    fun evaluate(case: BenchCase): CaseResult {
        val start = System.nanoTime()
        val result = try {
            when (case.group) {
                BenchGroup.COMPOUND -> compound(case)
                else -> single(case)
            }
        } catch (e: Exception) {
            CaseResult(case, reason = "recognizer error: ${e.message ?: e::class.simpleName}")
        }
        return result.copy(nanos = System.nanoTime() - start)
    }

    /**
     * What the assistant does with each single request of [results], with [guesser] or without it: the tool that the
     * line expects (null when none), and the decision.
     */
    fun decide(results: List<CaseResult>, guesser: ToolGuesser?): List<Pair<String?, Decision>> {
        val decisions = Decisions(recognizer, registry, config, guesser)
        return results.map {
            it.case.tool to decisions.decide(it.case.text, it.readings, context(it.case, SINGLE_KINDS))
        }
    }

    /** How well [guesser] finds the free texts that [cases] expect, by type. */
    fun values(cases: List<BenchCase>, guesser: ToolGuesser): Map<SlotType, ValueShares> {
        val slots = registry.intentSpecs().associate { it.toolId to ValueLine.slots(it.slots) }
        return ValueLine.TYPES.associateWith { type ->
            val asked = cases.mapNotNull { case ->
                slots[case.tool]?.get(type)?.takeIf { it in case.params }?.let {
                    case to
                        it
                }
            }
            val misses = ArrayList<String>()
            var none = 0
            val right = asked.count { (case, slot) ->
                val read = recognizer.readAs(case.tool!!, case.text, context(case, SINGLE_KINDS), guesser)
                val got = read?.let { ParamValues.toJson(it.params)[slot] }
                val expected = case.params.getValue(slot)
                val spec = registry.tool(case.tool)?.tool?.params?.get(slot)
                val found = got != null &&
                    ParamValues.matches(expected, got, spec?.type, case.now ?: PackTester.DEFAULT_NOW)
                if (got == null) none++
                if (!found) {
                    misses += "${case.id} \"${case.text}\": expected ${CanonicalJson.encode(expected)}, " +
                        "got ${got?.let(CanonicalJson::encode) ?: "nothing"}"
                }
                found
            }
            ValueShares(asked.size, right, asked.size - right - none, misses)
        }.filterValues { it.lines > 0 }
    }

    private fun context(case: BenchCase, kinds: Set<IntentKind>?) = RecognitionContext(
        case.now ?: PackTester.DEFAULT_NOW,
        kinds = kinds,
        maxResults = MAX_RESULTS,
        apps = apps,
        known = known,
        zmanim = zmanim,
    )

    private fun single(case: BenchCase): CaseResult {
        val results = recognizer.recognize(case.text, context(case, SINGLE_KINDS)).sortedByDescending { it.score }
        val top = results.firstOrNull()
        val predicted = top?.takeIf { it.score >= config.suggestThreshold }
        val runnerUp = results.drop(1).firstOrNull { it.toolId != top?.toolId }
        val executed = top != null && config.isClearWinner(top, runnerUp)
        val base = CaseResult(
            case,
            predicted = predicted?.toolId,
            score = top?.score,
            executed = executed,
            actual = top?.let(PackTester::describe),
            readings = results,
        )
        if (case.group == BenchGroup.OUT_OF_SCOPE) {
            return base.copy(correct = !executed, reason = if (executed) "executed ${top?.toolId}" else null)
        }
        val expected = case.tool!!
        if (predicted?.toolId != expected) {
            val reason = when {
                registry.tool(expected) == null -> "no installed pack defines $expected"

                top == null -> "nothing was recognized"

                predicted == null -> "nothing scored ${config.suggestThreshold} or more"

                else -> {
                    val rank = results.indexOfFirst { it.toolId == expected }
                    if (rank > 0) "expected $expected (ranked #${rank + 1})" else "expected $expected"
                }
            }
            return base.copy(slotFalseNegatives = case.params.size, reason = reason)
        }
        val slots = slots(case, predicted)
        val exact = slots.falsePositives == 0 && slots.falseNegatives == 0
        return base.copy(
            correct = true,
            exact = exact,
            slotTruePositives = slots.truePositives,
            slotFalsePositives = slots.falsePositives,
            slotFalseNegatives = slots.falseNegatives,
            reason = slots.problems.takeIf { it.isNotEmpty() }?.joinToString("; "),
        )
    }

    private class Slots(
        val truePositives: Int,
        val falsePositives: Int,
        val falseNegatives: Int,
        val problems: List<String>,
    )

    /** Only the expected keys count: a wrong value is a false positive and a false negative, a missing one a miss. */
    private fun slots(case: BenchCase, found: Interpretation): Slots {
        val tool = registry.tool(found.toolId)?.tool
        val actual = ParamValues.toJson(found.params)
        var truePositives = 0
        var falsePositives = 0
        var falseNegatives = 0
        val problems = ArrayList<String>()
        for ((name, expected) in case.params) {
            val spec = tool?.params?.get(name)
            val got = actual[name] ?: spec?.default
            when {
                got == null -> {
                    falseNegatives++
                    problems += "param '$name': expected ${CanonicalJson.encode(expected)}, got nothing"
                }

                ParamValues.matches(expected, got, spec?.type, case.now ?: PackTester.DEFAULT_NOW) -> truePositives++

                else -> {
                    falsePositives++
                    falseNegatives++
                    problems +=
                        "param '$name': expected ${CanonicalJson.encode(expected)}, got ${CanonicalJson.encode(got)}"
                }
            }
        }
        return Slots(truePositives, falsePositives, falseNegatives, problems)
    }

    private fun compound(case: BenchCase): CaseResult {
        val plan = case.plan!!
        val context = context(case, kinds = null)
        val compound: CompoundInterpretation? = recognizer.recognizeCompound(case.text, context)
        if (compound == null) {
            // A one-step plan can be a single request.
            val single = plan.trigger == null && plan.conditions.isEmpty() && plan.steps.size == 1 &&
                (plan.kind == null || plan.kind == "immediate")
            val top = if (single) {
                recognizer.recognize(case.text, context(case, SINGLE_KINDS)).maxByOrNull { it.score }
            } else {
                null
            }
            val ok = top != null && top.toolId == plan.steps.single() && top.score >= config.suggestThreshold
            return CaseResult(
                case,
                predicted = top?.toolId,
                score = top?.score,
                correct = ok,
                actual = top?.let(PackTester::describe) ?: "not split",
                reason = if (ok) null else "expected a compound request, but it was not split",
            )
        }
        val problems = ArrayList<String>()
        val kind = compound.kind.name.lowercase()
        if (plan.kind != null && plan.kind != kind) problems += "kind: expected ${plan.kind}, got $kind"
        val trigger = compound.trigger?.toolId
        if (plan.trigger != trigger) problems += "trigger: expected ${plan.trigger ?: "none"}, got ${trigger ?: "none"}"
        val conditions = compound.conditions.map(PackTester::condition)
        if (plan.conditions != conditions) problems += "conditions: expected ${plan.conditions}, got $conditions"
        val steps = compound.steps.map { it.toolId }
        if (plan.steps != steps) problems += "steps: expected ${plan.steps}, got $steps"
        if (compound.score < config.suggestThreshold) {
            problems += "score ${"%.2f".format(compound.score)} is below ${config.suggestThreshold}"
        }
        return CaseResult(
            case,
            score = compound.score,
            correct = problems.isEmpty(),
            actual = PackTester.describe(compound),
            reason = problems.takeIf { it.isNotEmpty() }?.joinToString("; "),
        )
    }

    private companion object {
        val SINGLE_KINDS = setOf(IntentKind.ACTION, IntentKind.QUERY)
        const val MAX_RESULTS = 5
        const val WARM_UP = 20
    }
}
