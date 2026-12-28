package io.github.efrul.ozersheli.nlu.lattice

import io.github.efrul.ozersheli.nlu.match.PlaceNames
import io.github.efrul.ozersheli.nlu.text.HebrewLetters
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.KeyboardLayout
import io.github.efrul.ozersheli.nlu.text.NormalizedText
import io.github.efrul.ozersheli.nlu.text.Token
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer
import java.util.TreeSet

internal enum class UnitKind {
    /** A whole token, the stem left after a proclitic split, or two tokens joined into a known word. */
    WORD,

    /** A proclitic letter split off a word, or a proclitic standing alone ("ל" in "ל 054…"). */
    PROCLITIC,

    /** A filler word or phrase. It can only be skipped, and only by the scopes that own it. */
    FILLER,

    /** Punctuation: skipped at no cost. */
    PUNCT,
}

/**
 * An edge of the [Lattice]: one way to read the input between two lattice nodes.
 *
 * @property surface the unit is exactly one input token.
 * @property weak a proclitic letter from a split whose stem is not a known word; usable only right before a slot.
 * @property known the key is in the [Vocabulary] (no fuzzy matching then).
 * @property join two input tokens read as one known word ("ל רשימת" → "לרשימת").
 * @property penalty added to the cost of matching this unit (the first word of a missing-space split, "אתהפנס").
 */
internal class LatticeUnit(
    val from: Int,
    val to: Int,
    val kind: UnitKind,
    val text: String,
    val key: String,
    val tokenType: TokenType?,
    val surface: Boolean,
    val weak: Boolean,
    val known: Boolean,
    val join: Boolean = false,
    val filler: FillerPhrase? = null,
    val penalty: Double = 0.0,
) {
    val skeleton: String = HebrewNormalizer.skeleton(key)

    /** Fuzzy matching is tried only for unknown Hebrew or Latin input words. */
    val fuzzyEligible: Boolean =
        kind == UnitKind.WORD && !known && !join && (tokenType == TokenType.WORD || tokenType == TokenType.LATIN)

    override fun toString(): String = "$from-$to:$kind:$text${if (weak) "(weak)" else ""}"
}

/**
 * The input as a graph of [LatticeUnit]s (docs/nlu/stage1-rules.md §1.3). Nodes sit at token boundaries and at
 * proclitic split points inside tokens; node ids grow from left to right, and the last node is the end of the input.
 */
