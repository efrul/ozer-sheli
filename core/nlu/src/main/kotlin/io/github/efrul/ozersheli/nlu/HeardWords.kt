package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer

/** One personal hearing fix (docs/platform/speech.md §5.1): where speech recognition writes [heard], [meant] was said. */
data class HeardFix(val heard: String, val meant: String)

/**
 * The words that speech recognition always hears wrong from this user, such as an unusual name. They are put right in
 * what was said before it is understood, and never in what was typed.
 */
object HeardWords {
    /**
     * [said] with every [HeardFix.heard] of [fixes] written as it was meant, also after proclitics ("לנועה" → "לנועם").
     * Only whole words are replaced, longer fixes first, and a word that was replaced is not looked at again.
     */
    fun fix(said: String, fixes: List<HeardFix>): String {
        if (fixes.isEmpty()) return said
        val words = wordsOf(said)
        val byLength = fixes.map { it to keysOf(it.heard) }.filter { it.second.isNotEmpty() }
            .sortedByDescending { it.second.size }
        val out = StringBuilder()
        var from = 0
        var i = 0
        while (i < words.size) {
            val found = byLength.firstNotNullOfOrNull { (fix, keys) ->
                prefixBefore(words, i, keys)?.let { Triple(fix, it, keys.size) }
            }
            if (found == null) {
                i++
                continue
            }
            val (fix, prefix, count) = found
            out.append(said, from, words[i].start).append(prefix).append(fix.meant.trim())
            from = words[i + count - 1].end
            i += count
        }
        return out.append(said, from, said.length).toString()
    }

    /**
     * What to learn from [written], which was typed right after [said] was heard: the few words that differ, when all the
     * others are the same and these sound alike. "תתקשרו לנועה" and then "תתקשרו לנועם" gives נועה → נועם. Null when
     * something else was asked, or nothing says that it was heard wrong.
     */
    fun difference(said: String, written: String): HeardFix? {
        val a = wordsOf(said)
        val b = wordsOf(written)
        var start = 0
        while (start < minOf(a.size, b.size) && a[start].key == b[start].key) start++
        var end = 0
        while (end < minOf(a.size, b.size) - start && a[a.size - 1 - end].key == b[b.size - 1 - end].key) end++
        val heard = a.subList(start, a.size - end)
        val meant = b.subList(start, b.size - end)
        if (start + end == 0 || heard.isEmpty() || meant.isEmpty()) return null
        if (maxOf(heard.size, meant.size) > MOST_WORDS || (heard + meant).any { word -> word.key.any(Char::isDigit) }) {
            return null
        }
        if (!alike(heard.joinToString("") { it.key }, meant.joinToString("") { it.key })) return null
        val letters = if (listOf(heard, meant).all { startsWithTo(it.first().key) }) 1 else 0
        return HeardFix(
            said.substring(heard.first().start + letters, heard.last().end),
            written.substring(meant.first().start + letters, meant.last().end),
        )
    }

    /** Whether [fix] says anything: two names that are not the same one. */
    fun isFix(fix: HeardFix): Boolean =
        keysOf(fix.heard).let { it.isNotEmpty() && it != keysOf(fix.meant) } && keysOf(fix.meant).isNotEmpty()

    /** Whether [a] and [b] are the same words, however they are written. */
    fun same(a: String, b: String): Boolean = keysOf(a) == keysOf(b)

    private class Word(val key: String, val start: Int, val end: Int)

    private fun wordsOf(text: String): List<Word> = WORD.findAll(text)
        .map { Word(HebrewNormalizer.key(it.value), it.range.first, it.range.last + 1) }
        .toList()

    private fun keysOf(text: String): List<String> = wordsOf(text).map { it.key }

    /** The proclitics of the word [at] when the words from it are [keys], or null when they are not. */
    private fun prefixBefore(words: List<Word>, at: Int, keys: List<String>): String? {
        if (at + keys.size > words.size) return null
        if ((1 until keys.size).any { words[at + it].key != keys[it] }) return null
        val first = words[at].key
        if (first == keys[0]) return ""
        val before = first.removeSuffix(keys[0])
        val isPrefix = before.length in 1..MOST_LETTERS && before.length + keys[0].length == first.length &&
            before.all { it in PROCLITICS } && keys[0].length > 1
        return before.takeIf { isPrefix }
    }

    /**
     * "לנועה" and "לנועם" are נועה and נועם. In "ליאור" the ל is of the name, and the fix is right without it too, since
     * [fix] finds the rest of the word after a ל. A short rest could be any word.
     */
    private fun startsWithTo(key: String): Boolean = key.length > SHORTEST_NAME && key.startsWith("ל")

    /**
     * Whether one of the words of [fix] could be heard as the other: "נועה" and "נועם", and not "שאני" and "בא" of
     * "אמרתי לך שאני לא בא".
     */
    fun soundAlike(fix: HeardFix): Boolean =
        alike(keysOf(fix.heard).joinToString(""), keysOf(fix.meant).joinToString(""))

    /** Whether at most half of the letters differ: a mind that was changed ("לאמא", "לרונית") differs in more. */
    private fun alike(a: String, b: String): Boolean = distance(a, b) * 2 <= maxOf(a.length, b.length)

    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val next = IntArray(b.length + 1)
            next[0] = i + 1
            for (j in b.indices) {
                next[j + 1] = minOf(row[j] + if (a[i] == b[j]) 0 else 1, row[j + 1] + 1, next[j] + 1)
            }
            row = next
        }
        return row[b.length]
    }

    private const val MOST_WORDS = 3
    private const val MOST_LETTERS = 2
    private const val PROCLITICS = "ולבכמשה"
    private const val SHORTEST_NAME = 3
    private val WORD = Regex("[\\p{L}\\p{N}](?:[\\p{L}\\p{M}\\p{N}'\"׳״]*[\\p{L}\\p{M}\\p{N}'׳])?")
}
