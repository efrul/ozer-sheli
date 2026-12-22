package io.github.efrul.ozersheli.nlu.learned

import java.util.Random
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Learns the network of the app from requests (docs/nlu/learned-layer.md §3). It runs on a computer, when the app is built,
 * for less than half a minute. The same lines in the same order give the same network on every computer.
 *
 * It draws [BATCH] lines at a time, each as often as it counts ([shares]), sees how the network answers them, and moves
 * the weights a little towards the right answers (Adam). A part of the middle layer is left out at random each time, so
 * that no answer hangs on one number of it. In the end the scores forget how many lines each tool had ([raises]).
 *
 * @param onStep called now and then with the part that is done, from 0 to 1.
 */
class NetLearner(private val onStep: (done: Double) -> Unit = {}) {
    /** A network of every tool of [lines], and of [ToolNet.NONE] when they have some. */
    fun learn(lines: List<LearningLine>): ToolNet {
        require(lines.isNotEmpty()) { "nothing to learn from" }
        val tools = lines.map { it.tool }.distinct().sorted()
        val rows = tools.withIndex().associate { (row, tool) -> tool to row }
        val reader = LetterReader()
        val requests = lines.map { reader.read(it.text) }
        val drawn = Draw(lines.shares())
        val random = Random(SEED)
        val net = Net(tools.size, random)
        val steps = max(PASSES * lines.size / BATCH, 1)
        for (step in 1..steps) {
            repeat(BATCH) {
                val line = drawn.next(random)
                net.see(requests[line], rows.getValue(lines[line].tool), random)
            }
            net.move(step, rate(step, steps))
            if (step % STEPS_TO_TELL == 0) onStep(step.toDouble() / steps)
        }
        return net.learned(tools, lines.raises(tools))
    }

    /** How far the weights move: more and more at the start, and then less and less. */
    private fun rate(step: Int, steps: Int): Float {
        val part = if (step < FIRST_STEPS) {
            step.toDouble() / FIRST_STEPS
        } else {
            max(LEAST_PART, 1 - (step - FIRST_STEPS).toDouble() / max(steps - FIRST_STEPS, 1))
        }
        return (RATE * part).toFloat()
    }

    /** Draws a line, each by its share. */
    private class Draw(shares: DoubleArray) {
        private val ends = DoubleArray(shares.size)

        init {
            var end = 0.0
            for (i in shares.indices) {
                end += shares[i]
                ends[i] = end
            }
        }

        fun next(random: Random): Int {
            val at = ends.binarySearch(random.nextDouble() * ends.last())
            return minOf(if (at < 0) -at - 1 else at, ends.size - 1)
        }
    }

    private companion object {
        const val SEED = 7L
        const val PASSES = 12
        const val BATCH = 32
        const val RATE = 0.004
        const val FIRST_STEPS = 200
        const val LEAST_PART = 0.02
        const val STEPS_TO_TELL = 100
    }
}

/** The network while it is learned: the weights, and what the lines of the current step say about them. */
private class Net(private val rows: Int, random: Random) {
    private val width = ToolNet.WIDTH
    private val middle = Moving(FloatArray(Letters.SIZE * width) { (random.nextGaussian() * MIDDLE_START).toFloat() })
    private val output = Moving(FloatArray(width * rows) { (random.nextGaussian() / sqrt(width.toDouble())).toFloat() })
    private val middleBiases = Moving(FloatArray(width))
    private val outputBiases = Moving(FloatArray(rows))

    /** The places that a line of this step has, and those that any line had. */
    private val touched = Places()
    private val known = Places()
    private var seen = 0

    private val sums = FloatArray(width)
    private val scores = FloatArray(rows)
    private val shares = DoubleArray(rows)
    private val back = FloatArray(width)

    /** Answers [request], and adds to the slopes how the weights should have been for [right] to be likelier. */
    fun see(request: LetterVector, right: Int, random: Random) {
        seen++
        read(request, random)
        answer()
        val top = scores.max()
        var total = 0.0
        for (row in 0 until rows) {
            // StrictMath is the same on every computer.
            shares[row] = StrictMath.exp((scores[row] - top).toDouble())
            total += shares[row]
        }
        for (row in 0 until rows) scores[row] = (shares[row] / total).toFloat()
        scores[right] -= 1f
        learn(request)
    }

    /** The middle layer into [sums]: without what is below zero, and without a part drawn at random. */
    private fun read(request: LetterVector, random: Random) {
        middleBiases.weights.copyInto(sums)
        for (i in request.places.indices) {
            val from = request.places[i] * width
            val value = request.values[i]
            for (unit in 0 until width) sums[unit] += value * middle.weights[from + unit]
        }
        for (unit in 0 until width) {
            sums[unit] = if (sums[unit] > 0 && random.nextDouble() < KEPT) sums[unit] / KEPT else 0f
        }
    }