internal class Lattice internal constructor(
    val normalized: NormalizedText,
    val tokens: List<Token>,
    private val nodeToken: IntArray,
    private val nodeOffset: IntArray,
    /** Units that start at each node. */
    val unitsFrom: Array<List<LatticeUnit>>,
    private val boundary: IntArray,
) {
    val size: Int get() = nodeToken.size
    val end: Int get() = nodeToken.size - 1

    /** Node at the start of token [tokenIndex] ([tokens].size gives the end node). */
    fun boundaryNode(tokenIndex: Int): Int = boundary[tokenIndex]

    fun tokenOf(node: Int): Int = nodeToken[node]

    fun offsetOf(node: Int): Int = nodeOffset[node]

    fun isBoundary(node: Int): Boolean = nodeOffset[node] == 0

    /** Normalized words from [start] (any node) to the boundary node [end], punctuation left out. */
    fun spanWords(start: Int, end: Int): List<String> {
        val from = nodeToken[start]
        val to = nodeToken[end]
        val out = ArrayList<String>(to - from)
        for (k in from until to) {
            val t = tokens[k]
            if (t.type == TokenType.PUNCT) continue
            out += if (k == from && nodeOffset[start] > 0) t.text.substring(nodeOffset[start]) else t.text
        }
        return out
    }

    /** Number of non-punctuation tokens the span touches. */
    fun spanWordCount(start: Int, end: Int): Int {
        var c = 0
        for (k in nodeToken[start] until nodeToken[end]) if (tokens[k].type != TokenType.PUNCT) c++
        return c
    }

    /**
     * Whether the span is one letter that stands alone and belongs to no word after it: the "ל" of "בבא קמא ל" is a page,
     * and that of "ל אמא" a proclitic.
     */
    fun isLoneLetter(start: Int, end: Int): Boolean {
        val said = (nodeToken[start] until nodeToken[end]).filter { tokens[it].type != TokenType.PUNCT }
        val letter = said.singleOrNull() ?: return false
        return isBoundary(start) && tokens[letter].type == TokenType.PROCLITIC && tokens[letter].text.length == 1
    }

    /** True when the span holds something besides punctuation and lone proclitics. */
    fun hasContent(start: Int, end: Int): Boolean {
        for (k in nodeToken[start] until nodeToken[end]) {
            val t = tokens[k]
            if (t.type != TokenType.PUNCT && t.type != TokenType.PROCLITIC) return true
        }
        return false
    }

    /** The original text of the span (what the user typed or said), with the mark that closes it: "תות (פרי)". */
    fun spanRaw(start: Int, end: Int): String {
        val last = endChar(end)
        val opened = normalized.text.getOrNull(last) == ')' && spanText(start, end).let { '(' in it && ')' !in it }
        return normalized.originalSpan(startChar(start), if (opened) last + 1 else last)
    }

    /** Whether a minus sign is written right before the span: "-40", and not "ב-40", "10-40" or a dash between words. */
    fun minusBefore(start: Int): Boolean {
        val at = startChar(start)
        return at > 0 && at < normalized.text.length && normalized.text[at - 1] == '-' &&
            (at == 1 || normalized.text[at - 2].isWhitespace())
    }

    /** The normalized text of the span. */
    fun spanText(start: Int, end: Int): String {
        val a = startChar(start)
        val b = endChar(end)
        return if (a >= b) "" else normalized.text.substring(a, b).trim()
    }

    private fun startChar(node: Int): Int {
        val t = nodeToken[node]
        if (t >= tokens.size) return normalized.text.length
        return tokens[t].startOf(nodeOffset[node])
    }

    private fun endChar(node: Int): Int {
        val t = nodeToken[node]
        return if (t == 0) 0 else tokens[t - 1].end
    }

    override fun toString(): String = unitsFrom.withIndex().joinToString("\n") { (i, u) -> "$i: $u" }
}

/**
 * Builds the [Lattice] of an input (docs/nlu/stage1-rules.md §1.3):
 * - every token as is;
 * - proclitic splits ("לרשימת" → ל + רשימת) when the stem is a known word ([Vocabulary.isKnownStem]), never for
 *   trap words or verb forms. Unknown stems get "weak" proclitic units only, used just before a slot ("ל{contact}"),
 *   and none when the whole word is known, unless a place that is known starts there ("למעלה אדומים");
 * - a standalone proclitic or word joined with the next word when the result is known ("ל רשימת" → "לרשימת");
 * - an unknown word read as two known words when a space is missing ("אתהפנס" → "את" + "הפנס"), with a penalty;
 * - filler words and phrases ("בבקשה", "אני רוצה ש"), and a word said twice in a row ("בטל בטל") as a filler.
 */
