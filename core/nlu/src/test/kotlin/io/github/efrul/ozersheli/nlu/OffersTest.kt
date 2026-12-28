package io.github.efrul.ozersheli.nlu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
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
    fun `only a guess that is sure of another tool, or of none, is a doubt`() {
        assertTrue(config.doubts("a", guess("x" to 0.9, "a" to 0.05)))
        assertFalse(config.doubts("a", guess("x" to 0.89, "a" to 0.05)))
        assertFalse(config.doubts("a", guess("a" to 0.99, "x" to 0.01)))
        assertTrue(config.doubts("a", guess("a" to 0.05, "x" to 0.04).copy(none = 0.9)))
        assertTrue(config.doubts("a", guess("x" to 0.6, "a" to 0.05).copy(none = 0.35)))
        assertFalse(config.doubts("a", guess("x" to 0.5, "a" to 0.15).copy(none = 0.35)))
        assertFalse(config.doubts("a", Guess.NOTHING))
        assertFalse(config.doubts("a", null))
    }

    @Test
    fun `a reading that the guess is sure of too runs, unless a word that was left out may matter`() {
        val whole = Specificity(literalWords = 3, whole = true)
        val read = Interpretation("a", emptyMap(), 0.76, specificity = whole)
        val sure = guess("a" to 0.9, "x" to 0.05)
        assertTrue(config.agrees(read, sure, asksOnly = false))
        assertFalse(config.agrees(read, guess("a" to 0.89, "x" to 0.05), asksOnly = false))
        assertFalse(config.agrees(read, guess("x" to 0.95, "a" to 0.05), asksOnly = false))
        assertFalse(config.agrees(read, null, asksOnly = false))
        assertFalse(config.agrees(read.copy(strange = listOf("בלונדון")), sure, asksOnly = true))
        assertTrue(config.agrees(read.copy(leftOut = listOf("אצלי")), sure, asksOnly = false))
        assertFalse(config.agrees(read.copy(unparsed = listOf("לעשרים דקות")), sure, asksOnly = true))
        assertFalse(config.agrees(read.copy(score = 0.55), sure, asksOnly = true))
        // One that only answers may have free words that no words of the sentence lead to.
        val loose = read.copy(specificity = Specificity(freeWords = 2, literalWords = 1))
        assertFalse(config.agrees(loose, sure, asksOnly = false))
        assertTrue(config.agrees(loose, sure, asksOnly = true))
    }

    @Test
    fun `a whole sentence with no free words is exact`() {
        val read = Interpretation("a", emptyMap(), 1.0, specificity = Specificity(literalWords = 3, whole = true))
        assertTrue(config.isExact(read))
        assertFalse(config.isExact(read.copy(score = 0.9)))
        assertFalse(config.isExact(read.copy(specificity = Specificity(literalWords = 3))))
        assertFalse(config.isExact(read.copy(specificity = Specificity(literalWords = 3, freeWords = 1, whole = true))))
    }

    @Test
    fun `a tool that the guess does not know is doubted only because of another tool`() {
        assertFalse(config.doubts("new", guess("x" to 0.05, "a" to 0.01).copy(none = 0.94)))
        assertTrue(config.doubts("new", guess("x" to 0.95, "a" to 0.01).copy(none = 0.04)))
    }
}
