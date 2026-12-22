package io.github.efrul.ozersheli.nlu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** When the assistant runs a request without asking "did you mean" (docs/nlu/stage1-rules.md §3.2). */
class DecisionTest {
    private val config = NluConfig()

    private fun reading(
        tool: String,
        score: Double,
        specificity: Specificity? = null,
        missing: List<String> = emptyList(),
    ) = Interpretation(tool, emptyMap(), score, missing = missing, specificity = specificity)

    @Test
    fun `a clear margin runs, a small one asks`() {
        assertTrue(config.isClearWinner(reading("a", 0.95), null))
        assertTrue(config.isClearWinner(reading("a", 0.95), reading("b", 0.86)))
        assertFalse(config.isClearWinner(reading("a", 0.95), reading("b", 0.90)))
        assertFalse(config.isClearWinner(reading("a", 0.80), null))
    }

    @Test
    fun `a more specific reading wins a near tie`() {
        val specific = Specificity(typedSlots = 2, freeWords = 0, literalWords = 4)
        val generic = Specificity(typedSlots = 0, freeWords = 3, literalWords = 2)
        val percent = reading("calc.percent", 1.0, specific)
        assertTrue(config.isClearWinner(percent, reading("calc.evaluate", 0.98, generic)))
        // The generic reading never wins this way, and without specificity a near tie still asks.
        assertFalse(config.isClearWinner(reading("calc.evaluate", 1.0, generic), percent.copy(score = 0.98)))
        assertFalse(config.isClearWinner(reading("a", 1.0), reading("b", 0.98)))
        // Below the execute threshold nothing runs.
        assertFalse(config.isClearWinner(reading("a", 0.84, specific), reading("b", 0.80, generic)))
    }

    @Test
    fun `a complete reading wins a near tie against one that lacks a value`() {
        // "מה התאריך העברי": today's date, or a conversion that still needs its date.
        val words = Specificity(typedSlots = 0, freeWords = 0, literalWords = 4)
        val today = reading("hebcal.today", 0.98, words)
        val convert = reading("hebcal.convert", 0.91, words, missing = listOf("date"))
        assertTrue(config.isClearWinner(today, convert))
        // Not the other way round, not when both lack a value, and not when the complete one accounts for fewer words.
        assertFalse(config.isClearWinner(convert.copy(score = 0.98), today.copy(score = 0.91)))
        assertFalse(config.isClearWinner(today.copy(missing = listOf("x")), convert))
        assertFalse(config.isClearWinner(today.copy(specificity = Specificity(0, 1, 3)), convert))
        // Nor below the runner-up's score, or without specificity.
        assertFalse(config.isClearWinner(today.copy(score = 0.90), convert))
        assertFalse(config.isClearWinner(today.copy(specificity = null), convert))
    }

    @Test
    fun `a whole sentence that asks for its value wins a near tie against a part of another`() {
        // "מתי הרכבת" is all of the sentence that asks at which station, and only the start of "מתי הרכבת הביתה".
        val words = Specificity(typedSlots = 0, freeWords = 0, literalWords = 2)
        val station = reading("train.station", 1.0, words.copy(whole = true), missing = listOf("station"))
        val home = reading("train.home", 0.93, words, missing = listOf("place"))
        assertTrue(config.isClearWinner(station, home))
        // Not when both are whole, not when neither is, and not when the other one has all its values.
        assertFalse(config.isClearWinner(station, home.copy(specificity = words.copy(whole = true))))
        assertFalse(config.isClearWinner(station.copy(specificity = words), home))
        assertFalse(config.isClearWinner(station, home.copy(missing = emptyList())))
        // The matcher tells which is which.
        val trains = listOf(
            IntentSpec(
                "train.station",
                sentences = listOf("מתי הרכבת [מ{station}]"),
                slots = mapOf("station" to SlotSpec(SlotType.PLACE, required = true)),
            ),
            IntentSpec(
                "train.city",
                sentences = listOf("מתי הרכבת ל{city}"),
                slots = mapOf("city" to SlotSpec(SlotType.PLACE, required = true)),
            ),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + trains, Fixtures.global)
        val readings = recognizer.recognize("מתי הרכבת", Fixtures.context)
        val city = readings.first { it.toolId == "train.city" }
        assertEquals("train.station", readings.first().toolId)
        assertTrue(readings.first().specificity!!.whole)
        assertFalse(city.specificity!!.whole)
        assertTrue(config.isClearWinner(readings.first(), city))
    }

    @Test
    fun `dominance needs no more free text and at least as many anchored words`() {
        val base = Specificity(typedSlots = 1, freeWords = 2, literalWords = 3)
        assertTrue(Specificity(1, 1, 3).dominates(base))
        assertTrue(Specificity(1, 2, 4).dominates(base))
        assertTrue(Specificity(0, 2, 5).dominates(base)) // the same anchored words, more of them the template's own
        assertFalse(base.dominates(base))
        assertFalse(Specificity(2, 3, 3).dominates(base)) // more typed values, but more free text too
        assertFalse(Specificity(2, 2, 1).dominates(base)) // fewer anchored words
        assertFalse(Specificity(2, 2, 2).dominates(base)) // as anchored, and fewer of them the template's own
    }

    @Test
    fun `the rules engine reports specificity`() {
        val recognizer = RuleRecognizer(Fixtures.intents, Fixtures.global)
        val top = recognizer.recognize("תזכיר לי מחר בשמונה לקנות חלב", Fixtures.context).first()
        assertEquals("reminders.create", top.toolId)
        assertNotNull(top.specificity)
        val specificity = top.specificity!!
        assertEquals(1, specificity.typedSlots)
        assertTrue(specificity.freeWords >= 2)
        assertTrue(specificity.literalWords >= 1)
    }
}