internal class LatticeBuilder(
    private val vocabulary: Vocabulary,
    fillers: List<FillerPhrase>,
    private val places: PlaceNames = PlaceNames.NONE,
) {
    private val fillersByFirst: Map<String, List<FillerPhrase>> = fillers.groupBy { it.keys.first() }

    private class RawUnit(
        val fromToken: Int,
        val fromOffset: Int,
        val toToken: Int,
        val toOffset: Int,
        val kind: UnitKind,
        val text: String,
        val key: String,
        val tokenType: TokenType?,
        val surface: Boolean,
        var weak: Boolean = false,
        val known: Boolean = false,
        val join: Boolean = false,
        val filler: FillerPhrase? = null,
        val penalty: Double = 0.0,
    )

    fun build(input: String): Lattice = build(HebrewNormalizer.normalize(input))

    fun build(input: NormalizedText): Lattice {
        val normalized = withoutSlips(input)
        val tokens = Tokenizer.tokenize(normalized)
        val n = tokens.size
        val offsets = Array(n + 1) { TreeSet<Int>().apply { add(0) } }
        val raw = ArrayList<RawUnit>()
        // The tokens that the request still starts at: after nothing but fillers and punctuation (leading fillers).
        val lead = BooleanArray(n + 1).also { it[0] = true }
        val tail = tail(tokens)
        for (i in 0 until n) {
            val t = tokens[i]
            if (lead[i] && t.type == TokenType.PUNCT) lead[i + 1] = true
            val kind = when (t.type) {
                TokenType.PUNCT -> UnitKind.PUNCT
                TokenType.PROCLITIC -> UnitKind.PROCLITIC
                else -> UnitKind.WORD
            }
            raw +=
                RawUnit(i, 0, i + 1, 0, kind, t.text, t.key, t.type, surface = true, known = vocabulary.isKnown(t.key))
            if (t.type == TokenType.WORD) {
                val split = splits(i, tokens, offsets[i], raw)
                if (!split) missingSpace(i, t, offsets[i], raw)
            }
            joins(i, tokens, raw)
            fillers(i, tokens, offsets, raw, lead, tail)
            if (isRepeat(tokens, i)) {
                raw += RawUnit(
                    i, 0, i + 1, 0, UnitKind.FILLER, t.text, t.key, null,
                    surface = true, known = true, filler = REPEAT,
                )
            }
        }
        return assemble(normalized, tokens, offsets, raw)
    }

    /** [input] with each word that has a final letter inside it as the known word that was meant, if there is one. */
    private fun withoutSlips(input: NormalizedText): NormalizedText {
        var text = input.text
        for (t in Tokenizer.tokenize(input)) {
            if (t.type != TokenType.WORD || t.text.length != t.end - t.start) continue
            val meant = KeyboardLayout.besideFinal(t.text).firstOrNull { isKnownWord(HebrewNormalizer.key(it)) }
            if (meant != null) text = text.replaceRange(t.start, t.end, meant)
        }
        return input.withText(text)
    }

    /** Whether [key] is a known word, alone or after proclitic letters. */
    private fun isKnownWord(key: String): Boolean = vocabulary.isKnown(key) ||
        HebrewLetters.PROCLITIC_STACKS.any { stack ->
            key.length - stack.length > MIN_PART && key.startsWith(stack) &&
                vocabulary.isKnown(key.substring(stack.length))
        }

    /**
     * The tokens after which the request has nothing but fillers and punctuation, from the end back (trailing
     * fillers): `tail[i]` is true when tokens i… are all such.
     */
    private fun tail(tokens: List<Token>): BooleanArray {
        val n = tokens.size
        val tail = BooleanArray(n + 1).also { it[n] = true }
        for (i in n - 1 downTo 0) {
            val t = tokens[i]
            tail[i] = (t.type == TokenType.PUNCT && tail[i + 1]) ||
                fillersByFirst[t.key].orEmpty().any { phrase ->
                    !phrase.leading && !phrase.lastIsProclitic && i + phrase.keys.size <= n &&
                        phrase.keys.indices.all { tokens[i + it].key == phrase.keys[it] } && tail[i + phrase.keys.size]
                }
        }
        return tail
    }

    /** Adds proclitic splits of token [i]; true when at least one has a known stem. */
    private fun splits(i: Int, tokens: List<Token>, offsets: TreeSet<Int>, raw: MutableList<RawUnit>): Boolean {
        val t = tokens[i]
        val key = t.key
        if (key.length < 3 || !HebrewLetters.isHebrewWord(key)) return false
        if (key in vocabulary.verbForms) return true
        val trap = key in vocabulary.traps
        val wholeKnown = trap || vocabulary.isKnown(key)
        var any = wholeKnown
        for (stack in HebrewLetters.PROCLITIC_STACKS) {
            if (key.length - stack.length < 2 || !t.text.startsWith(stack)) continue
            val stem = key.substring(stack.length)
            // No letter is glued to a hesitation: "לאה" is a name, and no "ל" and "אה".
            if (stem in HESITATIONS) continue
            val validated = !trap && vocabulary.isKnownStem(stem)
            // Nor to what is left of a place's name: "לוד" is no "ל" and "וד".
            val whole = wholeKnown || (places.isName(key) && !places.isName(stem))
            if (!validated && whole && !startsPlace(stem, tokens.subList(i + 1, tokens.size))) continue
            for (k in stack.indices) {
                offsets += k + 1
                val letter = stack[k].toString()
                raw += RawUnit(
                    i, k, i, k + 1, UnitKind.PROCLITIC, letter, letter, TokenType.PROCLITIC,
                    surface = false, weak = !validated,
                )
            }
            if (validated) {
                any = true
                raw += RawUnit(
                    i, stack.length, i + 1, 0, UnitKind.WORD, t.text.substring(stack.length), stem, t.type,
                    surface = false, known = true,
                )
            }
        }
        return any
    }

    /** Whether [stem] and the words of [rest] after it start with the name of a place ([PlaceNames.mayStart]). */
    private fun startsPlace(stem: String, rest: List<Token>): Boolean =
        places.mayStart(listOf(stem) + rest.filter { it.type != TokenType.PUNCT }.map { it.key })

    /**
     * An unknown word that is two known words written together ("אתהפנס" → "את" + "הפנס"): the second part may carry
     * proclitics ("ה" + "פנס"). The first part gets [MISSING_SPACE_PENALTY].
     */
    private fun missingSpace(i: Int, t: Token, offsets: TreeSet<Int>, raw: MutableList<RawUnit>) {
        val key = t.key
        if (key.length < MIN_JOINED || !HebrewLetters.isHebrewWord(key) || key.length != t.text.length) return
        for (k in MIN_PART until key.length - MIN_PART) {
            val left = key.substring(0, k)
            val right = key.substring(k)
            if (!vocabulary.isKnown(left)) continue
            val stems = HebrewLetters.PROCLITIC_STACKS.filter { stack ->
                right.length - stack.length >= MIN_PART && right.startsWith(stack) &&
                    vocabulary.isKnownStem(right.substring(stack.length))
            }
            val rightKnown = vocabulary.isKnown(right)
            if (!rightKnown && stems.isEmpty()) {
                thirdWord(i, t, k, offsets, raw)
                continue
            }
            offsets += k
            raw += RawUnit(
                i, 0, i, k, UnitKind.WORD, t.text.substring(0, k), left, t.type,
                surface = false, known = true, penalty = MISSING_SPACE_PENALTY,
            )
            raw +=
                RawUnit(
                    i, k, i + 1, 0, UnitKind.WORD,
                    t.text.substring(
                        k,
                    ),
                    right, t.type, surface = false, known = rightKnown,
                )
            for (stack in stems) {
                for (j in stack.indices) {
                    offsets += k + j + 1
                    val letter = stack[j].toString()
                    raw += RawUnit(
                        i, k + j, i, k + j + 1, UnitKind.PROCLITIC, letter, letter, TokenType.PROCLITIC,
                        surface = false,
                    )
                }
                raw += RawUnit(
                    i, k + stack.length, i + 1, 0, UnitKind.WORD, t.text.substring(k + stack.length),
                    right.substring(stack.length), t.type, surface = false, known = true,
                )
            }
        }
    }

    /**
     * Three known words written together ("תכבהאתהפנס" → "תכבה" + "את" + "הפנס"): after a known first part of length
     * [k], the rest splits into two known words, the last with or without proclitics. The first two parts get
     * [MISSING_SPACE_PENALTY] each.
     */
    private fun thirdWord(i: Int, t: Token, k: Int, offsets: TreeSet<Int>, raw: MutableList<RawUnit>) {
        val key = t.key
        val rest = key.substring(k)
        if (rest.length < MIN_JOINED) return
        for (m in MIN_PART until rest.length - MIN_PART + 1) {
            val mid = rest.substring(0, m)
            val last = rest.substring(m)
            if (last.length < MIN_PART || !vocabulary.isKnown(mid)) continue
            val stack = HebrewLetters.PROCLITIC_STACKS.firstOrNull { st ->
                last.length - st.length >= MIN_PART && last.startsWith(st) &&
                    vocabulary.isKnownStem(last.substring(st.length))
            }
            if (!vocabulary.isKnown(last) && stack == null) continue
            offsets += k
            offsets += k + m
            raw += RawUnit(
                i, 0, i, k, UnitKind.WORD, t.text.substring(0, k), key.substring(0, k), t.type,
                surface = false, known = true, penalty = MISSING_SPACE_PENALTY,
            )
            raw += RawUnit(
                i, k, i, k + m, UnitKind.WORD, t.text.substring(k, k + m), mid, t.type,
                surface = false, known = true, penalty = MISSING_SPACE_PENALTY,
            )
            if (vocabulary.isKnown(last)) {
                raw += RawUnit(
                    i, k + m, i + 1, 0, UnitKind.WORD, t.text.substring(k + m), last, t.type,
                    surface = false, known = true,
                )
            }
            if (stack != null) {
                for (j in stack.indices) {
                    offsets += k + m + j + 1
                    val letter = stack[j].toString()
                    raw += RawUnit(
                        i, k + m + j, i, k + m + j + 1, UnitKind.PROCLITIC, letter, letter, TokenType.PROCLITIC,
                        surface = false,
                    )
                }
                raw += RawUnit(
                    i, k + m + stack.length, i + 1, 0, UnitKind.WORD, t.text.substring(k + m + stack.length),
                    last.substring(stack.length), t.type, surface = false, known = true,
                )
            }
            return
        }
    }

    /** The same word as the previous word ("בטל בטל", "רגע, רגע"): a stutter or an ASR repeat. */
    private fun isRepeat(tokens: List<Token>, i: Int): Boolean {
        val t = tokens[i]
        if (t.type != TokenType.WORD && t.type != TokenType.LATIN) return false
        var j = i - 1
        while (j >= 0 && tokens[j].type == TokenType.PUNCT) j--
        return j >= 0 && tokens[j].key == t.key
    }

    private fun joins(i: Int, tokens: List<Token>, raw: MutableList<RawUnit>) {
        if (i + 1 >= tokens.size) return
        val a = tokens[i]
        val b = tokens[i + 1]
        if (b.type != TokenType.WORD || (a.type != TokenType.PROCLITIC && a.type != TokenType.WORD)) return
        val joined = a.key + b.key
        if (!vocabulary.isKnown(joined)) return
        raw += RawUnit(
            i, 0, i + 2, 0, UnitKind.WORD, a.text + b.text, joined, TokenType.WORD,
            surface = false, known = true, join = true,
        )
    }

    private fun fillers(
        i: Int,
        tokens: List<Token>,
        offsets: Array<TreeSet<Int>>,
        raw: MutableList<RawUnit>,
        lead: BooleanArray,
        tail: BooleanArray,
    ) {
        val t = tokens[i]
        // A one-word filler after a split proclitic ("ובבקשה").
        for (o in offsets[i]) {
            if (o == 0) continue
            val rest = t.key.substring(o)
            for (phrase in fillersByFirst[rest].orEmpty()) {
                if (phrase.keys.size == 1 && !phrase.lastIsProclitic && !phrase.leading && !phrase.trailing) {
                    raw += RawUnit(
                        i, o, i + 1, 0, UnitKind.FILLER, t.text.substring(o), rest, null,
                        surface = false, known = true, filler = phrase,
                    )
                }
            }
        }
        for (phrase in fillersByFirst[t.key].orEmpty()) {
            if (phrase.leading && !lead[i]) continue
            var j = i
            var endToken = -1
            var endOffset = 0
            val m = phrase.keys.size
            for (k in 0 until m) {
                val pk = phrase.keys[k]
                if (k == m - 1 && phrase.lastIsProclitic) {
                    val next = tokens.getOrNull(j) ?: break
                    if (next.type == TokenType.PROCLITIC && next.key == pk) {
                        endToken = j + 1
                    } else if (next.type == TokenType.WORD && next.key.length - pk.length >= 2 &&
                        next.text.startsWith(pk)
                    ) {
                        endToken = j
                        endOffset = pk.length
                    }
                    break
                }
                if (tokens.getOrNull(j)?.key != pk) break
                j++
                if (k == m - 1) endToken = j
            }
            if (endToken < 0) continue
            if (phrase.trailing && (endOffset > 0 || !tail[endToken])) continue
            if (endOffset > 0) offsets[endToken] += endOffset
            if (lead[i] && endOffset == 0) lead[endToken] = true
            raw += RawUnit(
                i, 0, endToken, endOffset, UnitKind.FILLER,
                phrase.keys.joinToString(
                    " ",
                ),
                phrase.keys.joinToString(" "),
                null, surface = m == 1 && endOffset == 0, known = true, filler = phrase,
            )
        }
    }

    private fun assemble(
        normalized: NormalizedText,
        tokens: List<Token>,
        offsets: Array<TreeSet<Int>>,
        raw: List<RawUnit>,
    ): Lattice {
        val n = tokens.size
        val ids = Array(n + 1) { HashMap<Int, Int>() }
        val nodeToken = ArrayList<Int>()
        val nodeOffset = ArrayList<Int>()
        val boundary = IntArray(n + 1)
        for (i in 0..n) {
            val offs = if (i == n) listOf(0) else offsets[i].toList()
            for (o in offs) {
                ids[i][o] = nodeToken.size
                if (o == 0) boundary[i] = nodeToken.size
                nodeToken += i
                nodeOffset += o
            }
        }
        val units = Array(nodeToken.size) { ArrayList<LatticeUnit>() }
        val seen = HashMap<String, LatticeUnit>()
        for (r in raw) {
            val from = ids[r.fromToken][r.fromOffset] ?: continue
            val to = ids[r.toToken][r.toOffset] ?: continue
            val unit = LatticeUnit(
                from, to, r.kind, r.text, r.key, r.tokenType, r.surface, r.weak, r.known, r.join, r.filler, r.penalty,
            )
            val id = "$from:$to:${r.kind}:${r.key}:${r.filler?.hashCode() ?: 0}"
            val prev = seen[id]
            if (prev != null) {
                // The same proclitic letter from several stacks: validated wins over weak.
                if (prev.weak && !unit.weak) {
                    units[from].remove(prev)
                    units[from] += unit
                    seen[id] = unit
                }
                continue
            }
            seen[id] = unit
            units[from] += unit
        }
        return Lattice(
            normalized,
            tokens,
            nodeToken.toIntArray(),
            nodeOffset.toIntArray(),
            Array(units.size) { units[it] },
            boundary,
        )
    }

    private companion object {
        /** Shortest word tried as two words written together, and the shortest part. */
        const val MIN_JOINED = 5
        const val MIN_PART = 2
        const val MISSING_SPACE_PENALTY = 0.1

        /** The sounds between words, of the lexicon's fillers. */
        val HESITATIONS: Set<String> = setOf("אה", "אהה", "אהמ", "אמ", "אממ", "אמממ", "הממ")

        /** The filler used for a repeated word. */
        val REPEAT = FillerPhrase(listOf("…"), lastIsProclitic = false, global = true, scopes = IntArray(0))
    }
}
