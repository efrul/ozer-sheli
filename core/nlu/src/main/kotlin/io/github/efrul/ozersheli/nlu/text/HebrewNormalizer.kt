package io.github.efrul.ozersheli.nlu.text

import java.text.Normalizer

/**
 * Normalized text plus a map back to the original string, so slot values can return the user's own text.
 *
 * @property original the text as typed or transcribed.
 * @property text the normalized text (see [HebrewNormalizer.normalize]).
 */
class NormalizedText internal constructor(
    val original: String,
    val text: String,
    /** offsets[i] = index in [original] where normalized char i came from; offsets[text.length] = original.length. */
    private val offsets: IntArray,
) {
    /** Index in [original] of the source of normalized character [index] (or the original length at the end). */
    fun originalIndex(index: Int): Int = offsets[index.coerceIn(0, text.length)]

    /**
     * The original text behind the normalized range [start, end), including any niqqud the user typed,
     * trimmed of surrounding whitespace and invisible format characters.
     */
    fun originalSpan(start: Int, end: Int): String {
        if (start >= end) return ""
        val from = offsets[start.coerceIn(0, text.length)]
        val to = offsets[end.coerceIn(0, text.length)]
        if (from >= to) return ""
        return original.substring(from, to).trim {
            it.isWhitespace() ||
                Character.getType(it) == Character.FORMAT.toInt()
        }
    }

    /** The same input with [text], of the same length, as its normalized text: the map to the original stays. */
    internal fun withText(text: String): NormalizedText {
        require(text.length == this.text.length) { "the text must keep its length" }
        return if (text == this.text) this else NormalizedText(original, text, offsets)
    }

    override fun toString(): String = text
}

/**
 * Hebrew text normalization (docs/nlu/stage1-rules.md §1.1).
 *
 * [normalize] keeps an offset map; [key] and [skeleton] build comparison keys without changing the text.
 */
object HebrewNormalizer {
    private const val MAQAF = '־'
    private const val SOF_PASUQ = '׃'

    /**
     * Normalizes [input]:
     * 1. NFKD, then removes nonspacing marks (niqqud, cantillation) and format characters (RLM, LRM, ZWJ…).
     * 2. Yiddish ligatures װ→וו, ױ→וי, ײ→יי; maqaf and other dashes → `-`.
     * 3. Geresh `'` `’` `‘` `` ` `` `´` → `׳` after a Hebrew letter; gershayim `"` `“` `”` `''` → `״` between Hebrew letters.
     * 4. Latin letters to lower case; runs of whitespace to one space; trimmed.
     *
     * Final letters are kept: comparisons use [key].
     */
    fun normalize(input: String): NormalizedText {
        // Pass 1: decomposition, mark removal, ligatures, dashes, lower case.
        val chars = StringBuilder(input.length)
        val src = IntArrayBuilder(input.length + 1)
        var i = 0
        while (i < input.length) {
            // Most of the text is Hebrew letters, and none of the steps below changes one.
            if (HebrewLetters.isHebrewLetter(input[i])) {
                chars.append(input[i])
                src.add(i)
                i++
                continue
            }
            val cp = input.codePointAt(i)
            val count = Character.charCount(cp)
            // Quote-like characters are kept as they are: NFKD would turn ´ into a space plus a mark.
            val decomposed = if (cp < 0x80 || isQuoteLike(cp)) {
                String(Character.toChars(cp))
            } else {
                Normalizer.normalize(String(Character.toChars(cp)), Normalizer.Form.NFKD)
            }
            for (c in decomposed) {
                when {
                    isDroppedMark(c) -> Unit

                    c == 'װ' -> repeat(2) {
                        chars.append('ו')
                        src.add(i)
                    }

                    c == 'ױ' -> {
                        chars.append('ו')
                        src.add(i)
                        chars.append('י')
                        src.add(i)
                    }

                    c == 'ײ' -> repeat(2) {
                        chars.append('י')
                        src.add(i)
                    }

                    c == MAQAF || isDash(c) -> {
                        chars.append('-')
                        src.add(i)
                    }

                    c == SOF_PASUQ -> {
                        chars.append('.')
                        src.add(i)
                    }

                    c == '׀' || c == '׆' -> Unit

                    // paseq, nun hafukha
                    else -> {
                        chars.append(Character.toLowerCase(c))
                        src.add(i)
                    }
                }
            }
            i += count
        }
        // Pass 2: quotes and whitespace.
        val out = StringBuilder(chars.length)
        val map = IntArrayBuilder(chars.length + 1)
        var j = 0
        while (j < chars.length) {
            val c = chars[j]
            val prev = if (out.isEmpty()) ' ' else out[out.length - 1]
            when {
                HebrewLetters.isHebrewLetter(c) -> {
                    out.append(c)
                    map.add(src[j])
                }

                c.isWhitespace() || Character.isSpaceChar(c) -> {
                    if (out.isNotEmpty() && prev != ' ') {
                        out.append(' ')
                        map.add(src[j])
                    }
                }

                c == '\'' && j + 1 < chars.length && chars[j + 1] == '\'' &&
                    HebrewLetters.isHebrewLetter(prev) && j + 2 < chars.length &&
                    HebrewLetters.isHebrewLetter(chars[j + 2]) -> {
                    out.append(HebrewLetters.GERSHAYIM)
                    map.add(src[j])
                    j++
                }

                isGershayimCandidate(c) -> {
                    val next = if (j + 1 < chars.length) chars[j + 1] else ' '
                    val between = HebrewLetters.isHebrewLetter(prev) && HebrewLetters.isHebrewLetter(next)
                    out.append(if (between) HebrewLetters.GERSHAYIM else '"')
                    map.add(src[j])
                }

                isGereshCandidate(c) -> {
                    out.append(if (HebrewLetters.isHebrewLetter(prev)) HebrewLetters.GERESH else '\'')
                    map.add(src[j])
                }

                else -> {
                    out.append(c)
                    map.add(src[j])
                }
            }
            j++
        }
        while (out.isNotEmpty() && out[out.length - 1] == ' ') {
            out.setLength(out.length - 1)
            map.removeLast()
        }
        map.add(input.length)
        return NormalizedText(input, out.toString(), map.toArray())
    }

