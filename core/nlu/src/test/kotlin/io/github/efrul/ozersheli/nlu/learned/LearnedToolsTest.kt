package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.Guess
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** What the layer says about a request, with a network of three tools whose weights are written here. */
class LearnedToolsTest {
    /** Every request gets the same scores: the biases. */
    private fun net(vararg scores: Pair<String, Float>) = ToolNet(
        scores.map { it.first },
        Weights.of(FloatArray(Letters.SIZE * ToolNet.WIDTH), FloatArray(ToolNet.WIDTH)),
        Weights.of(FloatArray(ToolNet.WIDTH * scores.size), FloatArray(scores.size) { scores[it].second }),
    )

    private fun added(tool: String, score: Float, vararg topics: String) = AddedTools(
        listOf(tool),
        listOf(topics.toList()),
        Weights.of(FloatArray(AddedTools.PLACES), floatArrayOf(score)),
    )

    private fun ln(x: Double) = kotlin.math.ln(x).toFloat()

    private fun assertGuess(guess: Guess, none: Double, vararg tools: Pair<String, Double>) {
        assertEquals(tools.map { it.first }, guess.tools.map { it.toolId })
        for ((i, tool) in tools.withIndex()) assertEquals(tool.second, guess.tools[i].probability, 1e-6, tool.first)
        assertEquals(none, guess.none, 1e-6)
    }

    @Test
    fun `the likeliest tool is first, and the requests that no tool answers are apart`() {
        val net = net("a" to ln(1.0), "b" to ln(6.0), "none" to ln(3.0))
        assertGuess(LearnedTools(net).guess("שלום"), none = 0.3, "b" to 0.6, "a" to 0.1)
    }

    @Test
    fun `an added tool stands with the others`() {
        val net = net("a" to ln(1.0), "b" to ln(6.0), "none" to ln(3.0))
        assertGuess(
            LearnedTools(net, added("c", ln(10.0))).guess("שלום"),
            none = 0.15,
            "c" to 0.5,
            "b" to 0.3,
            "a" to 0.05,
        )
    }

    @Test
    fun `a topic is requests that no tool answers, until a tool takes it over`() {
        val net = net("a" to ln(1.0), "none" to ln(3.0), "none/coffee" to ln(4.0), "none/jokes" to ln(2.0))
        assertGuess(LearnedTools(net).guess("שלום"), none = 0.9, "a" to 0.1)
        // It starts from the score of its topic, and the other topic stays what it was.
        assertGuess(
            LearnedTools(net, added("coffee.make", ln(3.5), "none/coffee")).guess("שלום"),
            none = 0.25,
            "coffee.make" to 0.7,
            "a" to 0.05,
        )
        // A tool may answer what is several topics: it starts from all of them together.
        assertGuess(
            LearnedTools(net, added("machine.set", ln(1.0), "none/coffee", "none/jokes")).guess("שלום"),
            none = 0.3,
            "machine.set" to 0.6,
            "a" to 0.1,
        )
    }

    @Test
    fun `a request without letters is no guess`() {
        assertTrue(LearnedTools(net("a" to 0f)).guess("?!") === Guess.NOTHING)
        assertGuess(LearnedTools(net("a" to 0f)).guess("א"), none = 0.0, "a" to 1.0)
    }
}
