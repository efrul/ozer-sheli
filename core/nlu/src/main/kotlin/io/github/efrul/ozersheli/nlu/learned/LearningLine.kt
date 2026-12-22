package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import java.io.IOException
import java.io.Reader
import java.io.Writer
import kotlin.math.max
import kotlin.math.sqrt

/** A request, and the tool that answers it or [ToolNet.NONE]. */
data class LearningLine(val text: String, val tool: String) {
    companion object {
        /** Writes [lines] one in a row, the tool and the normalized request, for [readAll]. */
        fun writeAll(lines: List<LearningLine>, out: Writer) {
            for ((text, tool) in lines) out.write("$tool\t${HebrewNormalizer.normalize(text).text}\n")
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

/** A tool with fewer lines counts as one with this many. */
private const val FEW = 40

/** The requests that no tool answers are of more kinds than those of any tool. */
private const val NONE_TIMES = 2.0

/**
 * How much each line counts; together they count 1. A tool counts by the root of the number of its lines: when every line
 * counts the same, a tool with a thousand lines pushes aside a tool that has only the ten of its pack.
 */
internal fun List<LearningLine>.shares(): DoubleArray {
    val each = groupingBy { it.tool }.eachCount().mapValues { (tool, count) ->
        sqrt(max(count, FEW).toDouble()) / count * if (tool == ToolNet.NONE) NONE_TIMES else 1.0
    }
    val sum = sumOf { each.getValue(it.tool) }
    return DoubleArray(size) { each.getValue(this[it].tool) / sum }
}
