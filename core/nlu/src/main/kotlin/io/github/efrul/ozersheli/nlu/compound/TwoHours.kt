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
 * One verb for two things, each with its own hour: "תזכיר לי לקנות חלב בשמונה ולהתקשר לאמא בתשע", "תזכיר לי בשמונה
 * לקנות חלב ובתשע לצאת" and "תעיר אותי בשש ובשבע" are two requests, while "תזכיר לי לקנות חלב ולהתקשר לאמא בתשע" is one.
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
        val cuts = (from + 1 until tokens.size).filter { startsAnother(tokens[it]) }
        if (from == verb + 1 || cuts.isEmpty()) return null
        val opening = normalized.originalSpan(tokens[0].start, tokens[from - 1].end)
        return cuts.firstNotNullOfOrNull { cut ->
            val end = (cut - 1 downTo from).firstOrNull { tokens[it].type != TokenType.PUNCT }
                ?: return@firstNotNullOfOrNull null
            val first = normalized.originalSpan(tokens[0].start, tokens[end].end)
            val second = "$opening ${normalized.originalSpan(tokens[cut].startOf(1), tokens.last().end)}"
            val one = clear(first, context, single.toolId) ?: return@firstNotNullOfOrNull null
            val other = clear(second, context, single.toolId) ?: return@firstNotNullOfOrNull null
            val after = afterFirst(at(one)!!, at(other)!!, context)
                ?.let { clear(second, it, single.toolId) ?: return@firstNotNullOfOrNull null }
                ?: other
            CompoundInterpretation(
                kind = CompoundKind.IMMEDIATE,
                steps = listOf(one, after),
                score = minOf(one.score, after.score),
                said = listOf(first, second),
            )
        }
    }

    /** "ולהתקשר", "ובתשע", "וב" of "וב-9": the first word of the second thing, or its hour. */
    private fun startsAnother(token: Token): Boolean = when (token.type) {
        TokenType.WORD -> token.key.length > SHORTEST && (token.key.startsWith("ול") || token.key.startsWith("וב"))
        TokenType.PROCLITIC -> token.key == "וב"
        else -> false
    }

    /**
     * Where to read the hour of the second thing from: an hour alone is of the day of the first, and after it ("מחר …
     * בשמונה בערב ולהתקשר בתשע"). Null when it says its own day, or how long from now.
     */
    private fun afterFirst(first: SlotValue, second: SlotValue, context: RecognitionContext): RecognitionContext? {
        if (first !is SlotValue.DateTime || second !is SlotValue.DateTime || saysFromNow(second.raw)) return null
        if (HebrewTimes.parse(second.raw, context.now) == null) return null
        return context.copy(now = first.dateTime)
    }

    private fun clear(text: String, context: RecognitionContext, toolId: String): Interpretation? =
        recognizeSpan(text, context).firstOrNull()?.takeIf {
            it.toolId == toolId && it.score >= config.executeThreshold && it.missing.isEmpty() &&
                it.unparsed.isEmpty() && at(it) != null
        }

    /** The time in [reading], when it says an hour: not "מחר", "ב-5 בינואר" or "מחר בבוקר". */
    private fun at(reading: Interpretation): SlotValue? {
        val values = reading.params.values
        val time = values.filterIsInstance<SlotValue.DateTime>().singleOrNull()
            ?: return values.filterIsInstance<SlotValue.Time>().singleOrNull()?.takeIf { saysHour(it.raw) }
        val noDate = HebrewDates.parse(time.raw, time.dateTime.toLocalDate()) == null
        return time.takeIf { noDate && (saysHour(it.raw) || saysFromNow(it.raw)) }
    }

    private fun saysHour(raw: String): Boolean = ':' in raw || SlotWords.words(raw).any(WhenWords::isNumber)

    private fun saysFromNow(raw: String): Boolean = SlotWords.words(raw).firstOrNull()?.let(SlotWords::key) == FROM_NOW

    private companion object {
        /** "ול" and a letter are no verb. */
        const val SHORTEST = 3
        const val MOST_BEFORE_VERB = 2
        val FROM_NOW = SlotWords.key("בעוד")
    }
}
