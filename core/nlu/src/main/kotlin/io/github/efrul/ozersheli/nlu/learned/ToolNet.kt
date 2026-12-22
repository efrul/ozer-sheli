package io.github.efrul.ozersheli.nlu.learned

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.exp

/**
 * What the layer learned when the app was built: a small network (docs/nlu/learned-layer.md §3). The numbers of a request
 * ([Letters]) make the [WIDTH] numbers of a middle layer, and these make a score for each of [tools]. Some of them are not
 * tools but requests that no tool answers: [NONE], and its topics ([isNone]).
 *
 * About 2.1 MB. Immutable.
 */
class ToolNet internal constructor(val tools: List<String>, private val middle: Weights, private val output: Weights) {
    init {
        require(middle.size == WIDTH && output.size == tools.size) { "weights of another network" }
    }

    /** The middle layer: what is alike in requests that mean the same. A number below zero counts as zero. */
    internal fun middle(request: LetterVector): FloatArray {
        val sums = FloatArray(WIDTH)
        for (i in request.places.indices) middle.add(request.places[i].toInt(), request.values[i], sums)
        middle.finish(sums)
        for (i in sums.indices) if (sums[i] < 0) sums[i] = 0f
        return sums
    }

    /** The scores of [tools], in their order, for a request whose middle layer is [middle]. */
    internal fun scores(middle: FloatArray): FloatArray {
        val sums = FloatArray(tools.size)
        for (i in middle.indices) if (middle[i] > 0) output.add(i, middle[i], sums)
        return output.finish(sums)
    }

    @Throws(IOException::class)
    fun write(out: OutputStream) {
        val data = DataOutputStream(out)
        data.writeInt(MAGIC)
        data.writeInt(tools.size)
        for (tool in tools) data.writeUTF(tool)
        middle.write(data)
        output.write(data)
        data.flush()
    }

    companion object {
        /** The row of the requests that no tool answers. */
        const val NONE = "none"

        /**
         * What the row of a topic starts with: requests of one kind that no tool answers yet, as "none/coffee". A tool
         * that is added to the phone takes its topic over ([AddedLearner]).
         */
        private const val TOPIC = "$NONE/"

        /** The size of the middle layer. */
        const val WIDTH = 128

        /** "OZN" and the version of the layout and of [Letters]: a network of another version is not read. */
        private const val MAGIC = 0x4F5A4E01
        internal const val MOST_TOOLS = 10_000

        internal fun isTopic(tool: String): Boolean = tool.startsWith(TOPIC)

        /** Whether [tool] stands for requests that no tool answers: [NONE], or one of its topics. */
        fun isNone(tool: String): Boolean = tool == NONE || isTopic(tool)

        /** Reads what [write] wrote. Throws [IOException] when it is not a network, or one of another version. */
        @Throws(IOException::class)
        fun read(input: InputStream): ToolNet {
            val data = DataInputStream(input)
            if (data.readInt() != MAGIC) throw IOException("not a network of this version")
            val count = data.readInt()
            if (count !in 1..MOST_TOOLS) throw IOException("a network of $count tools")
            val tools = List(count) { data.readUTF() }
            return ToolNet(tools, Weights.read(data, Letters.SIZE, WIDTH), Weights.read(data, WIDTH, count))
        }
    }
}

/** How likely each row is by its score, next to the others: together they are 1. */
internal fun likely(scores: FloatArray): DoubleArray {
    val top = scores.max()
    val shares = DoubleArray(scores.size) { exp((scores[it] - top).toDouble()) }
    val total = shares.sum()
    return DoubleArray(scores.size) { shares[it] / total }
}

/** The one score that is worth all of [scores] together: log of the sum of exp(score). */
internal fun logSumExp(scores: FloatArray): Double {
    val top = scores.max()
    return top + StrictMath.log(scores.sumOf { StrictMath.exp((it - top).toDouble()) })
}
