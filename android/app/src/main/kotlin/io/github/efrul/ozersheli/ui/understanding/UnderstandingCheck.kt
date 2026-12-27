package io.github.efrul.ozersheli.ui.understanding

import io.github.efrul.ozersheli.engine.Meaning
import kotlin.math.ceil

/**
 * A request of the built-in test and what it is for: [tools] is empty when no tool does it, and has those of its steps
 * when it asks for [several] things.
 */
data class CheckCase(val text: String, val tools: List<String>, val several: Boolean = false) {
    /** How well the assistant understood it, when it would do what [meaning] says. */
    fun mark(meaning: Meaning?): CheckMark {
        val readings = meaning?.readings.orEmpty().map { it.toolId }
        val does = meaning?.does ?: Meaning.Does.ASK
        return when {
            tools.isEmpty() -> if (does == Meaning.Does.ASK) CheckMark.RIGHT else CheckMark.WRONG
            several && does == Meaning.Does.SEVERAL && readings.containsAll(tools) -> CheckMark.RIGHT
            !several && does == Meaning.Does.RUN && readings.first() == tools.single() -> CheckMark.RIGHT
            does != Meaning.Does.ASK -> CheckMark.WRONG
            readings.any { it in tools } -> CheckMark.ASKED
            else -> CheckMark.MISSED
        }
    }

    companion object {
        /** What the build wrote from the benchmark (`PrepareAssets.check` in tools:cli). */
        const val ASSET = "nlu/check.tsv"

        /** Reads [ASSET]. A line that is not one of its is left out. */
        fun parse(text: String): List<CheckCase> = text.lines().mapNotNull { line ->
            val (request, meant) = line.split('\t').takeIf { it.size == 2 && it[0].isNotBlank() }
                ?: return@mapNotNull null
            val tools = meant.removePrefix("+").split(',').filter { it.isNotEmpty() }
            CheckCase(request, tools, several = meant.startsWith("+"))
        }
    }
}

/** What came of one request of the test. */
enum class CheckMark {
    /** What was meant is done; for what no tool does, nothing is done. */
    RIGHT,

    /** "התכוונתם ל…?" is asked, and what was meant is among the answers. */
    ASKED,

    /** Not understood, or only other things are offered. */
    MISSED,

    /** Something else would be done. */
    WRONG,
}

/** A request that was not simply [CheckMark.RIGHT]: [meant] is the name of what it is for, null for nothing. */
data class CheckMiss(val text: String, val mark: CheckMark, val meant: String?, val got: Meaning?)

/** How the test went: how many requests got each mark, how long one takes, and [misses], the worst first. */
data class CheckResult(
    val counts: Map<CheckMark, Int>,
    /** Half of the requests take no longer than this, in milliseconds. */
    val usualMillis: Int,
    /** 19 of 20 requests take no longer than this. */
    val longMillis: Int,
    val misses: List<CheckMiss>,
) {
    val total: Int get() = counts.values.sum()

    fun count(mark: CheckMark): Int = counts[mark] ?: 0

    /** The share of [mark] in percents. 100 is only for all of them, and 0 only for none. */
    fun percent(mark: CheckMark): Int {
        val count = count(mark)
        return when {
            count == 0 -> 0
            count == total -> PERCENTS
            else -> Math.round(count * PERCENTS.toFloat() / total).coerceIn(1, PERCENTS - 1)
        }
    }

    companion object {
        private const val PERCENTS = 100

        /** The result of requests with these [marks], which took [nanos] each. */
        fun of(marks: List<CheckMark>, nanos: List<Long>, misses: List<CheckMiss>): CheckResult {
            val sorted = nanos.sorted()
            fun millis(share: Double): Int {
                val at = (ceil(share * sorted.size).toInt() - 1).coerceAtLeast(0)
                return ceil((sorted.getOrNull(at) ?: 0L) / NANOS_IN_MILLI).toInt()
            }
            return CheckResult(
                counts = marks.groupingBy { it }.eachCount(),
                usualMillis = millis(0.5),
                longMillis = millis(0.95),
                misses = misses.sortedByDescending { it.mark },
            )
        }

        private const val NANOS_IN_MILLI = 1_000_000.0
    }
}
