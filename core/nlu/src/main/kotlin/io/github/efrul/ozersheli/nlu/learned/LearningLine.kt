package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import java.io.IOException
import java.io.Reader
import java.io.Writer
import kotlin.math.max
import kotlin.math.sqrt

/**
 * A request, and the tool that answers it, or what stands for no tool ([ToolNet.isNone]).
 *
 * @property heard whether a person asked it. Someone who writes requests for a tool knows what the tool is called.
 */
data class LearningLine(val text: String, val tool: String, val heard: Boolean = false) {
    companion object {
        /** Writes [lines] one in a row, the tool and the normalized request, for [readAll]. Who asked is not kept. */
        fun writeAll(lines: List<LearningLine>, out: Writer) {
            for (line in lines) out.write("${line.tool}\t${HebrewNormalizer.normalize(line.text).text}\n")
            out.flush()
        }

        /** Reads what [writeAll] wrote. Throws [IOException] when a row is something else. */
        @Throws(IOException::class)
        fun readAll(input: Reader): List<LearningLine> = input.buffered().lineSequence().mapTo(ArrayList()) { row ->
            val tab = row.indexOf('\t')
            if (tab < 1) throw IOException("no tool in '$row'")
            LearningLine(row.substring(tab + 1), row.substring(0, tab))
        }
    }
}

/**
 * The lines that a phone gets, to learn against them a tool that is added to it ([AddedLearner]): [FEW] of every tool, and
 * [FEW_OF_NONE] that no tool answers, spread evenly over all that it has. A new tool has only what its pack says, and
 * against every line of the others it loses more of its own requests than they lose to it. They are also a quarter of the
 * lines, so a pack is learned four times faster (docs/nlu/learned-layer.md §6).
 */
fun List<LearningLine>.few(): List<LearningLine> {
    val rows = map { it.withoutTopic().tool }
    val counts = rows.groupingBy { it }.eachCount()
    val seen = HashMap<String, Int>()
    return filterIndexed { line, _ ->
        val row = rows[line]
        val count = counts.getValue(row)
        val kept = minOf(count, if (row == ToolNet.NONE) FEW_OF_NONE else FEW)
        val before = seen.merge(row, 1, Int::plus)!! - 1
        (before + 1) * kept / count > before * kept / count
    }
}

/** The line as one of [ToolNet.NONE], when it is of one of its topics. */
internal fun LearningLine.withoutTopic(): LearningLine = if (ToolNet.isTopic(tool)) copy(tool = ToolNet.NONE) else this

/** A tool with fewer lines counts as one with this many. */
private const val FEW = 40
private const val FEW_OF_NONE = 400

/** The requests that no tool answers are of more kinds than those of any tool. */
private const val NONE_TIMES = 2.0

/** What a tool that no person was heard asking for gets, when others were. */
private const val UNHEARD = 1.0

/**
 * How much a tool counts: by the root of the number of its lines. When every line counts the same, a tool with a thousand
 * lines pushes aside a tool that has only the ten of its pack.
 */
private fun weight(lines: Int): Double = sqrt(max(lines, FEW).toDouble())

/** How much each line counts; together they count 1. */
internal fun List<LearningLine>.shares(): DoubleArray {
    val each = groupingBy { it.tool }.eachCount().mapValues { (tool, count) ->
        weight(count) / count * if (tool == ToolNet.NONE) NONE_TIMES else 1.0
    }
    val sum = sumOf { each.getValue(it.tool) }
    return DoubleArray(size) { each.getValue(this[it].tool) / sum }
}

/**
 * What the score of each of [tools] is raised by, once the network has learned these lines.
 *
 * It learned from them also how common each tool is, but that is how many lines were found for it, and not how often it
 * is asked for: this is taken back. And people do not talk as the lines that were written for a tool, so a tool with none
 * of theirs would lose its requests to those that have some ([LearningLine.heard]): it gets [UNHEARD] more.
 */
internal fun List<LearningLine>.raises(tools: List<String>): FloatArray {
    val weights = groupingBy { it.tool }.eachCount().mapValues { (_, count) -> weight(count) }
    val most = weights.values.max()
    val heard = filter { it.heard }.mapTo(HashSet()) { it.tool }
    return FloatArray(tools.size) {
        val tool = tools[it]
        val common = StrictMath.log(weights.getValue(tool) / most)
        when {
            ToolNet.isNone(tool) -> 0f
            heard.isEmpty() || tool in heard -> -common.toFloat()
            else -> (UNHEARD - common).toFloat()
        }
    }
}
