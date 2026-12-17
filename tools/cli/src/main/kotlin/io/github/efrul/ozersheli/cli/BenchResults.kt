package io.github.efrul.ozersheli.cli

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToLong

/**
 * Benchmark metrics in percent (0–100, one decimal), null when no line measures them (docs/nlu/evaluation.md §4).
 *
 * @property intent CORE lines with the right tool.
 * @property slotF1 F1 of the expected params of CORE lines (only the keys a line lists).
 * @property exact CORE lines with the right tool and every expected param.
 * @property rejection OUT_OF_SCOPE lines that would not be executed.
 * @property plans COMPOUND lines with the right plan, without `future` lines.
 * @property futurePlans COMPOUND lines tagged `future`: reported, never scored or compared.
 * @property noisyIntent NOISY lines with the right tool.
 */
data class BenchMetrics(
    val intent: Double? = null,
    val slotF1: Double? = null,
    val exact: Double? = null,
    val rejection: Double? = null,
    val plans: Double? = null,
    val futurePlans: Double? = null,
    val noisyIntent: Double? = null,
    val latencyP50Ms: Double? = null,
    val latencyP95Ms: Double? = null,
) {
    /** The metrics a baseline is compared on, by JSON name. Latency depends on the machine and is not compared. */
    fun scored(): Map<String, Double?> = mapOf(
        "intent" to intent,
        "slotF1" to slotF1,
        "exact" to exact,
        "rejection" to rejection,
        "plans" to plans,
        "noisyIntent" to noisyIntent,
    )

    fun toJson(): JsonObject = buildJsonObject {
        (
            scored() + mapOf(
                "futurePlans" to futurePlans,
                "latencyP50Ms" to latencyP50Ms,
                "latencyP95Ms" to latencyP95Ms,
            )
            ).forEach { (name, value) -> put(name, value?.let(::JsonPrimitive) ?: JsonNull) }
    }
}

/** One intent (a tool, or [BenchResults.OUT_OF_SCOPE] for rejection): lines and accuracy in percent. */
data class IntentScore(val lines: Int, val accuracy: Double, val exact: Double? = null)

/** One tag: lines and the metrics of its lines, in percent; null where the tag has no line of that kind. */
data class TagScore(
    val lines: Int,
    val intent: Double? = null,
    val exact: Double? = null,
    val rejection: Double? = null,
    val plans: Double? = null,
)

/** A metric or intent that dropped by more than [BenchResults.ALLOWED_DROP] points. */
data class Regression(val name: String, val baseline: Double, val current: Double) {
    fun format(): String = "$name: ${percent(baseline)} → ${percent(current)}"
}