    /**
     * Comparison key for a single normalized word: final letters folded to regular ones (ך→כ…),
     * geresh/gershayim and ASCII quotes removed. "סופ״ש" and "סופש" share a key; so do "שלום" and "שלומ".
     */
    fun key(word: String): String {
        var plain = true
        for (c in word) {
            if (HebrewLetters.isFinal(c) || c == HebrewLetters.GERESH || c == HebrewLetters.GERSHAYIM || c == '"' ||
                c == '\''
            ) {
                plain = false
                break
            }
        }
        if (plain) return word
        val sb = StringBuilder(word.length)
        for (c in word) {
            if (c == HebrewLetters.GERESH || c == HebrewLetters.GERSHAYIM || c == '"' || c == '\'') continue
            sb.append(HebrewLetters.foldFinal(c))
        }
        return sb.toString()
    }

    /**
     * Skeleton key for spelling-tolerant lookup: the [key] without ו/י after the first letter, so ktiv male and
     * ktiv haser meet ("כישלון" = "כשלון", "ייתכן" = "יתכן", "תזכיר" = "תזכר"). Non-Hebrew words are returned as their key.
     */
    fun skeleton(word: String): String {
        val k = key(word)
        if (k.isEmpty() || !HebrewLetters.isHebrewLetter(k[0])) return k
        val sb = StringBuilder(k.length)
        sb.append(k[0])
        for (idx in 1 until k.length) {
            val c = k[idx]
            if (c == 'ו' || c == 'י') continue
            sb.append(c)
        }
        return sb.toString()
    }

    private fun isDroppedMark(c: Char): Boolean {
        val type = Character.getType(c)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt() ||
            type == Character.FORMAT.toInt()
    }

    private fun isQuoteLike(cp: Int): Boolean =
        cp == 0x00B4 || cp == 0x02B9 || cp == 0x02BC || cp == 0x2018 || cp == 0x2019 ||
            cp == 0x201C || cp == 0x201D || cp == 0x201E || cp == 0x05F3 || cp == 0x05F4

    private fun isDash(c: Char): Boolean = c in '‐'..'―' || c == '−' || c == '﹣' || c == '－'

    private fun isGereshCandidate(c: Char): Boolean =
        c == '\'' || c == '’' || c == '‘' || c == '`' || c == '´' || c == HebrewLetters.GERESH

    private fun isGershayimCandidate(c: Char): Boolean =
        c == '"' || c == '“' || c == '”' || c == '„' || c == HebrewLetters.GERSHAYIM
}

/** Minimal growable int array (avoids boxing in the normalizer's offset maps). */
internal class IntArrayBuilder(capacity: Int) {
    private var data = IntArray(maxOf(4, capacity))
    var size: Int = 0
        private set

    fun add(value: Int) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = value
    }

    fun removeLast() {
        if (size > 0) size--
    }

    operator fun get(index: Int): Int = data[index]

    fun toArray(): IntArray = data.copyOf(size)
}
