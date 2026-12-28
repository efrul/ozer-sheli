package io.github.efrul.ozersheli.nlu.compound

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.slots.HebrewDates
import io.github.efrul.ozersheli.nlu.slots.HebrewTimes
import io.github.efrul.ozersheli.nlu.slots.SlotWords
import io.github.efrul.ozersheli.nlu.slots.WhenWords
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.Token
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer

/**
 * One verb for two things, each with its own hour: "תזכיר לי לקנות חלב בשמונה ולהתקשר לאמא בתשע" is two reminders, while
 * "תזכיר לי לקנות חלב ולהתקשר לאמא בתשע" is one.
 */
internal class TwoHours(
    private val config: NluConfig,
    private val isCommand: (Token) -> Boolean,
    private val forMe: Set<String>,
    private val recognizeSpan: (String, RecognitionContext) -> List<Interpretation>,
) {
    /** [text], which [single] reads as one request, as two of the same tool; null when it is not. */
    fun recognize(text: String, context: RecognitionContext, single: Interpretation?): CompoundInterpretation? {
        if (single == null || at(single) == null) return null
        val normalized = HebrewNormalizer.normalize(text)
        val tokens = Tokenizer.tokenize(normalized)
        val verb = tokens.indices.take(MOST_BEFORE_VERB + 1).firstOrNull { isCommand(tokens[it]) } ?: return null
        var from = verb + 1
        while (from < tokens.size && tokens[from].key in forMe) from++
        // "ולהתקשר": the same letter that starts what the verb is of.
        val cuts = (from + 1 until tokens.size - 1).filter { i ->
            val token = tokens[i]
            token.type == TokenType.WORD && token.key.length > SHORTEST && token.key.startsWith("ול")
        }
        if (from == verb + 1 || cuts.isEmpty()) return null
        val opening = normalized.originalSpan(tokens[0].start, tokens[from - 1].end)
        return cuts.firstNotNullOfOrNull { cut ->
            val first = normalized.originalSpan(tokens[0].start, tokens[cut - 1].end)
            val second = "$opening ${normalized.originalSpan(tokens[cut].startOf(1), tokens.last().end)}"
            val one = clear(first, context, single.toolId) ?: return@firstNotNullOfOrNull null
            val other = clear(second, context, single.toolId) ?: return@firstNotNullOfOrNull null
            // An hour alone is of the day of the first, and after it: "מחר … בשמונה בערב ולהתקשר בתשע".
            val hourAlone = HebrewTimes.parse(at(other)!!.raw, context.now) != null
            val after = if (hourAlone) {
                clear(second, context.copy(now = at(one)!!.dateTime), single.toolId) ?: return@firstNotNullOfOrNull null
            } else {
                other
            }
            CompoundInterpretation(
                kind = CompoundKind.IMMEDIATE,
                steps = listOf(one, after),
                score = minOf(one.score, after.score),
                said = listOf(first, second),
            )
        }
    }

    private fun clear(text: String, context: RecognitionContext, toolId: String): Interpretation? =
        recognizeSpan(text, context).firstOrNull()?.takeIf {
            it.toolId == toolId && it.score >= config.executeThreshold && it.missing.isEmpty() &&
                it.unparsed.isEmpty() && at(it) != null
        }

    /** The date and hour of [reading], when it says an hour: not "מחר", "ב-5 בינואר" or "מחר בבוקר". */
    private fun at(reading: Interpretation): SlotValue.DateTime? =
        reading.params.values.filterIsInstance<SlotValue.DateTime>().singleOrNull()?.takeIf {
            (':' in it.raw || SlotWords.words(it.raw).any(WhenWords::isNumber)) &&
                HebrewDates.parse(it.raw, it.dateTime.toLocalDate()) == null
        }

    private companion object {
        /** "ול" and a letter are no verb. */
        const val SHORTEST = 3
        const val MOST_BEFORE_VERB = 2
    }
}
