package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.TimePreference
import java.time.LocalDateTime

/**
 * Whether words said in a request carry a value that a slot would read: a duration, a time, a date or a number
 * (U12, docs/nlu/stage1-rules.md §3.2). A reading that skips such words has left part of the request out.
 */
internal object MeaningfulWords {
    /**
     * Words that read as a value but add none on their own: "אחד" in "עוד אחד", "השבוע" next to a weekday
     * ("השבוע ביום חמישי"), "הבא".
     */
    private val weak = SlotWords.keys(
        "אחד", "אחת", "שני", "שנייה", "שניה", "ראשון", "ראשונה", "פעם", "עכשיו", "היום", "השבוע", "החודש", "השנה",
        "הבא", "הבאה", "הקרוב", "הקרובה", "שבוע", "חודש", "שנה",
    )

    /** Any fixed moment: only whether the words read as a value matters, not which. */
    private val NOW: LocalDateTime = LocalDateTime.of(2026, 1, 1, 12, 0)

    fun isValue(text: String, now: LocalDateTime = NOW): Boolean {
        val words = SlotWords.words(text)
        if (words.isEmpty()) return false
        if (words.size == 1 && SlotWords.key(words[0]) in weak) return false
        if (words.all { SlotWords.isBareProclitic(it) }) return false
        return HebrewDurations.parseWords(words) != null ||
            HebrewTimes.parseWords(words, now, TimePreference.FUTURE) != null ||
            HebrewDates.parseWords(words, now.toLocalDate()) != null ||
            HebrewNumbers.parseWords(words) != null
    }
}