/** The results of a benchmark run: what `--out` writes and what `--baseline` reads (format `ozer-bench/1`). */
class BenchResults(
    val engine: String,
    val date: LocalDate,
    val data: String,
    val lines: Map<BenchGroup, Int>,
    val metrics: BenchMetrics,
    val intents: Map<String, IntentScore>,
    val tags: Map<String, TagScore>,
    val failures: List<CaseResult>,
) {
    /**
     * What dropped by more than one point against [baseline]: the scored metrics (when [metrics] is true) and every
     * intent both runs have. Lines tagged `future` are never part of it.
     */
    fun regressions(baseline: BenchResults, metrics: Boolean = true): List<Regression> {
        val found = ArrayList<Regression>()
        if (metrics) {
            val before = baseline.metrics.scored()
            for ((name, value) in this.metrics.scored()) {
                val old = before[name] ?: continue
                if (value != null && old - value > ALLOWED_DROP + EPSILON) found += Regression(name, old, value)
            }
        }
        for ((name, score) in intents) {
            val old = baseline.intents[name] ?: continue
            if (old.accuracy - score.accuracy > ALLOWED_DROP + EPSILON) {
                found += Regression("intent $name", old.accuracy, score.accuracy)
            }
        }
        return found
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("format", FORMAT)
        put("engine", engine)
        put("date", date.toString())
        put("data", data)
        put("lines", JsonObject(BenchGroup.entries.associate { key(it) to JsonPrimitive(lines[it] ?: 0) }))
        put("metrics", metrics.toJson())
        put(
            "intents",
            JsonObject(
                intents.mapValues { (_, score) ->
                    buildJsonObject {
                        put("lines", score.lines)
                        put("accuracy", score.accuracy)
                        score.exact?.let { put("exact", it) }
                    }
                },
            ),
        )
        put(
            "tags",
            JsonObject(
                tags.mapValues { (_, score) ->
                    buildJsonObject {
                        put("lines", score.lines)
                        score.intent?.let { put("intent", it) }
                        score.exact?.let { put("exact", it) }
                        score.rejection?.let { put("rejection", it) }
                        score.plans?.let { put("plans", it) }
                    }
                },
            ),
        )
        put(
            "failures",
            JsonArray(
                failures.map { result ->
                    buildJsonObject {
                        put("id", result.case.id)
                        put("text", result.case.text)
                        put("expected", expected(result.case))
                        put("got", result.actual ?: "nothing")
                        result.reason?.let { put("reason", it) }
                    }
                },
            ),
        )
    }

    companion object {
        const val FORMAT = "ozer-bench/1"

        /** The intent row of out-of-scope lines; its accuracy is the rejection rate. */
        const val OUT_OF_SCOPE = "(out-of-scope)"

        /** A drop of more than one point blocks a PR (docs/dev/testing.md). */
        const val ALLOWED_DROP = 1.0
        private const val EPSILON = 1e-9

        /** Sums up [results]. */
        fun of(results: List<CaseResult>, engine: String, date: LocalDate, data: String): BenchResults {
            val core = results.filter { it.case.group == BenchGroup.CORE }
            val outOfScope = results.filter { it.case.group == BenchGroup.OUT_OF_SCOPE }
            val compound = results.filter { it.case.group == BenchGroup.COMPOUND }
            val noisy = results.filter { it.case.group == BenchGroup.NOISY }
            val (future, scoredPlans) = compound.partition { it.case.isFuture }
            val truePositives = core.sumOf { it.slotTruePositives }
            val errors = core.sumOf { it.slotFalsePositives + it.slotFalseNegatives }
            val latencies = results.filter { it.case.group != BenchGroup.COMPOUND }.map { it.nanos }.sorted()
            val slotF1 = (2 * truePositives + errors).takeIf { it > 0 }?.let { round(200.0 * truePositives / it) }
            val metrics = BenchMetrics(
                intent = share(core) { it.correct },
                slotF1 = slotF1,
                exact = share(core) { it.exact },
                rejection = share(outOfScope) { it.correct },
                plans = share(scoredPlans) { it.correct },
                futurePlans = share(future) { it.correct },
                noisyIntent = share(noisy) { it.correct },
                latencyP50Ms = percentile(latencies, P50),
                latencyP95Ms = percentile(latencies, P95),
            )
            val intents = core.groupBy { it.case.tool!! }.toSortedMap().mapValues { (_, lines) ->
                IntentScore(lines.size, share(lines) { it.correct }!!, share(lines) { it.exact })
            } + listOfNotNull(
                share(outOfScope) { it.correct }?.let { OUT_OF_SCOPE to IntentScore(outOfScope.size, it) },
            )
            val tagged = results.filter { it.case.group != BenchGroup.NOISY }
            val tags = tagged.flatMap { result -> result.case.tags.map { it to result } }
                .groupBy({ it.first }, { it.second })
                .toSortedMap()
                .mapValues { (_, lines) ->
                    val coreLines = lines.filter { it.case.group == BenchGroup.CORE }
                    TagScore(
                        lines = lines.size,
                        intent = share(coreLines) { it.correct },
                        exact = share(coreLines) { it.exact },
                        rejection = share(lines.filter { it.case.group == BenchGroup.OUT_OF_SCOPE }) { it.correct },
                        plans = share(lines.filter { it.case.group == BenchGroup.COMPOUND }) { it.correct },
                    )
                }
            val failures = results.filter { !it.correct || (it.case.group == BenchGroup.CORE && !it.exact) }
            return BenchResults(
                engine = engine,
                date = date,
                data = data,
                lines = BenchGroup.entries.associateWith { group -> results.count { it.case.group == group } },
                metrics = metrics,
                intents = intents,
                tags = tags,
                failures = failures,
            )
        }

        /**
         * Reads results written by [toJson] (a baseline). Only `metrics` and `intents` are needed.
         * Throws [IllegalArgumentException] when the text is not such a document.
         */
        fun parse(text: String): BenchResults {
            val root = try {
                Json.parseToJsonElement(text) as? JsonObject
            } catch (e: SerializationException) {
                throw IllegalArgumentException("invalid JSON (${e.message?.lineSequence()?.first()})", e)
            } ?: throw IllegalArgumentException("not a JSON object")
            val format = (root["format"] as? JsonPrimitive)?.content
            require(format == FORMAT) { "expected \"format\": \"$FORMAT\", found ${format ?: "none"}" }
            val metrics = root["metrics"] as? JsonObject ?: throw IllegalArgumentException("no \"metrics\"")
            fun metric(name: String): Double? = (metrics[name] as? JsonPrimitive)?.doubleOrNull
            val intents = (root["intents"] as? JsonObject).orEmpty().mapValues { (name, value) ->
                val obj = value as? JsonObject ?: throw IllegalArgumentException("intent $name is not an object")
                IntentScore(
                    lines = (obj["lines"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0,
                    accuracy = (obj["accuracy"] as? JsonPrimitive)?.doubleOrNull
                        ?: throw IllegalArgumentException("intent $name has no accuracy"),
                    exact = (obj["exact"] as? JsonPrimitive)?.doubleOrNull,
                )
            }
            return BenchResults(
                engine = (root["engine"] as? JsonPrimitive)?.content.orEmpty(),
                date =
                (root["date"] as? JsonPrimitive)?.content?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    ?: LocalDate.MIN,
                data = (root["data"] as? JsonPrimitive)?.content.orEmpty(),
                lines = emptyMap(),
                metrics = BenchMetrics(
                    intent = metric("intent"),
                    slotF1 = metric("slotF1"),
                    exact = metric("exact"),
                    rejection = metric("rejection"),
                    plans = metric("plans"),
                    futurePlans = metric("futurePlans"),
                    noisyIntent = metric("noisyIntent"),
                    latencyP50Ms = metric("latencyP50Ms"),
                    latencyP95Ms = metric("latencyP95Ms"),
                ),
                intents = intents,
                tags = emptyMap(),
                failures = emptyList(),
            )
        }

        /** The JSON name of a group: `core`, `outOfScope`, `compound`, `noisy`. */
        fun key(group: BenchGroup): String = when (group) {
            BenchGroup.CORE -> "core"
            BenchGroup.OUT_OF_SCOPE -> "outOfScope"
            BenchGroup.COMPOUND -> "compound"
            BenchGroup.NOISY -> "noisy"
        }

        /** What a line expects, for reports. */
        fun expected(case: BenchCase): String = when (case.group) {
            BenchGroup.OUT_OF_SCOPE -> "not executed"

            BenchGroup.COMPOUND -> case.plan!!.let { plan ->
                buildString {
                    append(plan.kind ?: "plan")
                    plan.trigger?.let { append(", when ").append(it) }
                    plan.conditions.forEach { append(", if ").append(it) }
                    append(": ").append(plan.steps.joinToString(" → "))
                }
            }

            else -> case.tool!!
        }

        private fun share(lines: List<CaseResult>, ok: (CaseResult) -> Boolean): Double? =
            if (lines.isEmpty()) null else round(100.0 * lines.count(ok) / lines.size)

        private const val P50 = 0.50
        private const val P95 = 0.95

        /** Nearest-rank percentile in milliseconds, two decimals. */
        private fun percentile(sortedNanos: List<Long>, p: Double): Double? {
            if (sortedNanos.isEmpty()) return null
            val rank = ceil(p * sortedNanos.size).toInt().coerceIn(1, sortedNanos.size)
            return (sortedNanos[rank - 1] / 10_000.0).roundToLong() / 100.0
        }

        private fun round(value: Double): Double = (value * 10).roundToLong() / 10.0
    }
}

/** `92.5%`. */
fun percent(value: Double?): String = if (value == null) "–" else String.format(Locale.ROOT, "%.1f%%", value)
