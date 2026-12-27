package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.ValueSpan
import java.util.Random
import java.util.TreeSet
import kotlin.math.sqrt

/**
 * Learns to find the free text of a request ([ValueNet]), from requests whose value is known. It runs when the app is
 * built, for a few seconds. The same lines in the same order give the same weights on every computer.
 *
 * Every line is seen once with its tool and once without it, in every pass: the second time is for a skill that was added
 * to the phone, whose words were never seen here.
 */
class ValueLearner {
    fun learn(lines: List<ValueLine>): ValueNet {
        val requests = lines.mapNotNull(::request)
        val weights = FloatArray(ValueWords.SIZE * ValueNet.ROWS)
        val slopes = FloatArray(weights.size)
        val biases = FloatArray(ValueNet.ROWS)
        val biasSlopes = FloatArray(ValueNet.ROWS)
        val random = Random(SEED)
        val order = requests.indices.toMutableList()
        repeat(PASSES) {
            order.shuffle(random)
            for (i in order) {
                for (words in requests[i].words) {
                    for (word in words) {
                        for (role in 0 until ValueNet.ROLES) {
                            val right = word.right[role] ?: continue
                            val row = requests[i].kind * ValueNet.ROLES + role
                            var score = biases[row]
                            for (place in word.places) score += weights[place * ValueNet.ROWS + row]
                            val wrong = (1 / (1 + StrictMath.exp(-score.toDouble()))).toFloat() - if (right) 1f else 0f
                            biasSlopes[row] += wrong * wrong
                            biases[row] -= RATE * wrong / sqrt(biasSlopes[row] + TINY)
                            for (place in word.places) {
                                val at = place * ValueNet.ROWS + row
                                val slope = wrong + HELD * weights[at]
                                slopes[at] += slope * slope
                                weights[at] -= RATE * slope / sqrt(slopes[at] + TINY)
                            }
                        }
                    }
                }
            }
        }
        val tools = requests.mapTo(TreeSet()) { it.tool }
        return ValueNet(tools, Weights.of(weights, biases))
    }

    /** One word of a request: what is read about it, and by role, whether it has it. Null when the line does not say. */
    private class Word(val places: IntArray, val right: Array<Boolean?>)

    /** @property words of the request, with its tool and without it. */
    private class Request(val tool: String, val kind: Int, val words: List<List<Word>>)

    /** Null when the value is not in the text: a line that was written wrong teaches nothing. */
    private fun request(line: ValueLine): Request? {
        val words = ValueLine.words(line.text)
        val value = line.value?.let { find(words, ValueLine.words(it)) ?: return null }
        val right = words.indices.map { i ->
            arrayOf<Boolean?>(
                value != null && i in value.words,
                i == value?.words?.first,
                i == value?.words?.last,
                value?.afterLetter.takeIf { i == value?.words?.first && line.exact },
            )
        }
        val read = listOf(line.tool, null).map { tool ->
            val reader = ValueWords(words, tool)
            words.indices.map { Word(reader.of(it), right[it]) }
        }
        return Request(line.tool, ValueLine.TYPES.indexOf(line.type), read)
    }

    private fun find(words: List<String>, value: List<String>): ValueSpan? {
        if (value.isEmpty()) return null
        for (first in 0..words.size - value.size) {
            if (words.subList(first + 1, first + value.size) != value.drop(1)) continue
            val letters = words[first].length - value[0].length
            if (letters in 0..1 && words[first].endsWith(value[0])) {
                return ValueSpan(first until first + value.size, letters == 1)
            }
        }
        return null
    }

    private companion object {
        const val SEED = 7L
        const val PASSES = 8
        const val RATE = 0.1f

        /** How strongly the weights are drawn to zero. */
        const val HELD = 0.0005f
        const val TINY = 1e-6f
    }
}
