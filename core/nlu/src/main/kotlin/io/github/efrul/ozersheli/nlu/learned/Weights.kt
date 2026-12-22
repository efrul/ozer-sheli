package io.github.efrul.ozersheli.nlu.learned

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Learned weights from a list of numbers to another: each number of the second is the sum of the first, each times its
 * weight, and a bias. The weights are whole numbers of 8 bits, with a scale for each number of the second list.
 *
 * @param bytes by place in the first list, and inside a place by place in the second: a request has only a few dozen
 *   numbers that are not zero, and each of them reads one run of bytes.
 */
internal class Weights private constructor(
    private val bytes: ByteArray,
    private val scales: FloatArray,
    private val biases: FloatArray,
) {
    val size: Int get() = scales.size

    /** Adds the part of [value], the number at [place], to [sums]. After the last one comes [finish]. */
    fun add(place: Int, value: Float, sums: FloatArray) {
        val from = place * sums.size
        for (i in sums.indices) sums[i] += value * bytes[from + i]
    }

    /** Turns [sums], to which all the parts were added, into the second list. */
    fun finish(sums: FloatArray): FloatArray {
        for (i in sums.indices) sums[i] = sums[i] * scales[i] + biases[i]
        return sums
    }

    fun write(out: DataOutputStream) {
        for (scale in scales) out.writeFloat(scale)
        for (bias in biases) out.writeFloat(bias)
        out.write(bytes)
    }

    companion object {
        /** Reads what [write] wrote, from [places] numbers to [size]. */
        @Throws(IOException::class)
        fun read(input: DataInputStream, places: Int, size: Int): Weights {
            val scales = FloatArray(size) { input.readFloat() }
            val biases = FloatArray(size) { input.readFloat() }
            return Weights(ByteArray(places * size).also(input::readFully), scales, biases)
        }

        /** [weights], in the order of the bytes, as whole numbers. */
        fun of(weights: FloatArray, biases: FloatArray): Weights {
            val size = biases.size
            val scales = FloatArray(size)
            for (i in weights.indices) scales[i % size] = maxOf(scales[i % size], abs(weights[i]))
            for (i in scales.indices) scales[i] = maxOf(scales[i] / Byte.MAX_VALUE, Float.MIN_VALUE)
            return Weights(
                ByteArray(weights.size) { (weights[it] / scales[it % size]).roundToInt().toByte() },
                scales,
                biases,
            )
        }
    }
}
