package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer

/**
 * Whether a request is one of the phrases the user chose for something of their own: "לילה טוב" of "כשאני אומר לילה טוב
 * תכבו את הפנס", or the name of an action. It is that phrase when it says its words, and nothing else but what people
 * say around any request (the fillers of [lexicon]): "היי עוזר, לילה טוב בבקשה". Punctuation, vowel marks and the ו and
 * י of ktiv male do not matter ("בוקר" and "בקר").
 *
 * The words themselves have to be those: no other word is close enough, since what runs is not asked about.
 */
class SaidPhrases(lexicon: Lexicon) {
    private val before = phrases(lexicon.fillers + lexicon.leadingFillers)
    private val after = phrases(lexicon.fillers + lexicon.trailingFillers)

    /** Whether [request] says [phrase]; never for a phrase without words. */
    fun isSaid(phrase: String, request: String): Boolean {
        val kept = words(phrase)
        val said = words(request)
        if (kept.isEmpty() || said.isEmpty()) return false
        if (same(said, kept)) return true
        // Fillers that were kept with the phrase ("לילה טוב בבקשה") are not asked for either.
        val wanted = listOf(kept) + inner(kept)
        return (listOf(said) + inner(said)).any { words -> wanted.any { same(words, it) } }
    }

    /** What is left of [words] without the fillers at its start, at its end, or at both, some of them or all. */
    private fun inner(words: List<String>): List<List<String>> {
        val starts = reach(words, before)
        val ends = reach(words.asReversed(), after.map { it.asReversed() }).map { words.size - it }
        return starts.flatMap { start -> ends.filter { it > start }.map { words.subList(start, it) } }
            .filter { it.size < words.size }
    }

    /** The places in [words] that runs of [fillers] from its first word on lead to, itself included. */
    private fun reach(words: List<String>, fillers: List<List<String>>): Set<Int> {
        val reached = linkedSetOf(0)
        val open = ArrayDeque(reached)
        while (open.isNotEmpty()) {
            val at = open.removeFirst()
            for (filler in fillers) {
                val end = at + filler.size
                if (end <= words.size && words.subList(at, end) == filler && reached.add(end)) open.addLast(end)
            }
        }
        return reached
    }

    private fun same(a: List<String>, b: List<String>): Boolean =
        a.size == b.size && a.indices.all { a[it] == b[it] || isSpelling(a[it], b[it]) }

    /** Whether [a] and [b] are one word with and without its ו and י: "בוקר" and "בקר". */
    private fun isSpelling(a: String, b: String): Boolean = maxOf(a.length, b.length) >= MIN_SPELLING &&
        HebrewNormalizer.skeleton(a).let { it.length >= MIN_SKELETON && it == HebrewNormalizer.skeleton(b) }

    private fun phrases(texts: Collection<String>): List<List<String>> =
        texts.map(::words).filter { it.isNotEmpty() }.distinct()

    private fun words(text: String): List<String> = Tokenizer.tokenize(HebrewNormalizer.normalize(text))
        .filter { it.type != TokenType.PUNCT }
        .map { it.key }

    private companion object {
        /** Shorter words with the same letters but ו and י are often other words: "שיר" and "שר", "אוכל" and "אכל". */
        const val MIN_SPELLING = 4
        const val MIN_SKELETON = 3
    }
}
