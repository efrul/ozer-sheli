package io.github.efrul.ozersheli.nlu.learned

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.sqrt

/**
 * Tools that the phone learned by itself, from the packs that were added to it (docs/nlu/learned-layer.md §3): a score
 * for each of [tools], to stand next to those of the [ToolNet] that they were learned with. It reads the letters of the
 * request and the middle layer of the network. About 16 KB for a tool. Immutable.
 *
 * @property topics for each of [tools], the topics of the network that it took over ([TakenTopics]): mostly one, or none.
 */
class AddedTools internal constructor(
    val tools: List<String>,
    internal val topics: List<List<String>>,
    private val weights: Weights,
) {
    init {
        require(weights.size == tools.size && topics.size == tools.size) { "weights of other tools" }
    }

    /**
     * The scores of [tools], in their order, for a [request] whose middle layer is [middle]. Those that took topics over
     * get their score on top.
     */
    internal fun scores(request: LetterVector, middle: FloatArray): FloatArray {
        val sums = FloatArray(tools.size)
        forEachNumber(request, middle) { place, value -> weights.add(place, value, sums) }
        return weights.finish(sums)
    }

    @Throws(IOException::class)
    fun write(out: OutputStream) {
        val data = DataOutputStream(out)
        data.writeInt(MAGIC)
        data.writeInt(tools.size)
        for (tool in tools) data.writeUTF(tool)
        for (taken in topics) {
            data.writeInt(taken.size)
            for (topic in taken) data.writeUTF(topic)
        }
        weights.write(data)
        data.flush()
    }

    companion object {
        /** How many numbers the scores are made of. */
        internal const val PLACES = Letters.SIZE + ToolNet.WIDTH

        /** "OZA" and the version of the layout. */
        private const val MAGIC = 0x4F5A4101

        /** Reads what [write] wrote. Throws [IOException] when it is something else. */
        @Throws(IOException::class)
        fun read(input: InputStream): AddedTools {
            val data = DataInputStream(input)
            if (data.readInt() != MAGIC) throw IOException("not added tools of this version")
            val count = data.readInt()
            if (count !in 1..ToolNet.MOST_TOOLS) throw IOException("$count added tools")
            val tools = List(count) { data.readUTF() }
            val topics = List(count) {
                val taken = data.readInt()
                if (taken !in 0..ToolNet.MOST_TOOLS) throw IOException("$taken topics of a tool")
                List(taken) { data.readUTF() }
            }
            return AddedTools(tools, topics, Weights.read(data, PLACES, count))
        }

        /** The numbers that are not zero, by place: the letters, and after them the middle layer at length 1. */
        internal inline fun forEachNumber(
            request: LetterVector,
            middle: FloatArray,
            action: (place: Int, value: Float) -> Unit,
        ) {
            for (i in request.places.indices) action(request.places[i].toInt(), request.values[i])
            var squares = 0f
            for (value in middle) squares += value * value
            if (squares == 0f) return
            val length = sqrt(squares)
            for (i in middle.indices) if (middle[i] > 0) action(Letters.SIZE + i, middle[i] / length)
        }
    }
}

/**
 * The [topics] that each added tool took over in the network. Such a tool starts from what the network knows of its topics,
 * and they are no longer requests that no tool answers.
 */
internal class TakenTopics(net: ToolNet, topics: List<List<String>>) {
    private val rows = topics.map { taken -> taken.map(net.tools::indexOf).filter { it >= 0 } }

    /** The score that each added tool starts from, by the [scores] of the network, which are left without the topics. */
    fun takeFrom(scores: FloatArray): FloatArray {
        val starts = FloatArray(rows.size) { tool ->
            val taken = rows[tool]
            if (taken.isEmpty()) 0f else logSumExp(FloatArray(taken.size) { scores[taken[it]] }).toFloat()
        }
        for (taken in rows) for (row in taken) scores[row] = Float.NEGATIVE_INFINITY
        return starts
    }
}
