package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.slots.HebrewNumbers
import io.github.efrul.ozersheli.nlu.slots.SlotWords

/**
 * A short, neutral name for a request the user keeps making, shown on a suggested action (docs/design/screens.md §1):
 * - the command verb in the infinitive, which addresses no one ("תתקשר לאמא", "תתקשרי לאמא" → "להתקשר לאמא");
 * - numbers in digits ("טיימר לעשר דקות" → "טיימר ל-10 דקות"; "אחת" alone stays a word);
 * - no fillers at either end ("בבקשה", "אממ") and no closing punctuation.
 *
 * Words in the middle stay as they were said, so the name is still the user's request.
 */
class ActionLabels(lexicon: Lexicon) {
    private val infinitives: Map<String, String> = buildMap {
        for (forms in lexicon.verbs.values) {
            val infinitive = forms.inf.firstOrNull() ?: continue
            for (form in forms.fut + forms.imp) putIfAbsent(SlotWords.key(form), infinitive)
        }
    }

    /** Filler phrases as word keys, longest first, so "תודה רבה" goes before "תודה". */
    private val fillers: List<List<String>> = lexicon.fillers
        .map { phrase -> phrase.split(' ').filter { it.isNotBlank() }.map(SlotWords::key) }
        .filter { it.isNotEmpty() }
        .sortedByDescending { it.size }

    fun of(text: String): String {
        var words = text.trim().trimEnd(*CLOSING).split(WHITESPACE).filter { it.isNotBlank() }
        words = trimFillers(words)
        if (words.isEmpty()) return text.trim().trimEnd(*CLOSING)
        val first = infinitives[SlotWords.key(words.first().trimEnd(*CLOSING))]
        if (first != null) words = listOf(first) + words.drop(1)
        return digits(words).joinToString(" ")
    }

    private fun trimFillers(words: List<String>): List<String> {
        var result = words
        var changed = true
        while (changed && result.isNotEmpty()) {
            changed = false
            val keys = result.map { SlotWords.key(it.trim(*CLOSING)) }
            for (phrase in fillers) {
                if (phrase.size >= keys.size) continue
                if (keys.take(phrase.size) == phrase) {
                    result = result.drop(phrase.size)
                    changed = true
                    break
                }
                if (keys.takeLast(phrase.size) == phrase) {
                    result = result.dropLast(phrase.size)
                    changed = true
                    break
                }
            }
        }
        return result
    }

    /** Runs of number words become digits ("לעשר" → "ל-10", "חמש עשרה" → "15"); other words stay. */
    private fun digits(words: List<String>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            val match = (minOf(MAX_NUMBER_WORDS, words.size - i) downTo 1).firstNotNullOfOrNull { length ->
                number(words.subList(i, i + length))?.let { it to length }
            }
            if (match == null) {
                out += words[i]
                i++
            } else {
                out += match.first
                i += match.second
            }
        }
        return out
    }

    private fun number(run: List<String>): String? {
        if (run.any { word -> word.any(Char::isDigit) }) return null
        fun whole(value: Double?): Long? = value?.takeIf { it == Math.floor(it) && it >= 0 }?.toLong()
        fun worth(value: Long) = run.size > 1 || value >= 2
        // A prefix glued to the number stays, written as Hebrew writes it before digits: "לעשר" → "ל-10".
        val head = run.first()
        val prefix = head.firstOrNull()?.takeIf { head.length > 2 && it in PREFIXES }
        if (prefix != null) {
            whole(HebrewNumbers.parse((listOf(head.drop(1)) + run.drop(1)).joinToString(" ")))?.let { value ->
                return if (worth(value)) "$prefix-$value" else null
            }
        }
        return whole(HebrewNumbers.parse(run.joinToString(" ")))?.takeIf(::worth)?.toString()
    }

    private companion object {
        val WHITESPACE = Regex("\\s+")
        val CLOSING = charArrayOf('?', '!', '.', ',', ' ', ':')
        const val PREFIXES = "לב"
        const val MAX_NUMBER_WORDS = 3
    }
}