    private fun answer() {
        outputBiases.weights.copyInto(scores)
        for (unit in 0 until width) {
            val value = sums[unit]
            if (value == 0f) continue
            val from = unit * rows
            for (row in 0 until rows) scores[row] += value * output.weights[from + row]
        }
    }

    /** Carries the mistake, which is in [scores], back to all the weights that made it. */
    private fun learn(request: LetterVector) {
        for (unit in 0 until width) {
            val value = sums[unit]
            var slope = 0f
            if (value != 0f) {
                val from = unit * rows
                for (row in 0 until rows) {
                    output.slopes[from + row] += value * scores[row]
                    slope += output.weights[from + row] * scores[row]
                }
            }
            back[unit] = slope / KEPT
        }
        for (row in 0 until rows) outputBiases.slopes[row] += scores[row]
        for (unit in 0 until width) middleBiases.slopes[unit] += back[unit]
        for (i in request.places.indices) {
            val place = request.places[i].toInt()
            val value = request.values[i]
            val from = place * width
            touched.add(place)
            for (unit in 0 until width) middle.slopes[from + unit] += value * back[unit]
        }
    }

    /** Moves the weights by what was seen since the last time, on the [step]th time. */
    fun move(step: Int, rate: Float) {
        val move = Move(step, rate, part = 1f / seen)
        output.move(0, output.weights.size, move, HELD)
        outputBiases.move(0, rows, move, held = 0f)
        middleBiases.move(0, width, move, held = 0f)
        touched.forEach { place ->
            middle.move(place * width, (place + 1) * width, move, HELD)
            known.add(place)
        }
        touched.clear()
        seen = 0
    }

    /**
     * The network as it is kept, with the score of each tool raised by its part of [raises]. A place that no line had says
     * nothing, instead of what was drawn for it at the start.
     */
    fun learned(tools: List<String>, raises: FloatArray): ToolNet {
        for (place in 0 until Letters.SIZE) {
            if (place !in known) middle.weights.fill(0f, place * width, (place + 1) * width)
        }
        for (row in 0 until rows) outputBiases.weights[row] += raises[row]
        return ToolNet(
            tools,
            Weights.of(middle.weights, middleBiases.weights),
            Weights.of(output.weights, outputBiases.weights),
        )
    }

    private companion object {
        /** The part of the middle layer that is kept each time. */
        const val KEPT = 0.7f

        /** How strongly the weights are drawn to zero. */
        const val HELD = 0.01f

        /** How far from zero the weights of the middle layer start. */
        const val MIDDLE_START = 0.35
    }
}

/** A set of places of [Letters]. */
private class Places {
    private val bits = LongArray(Letters.SIZE / Long.SIZE_BITS)

    fun add(place: Int) {
        bits[place / Long.SIZE_BITS] = bits[place / Long.SIZE_BITS] or (1L shl place)
    }

    operator fun contains(place: Int): Boolean = bits[place / Long.SIZE_BITS] and (1L shl place) != 0L

    inline fun forEach(action: (Int) -> Unit) {
        for (group in bits.indices) {
            var left = bits[group]
            while (left != 0L) {
                action(group * Long.SIZE_BITS + java.lang.Long.numberOfTrailingZeros(left))
                left = left and (left - 1)
            }
        }
    }

    fun clear() = bits.fill(0)
}

/**
 * How far weights move on the [step]th time.
 *
 * @property part what the slopes are multiplied by, to be the mean of those of the lines that were seen.
 */
private class Move(step: Int, val rate: Float, val part: Float) {
    // The means of the slopes start at zero; these make up for it in the first steps.
    val fullMean = 1 - StrictMath.pow(Moving.MEAN_KEPT.toDouble(), step.toDouble()).toFloat()
    val fullSquare = 1 - StrictMath.pow(Moving.SQUARE_KEPT.toDouble(), step.toDouble()).toFloat()
}

/** Weights that move against their [slopes], by the mean and the size of the slopes so far (Adam). */
private class Moving(val weights: FloatArray) {
    val slopes = FloatArray(weights.size)
    private val means = FloatArray(weights.size)
    private val squares = FloatArray(weights.size)

    /** Moves the weights [from] until [to], and clears their slopes. [held] draws them to zero. */
    fun move(from: Int, to: Int, move: Move, held: Float) {
        for (i in from until to) {
            val slope = slopes[i] * move.part
            slopes[i] = 0f
            means[i] = MEAN_KEPT * means[i] + (1 - MEAN_KEPT) * slope
            squares[i] = SQUARE_KEPT * squares[i] + (1 - SQUARE_KEPT) * slope * slope
            val way = means[i] / move.fullMean / (sqrt(squares[i] / move.fullSquare) + TINY)
            weights[i] -= move.rate * (way + held * weights[i])
        }
    }

    companion object {
        const val MEAN_KEPT = 0.9f
        const val SQUARE_KEPT = 0.999f
        private const val TINY = 1e-8f
    }
}
