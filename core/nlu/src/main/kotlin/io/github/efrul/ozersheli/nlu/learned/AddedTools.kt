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
 */
class AddedTools internal constructor(val tools: List<String>, private val weights: Weights) {
    init {
        require(weights.size == tools.size) { "weights of other tools" }
    }

    /** The scores of [tools], in their order, for a [request] whose middle layer is [middle]. */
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
            return AddedTools(tools, Weights.read(data, PLACES, count))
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
