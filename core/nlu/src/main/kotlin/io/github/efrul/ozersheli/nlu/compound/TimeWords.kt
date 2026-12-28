package io.github.efrul.ozersheli.nlu.compound

import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.Token
import io.github.efrul.ozersheli.nlu.text.TokenType

/**
 * The words of a request that may narrow its trigger to a time (docs/nlu/stage1-rules.md §5): "בלילה" of "כשאני מגיע הביתה
 * בלילה תדליק את הפנס", "בין שבע לתשע", "אחרי השקיעה", "בימי חול". Whether they are a time is for a condition's reading to
 * tell; here are only the places where one may start and end.
 */
internal object TimeWords {
    /**
     * The tokens from [first] to [last], whose time starts at [start]: after the word "רק", or an "אבל" before it. [only]
     * when there is one.
     */
    class Span(val first: Int, val start: Int, val last: Int) {
        val only: Boolean get() = start > first
    }

    /** Where a time may be in [tokens], the longest first at each place. */
    fun all(tokens: List<Token>): List<Span> = tokens.indices.flatMap { first ->
        val start = (first until minOf(tokens.size, first + ONLY.size + 1)).firstOrNull { tokens[it].key !in ONLY }
        if (start == null || !at(tokens, start)) return@flatMap emptyList()
        // The words before it are taken with it, and not once more without them.
        if (first > 0 && tokens[first - 1].key in ONLY) return@flatMap emptyList()
        val end = (start until minOf(tokens.size, start + MAX_WORDS))
            .takeWhile { tokens[it].type != TokenType.PUNCT }.last()
        (end downTo start).map { Span(first, start, it) }
    }

    /** Whether a time may start at token [i]. */
    fun at(tokens: List<Token>, i: Int): Boolean = tokens[i].type == TokenType.WORD && tokens[i].key in STARTS

    /** Whether two parts of the day are said one after the other: "בבוקר ובערב". */
    fun joined(tokens: List<Token>): Boolean {
        val words = tokens.filter { it.type != TokenType.PUNCT }.joinToString(" ") { it.key }.replace(" ו ", " ו")
        return words.split(" ").zipWithNext().any { (a, b) -> a in PARTS && b.startsWith("ו") && b.drop(1) in PARTS }
    }

    private val PARTS = setOf("בבוקר", "בצהריים", "בצהרים", "בערב", "בלילה").mapTo(HashSet(), HebrewNormalizer::key)

    private val ONLY = setOf("רק", "ורק", "אבל", "אך").mapTo(HashSet(), HebrewNormalizer::key)

    private val STARTS = setOf(
        "בבוקר", "בבקרים", "בצהריים", "בצהרים", "בערב", "בערבים", "בלילה", "בלילות", "באמצע", "בשעות", "בשעת",
        "בין", "אחרי", "לאחר", "לפני", "אחה״צ",
        "ביום", "בימי", "בימים", "בשבת", "בשבתות", "בחג", "בחגים", "בחול", "בראש", "בסוף", "בסופי", "בסופ״ש",
        "בראשון", "בשני", "בשלישי", "ברביעי", "בחמישי", "בשישי",
    ).mapTo(HashSet(), HebrewNormalizer::key)

    /** "בין עשר וחצי בלילה לשש בבוקר". */
    private const val MAX_WORDS = 6
}
