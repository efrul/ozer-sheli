package io.github.efrul.ozersheli.nlu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Which tools are asked about when a guess joins the readings of the rules (docs/nlu/learned-layer.md §4). */
class OffersTest {
    private val config = NluConfig()

    private fun guess(vararg tools: Pair<String, Double>) = Guess(tools.map { LikelyTool(it.first, it.second) }, 0.0)

    @Test
    fun `without a guess, or with one that is not sure of anything, the readings are offered as they are`() {
        val read = listOf("a", "b", "c", "d")
        assertEquals(listOf("a", "b", "c"), config.offers(read, guess = null))
        assertEquals(listOf("a", "b", "c"), config.offers(read, Guess.NOTHING))
        assertEquals(listOf("a", "b", "c"), config.offers(read, guess("x" to 0.19)))
        assertEquals(emptyList<String>(), config.offers(emptyList(), guess("x" to 0.19)))
    }

    @Test
    fun `the first of the guess and the first of the readings lead`() {
        val guess = guess("x" to 0.5, "y" to 0.2, "a" to 0.1, "b" to 0.05)
        assertEquals(listOf("x", "a", "y"), config.offers(listOf("a", "b"), guess))
        assertEquals(listOf("x", "b", "y"), config.offers(listOf("b"), guess))
        assertEquals(listOf("x", "y", "a"), config.offers(emptyList(), guess))
    }

    @Test
    fun `an unlikely tool is offered only as the first reading`() {
        val guess = guess("x" to 0.95, "y" to 0.019, "a" to 0.001, "b" to 0.001)
        assertEquals(listOf("x", "a"), config.offers(listOf("a", "b"), guess))
        assertEquals(listOf("x"), config.offers(emptyList(), guess))
    }

    @Test
    fun `a guess that is not sure of anything leaves out the readings that it finds unlikely`() {
        val guess = guess("x" to 0.1, "a" to 0.03, "b" to 0.001, "c" to 0.001)
        assertEquals(listOf("a", "new"), config.offers(listOf("a", "b", "new"), guess))
        assertEquals(emptyList<String>(), config.offers(listOf("b", "c"), guess))
        // It does not know the names of this device.
        assertEquals(listOf("c"), config.offers(listOf("b", "c"), guess, named = setOf("c")))
    }

    @Test
    fun `a tool that the guess does not know stays among the readings`() {
        assertEquals(listOf("x", "a", "new"), config.offers(listOf("a", "new"), guess("x" to 0.95, "a" to 0.01)))
    }

    @Test
    fun `a tool is offered once`() {
        assertEquals(listOf("a", "x", "b"), config.offers(listOf("a", "b"), guess("a" to 0.5, "x" to 0.3, "b" to 0.1)))
        assertEquals(listOf("x", "a"), config.offers(listOf("a"), guess("x" to 0.5, "a" to 0.4)))
    }

    @Test
    fun `only a sure guess of another tool is a doubt`() {
        assertEquals("x", config.doubts("a", guess("x" to 0.9, "a" to 0.05)))
        assertNull(config.doubts("a", guess("x" to 0.89, "a" to 0.05)))
        assertNull(config.doubts("a", guess("a" to 0.99, "x" to 0.01)))
        assertNull(config.doubts("a", Guess.NOTHING))
        assertNull(config.doubts("a", null))
    }
}
