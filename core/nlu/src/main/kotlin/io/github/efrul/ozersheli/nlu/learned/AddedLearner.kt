package io.github.efrul.ozersheli.nlu.learned

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Learns on the phone the tools of packs that were added to it (docs/nlu/learned-layer.md §3). The network stays as it is:
 * only the scores of the new tools are learned, against lines of all the others ([few]), so that they take from them only
 * what is theirs. A few seconds, on one core.
 *
 * The network may know how people ask for a new tool, from the time that no tool answered them: their requests are then one
 * of its topics ([ToolNet.isNone]), or two ("turn on" and "turn off"). A tool whose own requests are of topics takes them
 * over, and starts from there.
 *
 * @param onStep called before each of the steps, at most [STEPS]; what it throws stops the learning.
 */
class AddedLearner(private val onStep: () -> Unit = {}) {
    /**
     * The tools of [added], which [net] does not know. [lines] are requests for the tools that it does know, and requests
     * that no tool answers. In [added], those that were written for a tool come before those made from its sentences.
     */
    fun learn(net: ToolNet, lines: List<LearningLine>, added: List<LearningLine>): AddedTools {
        val tools = added.map { it.tool }.distinct().sorted()
        require(tools.isNotEmpty()) { "nothing to learn" }
        require(tools.none { it in net.tools }) { "the network knows ${tools.intersect(net.tools.toSet())}" }
        val rows = tools.withIndex().associate { (row, tool) -> tool to row }
        val topics = tools.map { tool -> net.topicsOf(added.filter { it.tool == tool }.take(TOLD_BY)) }
        // The requests of a topic that a tool takes over would only teach it to give them up.
        val taken = topics.flatten().toSet()
        val all = lines.filter { it.tool !in taken }.map { it.withoutTopic() } + added
        val read = ReadLines(net, all, topics)
        val target = IntArray(all.size) { rows[all[it].tool] ?: OTHER }
        val loss = Loss(read, target, all.shares(), tools.size)
        val best = Descent(loss.size, STEPS, onStep).lowest(loss::evaluate)
        val biases = loss.size - tools.size
        val scores = FloatArray(tools.size) { best[biases + it] + INSTALLED }
        return AddedTools(tools, topics, Weights.of(best.copyOf(biases), scores))
    }

    /** The topics that these [requests] for a new tool are of. None when the network takes too many of them for others. */
    private fun ToolNet.topicsOf(requests: List<LearningLine>): List<String> {
        val shares = DoubleArray(tools.size)
        for ((text, _) in requests) {
            val likely = likely(scores(middle(Letters.of(text))))
            for (row in shares.indices) shares[row] += likely[row] / requests.size
        }
        val topics = tools.indices.filter { ToolNet.isTopic(tools[it]) && shares[it] >= PART }
        return if (topics.sumOf { shares[it] } >= MOST) topics.map { tools[it] } else emptyList()
    }

    private companion object {
        const val STEPS = 60

        /** How many of a tool's first requests tell its topics: the examples of its pack, and not what was made from it. */
        const val TOLD_BY = 10

        /** A topic is one of a tool's when at least this share of its requests is of it. */
        const val PART = 0.2

        /** What the topics of a tool have to be together (docs/nlu/learned-layer.md §3). */
        const val MOST = 0.45

        /**
         * What the score of an added tool is raised by, once it is learned. Its author knows what it is called, and people
         * say something else, as with the tools of the app that no person was heard asking for ([raises]). And whoever
         * adds a pack to the phone wants to use it. A new tool whose topic the network does not know was offered for 75% of
         * what people said for it without this, and for 86% with it (docs/nlu/learned-layer.md §6).
         */
        const val INSTALLED = 2f
    }
}

/** The row of a line whose tool is not learned now. */
private const val OTHER = -1

/**
 * Lines as the numbers that the scores of added tools are made of ([AddedTools.forEachNumber]), one after the other in the
 * same arrays: a phone holds thousands of them.
 */
private class ReadLines(net: ToolNet, lines: List<LearningLine>, topics: List<List<String>>) {
    val size = lines.size
    val starts = IntArray(size + 1)
    var places = ShortArray(size * 128)
        private set
    var values = FloatArray(size * 128)
        private set

    /** For each line, log of the sum of exp(score) over the rows of the network: of these scores, all that is needed. */
    val others = DoubleArray(size)

    /** For each line, the scores that the added tools start from ([TakenTopics]). */
    val from = FloatArray(size * topics.size)

    init {
        val reader = LetterReader()
        val taken = TakenTopics(net, topics)
        var at = 0
        lines.forEachIndexed { line, (text, _) ->
            val request = reader.read(text)
            val middle = net.middle(request)
            val known = net.scores(middle)
            taken.takeFrom(known).copyInto(from, line * topics.size)
            others[line] = logSumExp(known)
            AddedTools.forEachNumber(request, middle) { place, value ->
                if (at == places.size) {
                    places = places.copyOf(at * 2)
                    values = values.copyOf(at * 2)
                }
                places[at] = place.toShort()
                values[at++] = value
            }
            starts[line + 1] = at
        }
    }
}

/**
 * How far the weights of new tools are from their lines: the mean over the lines, each by its share, of -log(the
 * probability of its tool), and a little for weights that are far from zero.
 *
 * @param target the row of each line, or [OTHER].
 */
