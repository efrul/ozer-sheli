package io.github.efrul.ozersheli.nlu.lattice

import io.github.efrul.ozersheli.nlu.text.HebrewLetters
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer

/**
 * Every word the recognizer knows: template words, verb forms, rule words, list values, fillers and the words of the
 * slot parsers (numbers, units, dates…). All entries are comparison keys ([HebrewNormalizer.key]).
 *
 * The lattice splits a proclitic off a word only when the rest is known ([isKnownStem]), and fuzzy matching is tried
 * only for words that are not known (docs/nlu/stage1-rules.md §1.3, §3.1).
 */
internal class Vocabulary(
    words: Set<String>,
    /** Verb forms are never split: the ה of "הדלק" or "התקשר" is not an article. */
    val verbForms: Set<String>,
    /** Words that are never split ("בית", "לחם"…). */
    val traps: Set<String>,
) {
    val words: Set<String> = words + verbForms

    private val skeletons: Set<String> = this.words.asSequence()
        .filter { it.length >= MIN_SKELETON_WORD && HebrewLetters.isHebrewLetter(it[0]) }
        .map { HebrewNormalizer.skeleton(it) }
        .toHashSet()

    /** Known Latin words ("wifi", "whatsapp"), for the keyboard-layout check. */
    val latinWords: Set<String> = this.words.filterTo(HashSet()) { w -> w.isNotEmpty() && w.all { it in 'a'..'z' } }

    fun isKnown(key: String): Boolean = key in words

    /** True when [key] is a known word or a ktiv male/haser variant of one ("כישלון" for "כשלון"). */
    fun isKnownStem(key: String): Boolean =
        key in words || (key.length >= MIN_SKELETON_WORD && HebrewNormalizer.skeleton(key) in skeletons)

    private companion object {
        const val MIN_SKELETON_WORD = 4
    }
}

/**
 * A filler word or phrase ("בבקשה", "אני רוצה ש"). [keys] are its token keys; when [lastIsProclitic] the last key is
 * a proclitic glued to the next word ("אני רוצה ש" + "תזכיר"). It may be skipped by templates of every scope when
 * [global], otherwise only by the listed [scopes] (pack fillers, docs/nlu/stage1-rules.md §2.2). A [leading] one is a
 * filler only at the start of the request ("טוב", "שלום"), and a [trailing] one only at its end ("תודה").
 */
internal class FillerPhrase(
    val keys: List<String>,
    val lastIsProclitic: Boolean,
    val global: Boolean,
    val scopes: IntArray,
    val leading: Boolean = false,
    val trailing: Boolean = false,
) {
    fun ownedBy(scope: Int): Boolean = global || scopes.contains(scope)
}
