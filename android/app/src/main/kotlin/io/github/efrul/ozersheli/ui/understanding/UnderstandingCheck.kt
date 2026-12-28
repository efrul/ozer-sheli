package io.github.efrul.ozersheli.ui.understanding

import io.github.efrul.ozersheli.engine.Expected
import io.github.efrul.ozersheli.engine.Expected.Mark
import io.github.efrul.ozersheli.engine.Meaning
import kotlin.math.ceil

/** The requests of the built-in test, in [ASSET]. */
object CheckCases {
    /** What the build wrote from the benchmark (`PrepareAssets.check` in tools:cli). */
    const val ASSET = "nlu/check.tsv"

    /** Reads [ASSET]. A line that is not one of its is left out. */
    fun parse(text: String): List<Expected> = text.lines().mapNotNull { line ->
        val (request, meant) = line.split('\t').takeIf { it.size == 2 && it[0].isNotBlank() }
            ?: return@mapNotNull null
        val tools = meant.removePrefix("+").split(',').filter { it.isNotEmpty() }
        Expected(request, tools, several = meant.startsWith("+"))
    }
}

/** A request that was not simply [Mark.RIGHT]: [meant] is the name of what it is for, null for nothing. */
data class CheckMiss(val text: String, val mark: Mark, val meant: String?, val got: Meaning?)

/** How the test went: how many requests got each mark, how long one takes, and [misses], the worst first. */
data class CheckResult(
    val counts: Map<Mark, Int>,
    /** Half of the requests take no longer than this, in milliseconds. */
    val usualMillis: Int,
    /** 19 of 20 requests take no longer than this. */
    val longMillis: Int,
    val misses: List<CheckMiss>,
) {
    val total: Int get() = counts.values.sum()

    fun count(mark: Mark): Int = counts[mark] ?: 0

    /** The share of [mark] in percents. 100 is only for all of them, and 0 only for none. */
    fun percent(mark: Mark): Int {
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
        fun of(marks: List<Mark>, nanos: List<Long>, misses: List<CheckMiss>): CheckResult {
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