private class Loss(
    private val lines: ReadLines,
    private val target: IntArray,
    private val shares: DoubleArray,
    private val rows: Int,
) {
    /** The weights by place, and inside a place by row, and then the biases. */
    val size: Int = rows * (AddedTools.PLACES + 1)
    private val biases = rows * AddedTools.PLACES
    private val held = 1 / (FREE * lines.size)

    private val scores = FloatArray(rows)
    private val parts = DoubleArray(rows)

    /** The loss of the weights [at], and its slope into [gradient]. */
    fun evaluate(at: FloatArray, gradient: FloatArray): Double {
        gradient.fill(0f)
        var loss = 0.0
        for (line in 0 until lines.size) {
            read(line, at)
            loss -= shares[line] * mistake(line)
            learn(line, gradient)
        }
        var squares = 0.0
        for (i in 0 until biases) {
            gradient[i] += held.toFloat() * at[i]
            squares += at[i] * at[i].toDouble()
        }
        return loss + held / 2 * squares
    }

    private fun read(line: Int, at: FloatArray) {
        for (row in 0 until rows) scores[row] = lines.from[line * rows + row] + at[biases + row]
        for (i in lines.starts[line] until lines.starts[line + 1]) {
            val value = lines.values[i]
            val from = lines.places[i] * rows
            for (row in 0 until rows) scores[row] += value * at[from + row]
        }
    }

    /** Turns the scores into how much each row has to give up on this line; returns log(the tool's probability). */
    private fun mistake(line: Int): Double {
        val rest = lines.others[line]
        val top = max(rest, scores.max().toDouble())
        var total = exp(rest - top)
        for (row in 0 until rows) {
            parts[row] = exp(scores[row] - top)
            total += parts[row]
        }
        val right = target[line]
        val score = if (right == OTHER) rest else scores[right].toDouble()
        for (row in 0 until rows) scores[row] = (shares[line] * parts[row] / total).toFloat()
        if (right != OTHER) scores[right] -= shares[line].toFloat()
        return score - top - StrictMath.log(total)
    }

    private fun learn(line: Int, gradient: FloatArray) {
        for (i in lines.starts[line] until lines.starts[line + 1]) {
            val value = lines.values[i]
            val from = lines.places[i] * rows
            for (row in 0 until rows) gradient[from + row] += value * scores[row]
        }
        for (row in 0 until rows) gradient[biases + row] += scores[row]
    }

    /** What is this far from the top is nothing. */
    private fun exp(x: Double): Double = if (x < NOTHING) 0.0 else StrictMath.exp(x)

    private companion object {
        /** How freely the weights move from zero: the C of a logistic regression. */
        const val FREE = 30.0
        const val NOTHING = -40.0
    }
}

/** Walks down a convex function of [size] numbers from zero, in at most [steps] steps (L-BFGS). */
private class Descent(private val size: Int, private val steps: Int, private val onStep: () -> Unit) {
    /** A step that was made, and how the slope changed on it: together they tell how the function bends. */
    private class Move(val step: FloatArray, val change: FloatArray) {
        val bend = dot(step, change)
    }

    fun lowest(evaluate: (at: FloatArray, gradient: FloatArray) -> Double): FloatArray {
        var at = FloatArray(size)
        var gradient = FloatArray(size)
        var value = evaluate(at, gradient)
        val moves = ArrayDeque<Move>()
        repeat(steps) {
            onStep()
            val way = way(gradient, moves)
            val slope = dot(way, gradient)
            if (slope >= -FLAT) return at
            var length = if (moves.isEmpty()) minOf(1.0, 1 / sqrt(dot(gradient, gradient))) else 1.0
            val next = FloatArray(size)
            val nextGradient = FloatArray(size)
            while (true) {
                for (i in next.indices) next[i] = at[i] + (length * way[i]).toFloat()
                val nextValue = evaluate(next, nextGradient)
                if (nextValue <= value + ENOUGH * length * slope) {
                    value = nextValue
                    break
                }
                length /= 2
                if (length < SHORTEST) return at
            }
            val move = Move(
                FloatArray(size) { next[it] - at[it] },
                FloatArray(size) { nextGradient[it] - gradient[it] },
            )
            if (move.bend > 0) moves.addLast(move)
            if (moves.size > REMEMBERED) moves.removeFirst()
            at = next
            gradient = nextGradient
        }
        return at
    }

    /** The way down from here: against the [gradient], corrected by how the function bent on the last [moves]. */
    private fun way(gradient: FloatArray, moves: List<Move>): FloatArray {
        val way = FloatArray(size) { -gradient[it] }
        val shares = DoubleArray(moves.size)
        for (i in moves.indices.reversed()) {
            shares[i] = dot(moves[i].step, way) / moves[i].bend
            add(way, -shares[i], moves[i].change)
        }
        moves.lastOrNull()?.let { last ->
            val scale = (last.bend / dot(last.change, last.change)).toFloat()
            for (i in way.indices) way[i] *= scale
        }
        for (i in moves.indices) add(way, shares[i] - dot(moves[i].change, way) / moves[i].bend, moves[i].step)
        return way
    }

    private fun add(to: FloatArray, times: Double, what: FloatArray) {
        val factor = times.toFloat()
        for (i in to.indices) to[i] += factor * what[i]
    }

    private companion object {
        const val REMEMBERED = 8

        /** A step has to bring at least this part of what the slope promises. */
        const val ENOUGH = 1e-4
        const val SHORTEST = 1e-6
        const val FLAT = 1e-12

        fun dot(a: FloatArray, b: FloatArray): Double {
            var sum = 0.0
            for (i in a.indices) sum += a[i].toDouble() * b[i]
            return sum
        }
    }
}
