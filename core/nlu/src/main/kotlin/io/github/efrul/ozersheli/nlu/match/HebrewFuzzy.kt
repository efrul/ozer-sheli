package io.github.efrul.ozersheli.nlu.match

import io.github.efrul.ozersheli.nlu.text.HebrewLetters
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer

/**
 * Hebrew-aware fuzzy word comparison (docs/nlu/stage1-rules.md §3.1).
 *
 * - Weighted Damerau-Levenshtein (optimal string alignment) over [HebrewNormalizer.key]s, so final letters cost 0.
 * - Substitution costs for confusable pairs and insertion/deletion costs per letter come from
 *   [io.github.efrul.ozersheli.nlu.Lexicon.confusions] (two-letter keys are pairs, one-letter keys are indels), for
 *   Hebrew letters.
 *   Without data: ו/י insertion or deletion costs 0.25, every other edit 1, a transposition 0.75.
 * - Inflection: words with the same stem (3+ letters) and different gender/number suffixes
 *   (-, ה, ת, י, ית, ים, ות) cost 0.3 ("מכוונים" / "מכוונות").
 * - Length thresholds: up to 3 letters only exact; 4–6 letters up to cost 1; 7+ up to cost 2.
 * - A word that people say ([io.github.efrul.ozersheli.nlu.Lexicon.words]) is no misspelling of another one: "קניון" is
 *   not "קנינו". Only a sound-alike letter, or another form of the same word, makes it one.
 */
class HebrewFuzzy(confusions: Map<String, Double> = emptyMap(), words: Set<String> = emptySet()) {
    // The cost of each edit, by the places of its letters ([place]). One request compares thousands of pairs of words.
    private val substitution = DoubleArray(PLACES * PLACES) { 1.0 }
    private val indel = DoubleArray(PLACES) { 1.0 }
    private val words: Set<String> = words.mapTo(HashSet()) { HebrewNormalizer.key(it) }

    init {
        indel[place('ו')] = DEFAULT_VAV_YOD
        indel[place('י')] = DEFAULT_VAV_YOD
        for ((pair, cost) in confusions) {
            val k = HebrewNormalizer.key(pair)
            if (!HebrewLetters.isHebrewWord(k)) continue
            when (k.length) {
                1 -> indel[place(k[0])] = cost

                2 -> {
                    substitution[place(k[0]) * PLACES + place(k[1])] = cost
                    substitution[place(k[1]) * PLACES + place(k[0])] = cost
                }
            }
        }
    }

    /** The cheapest edit of the letter in each place. */
    private val cheapest = DoubleArray(PLACES) { letter ->
        minOf(indel[letter], (0 until PLACES).minOf { substitution[letter * PLACES + it] })
    }

    /** Largest edit cost allowed between two keys, by the shorter one's length. */
    fun maxCost(a: String, b: String): Double {
        val n = minOf(a.length, b.length)
        return when {
            // Three letters: one sound-alike letter only ("פטח" for "פתח", "מכר" for "מחר"), as speech recognition
            // writes them; any other change makes another word.
            n == 3 && a.length == b.length -> SOUND_ALIKE_MAX

            n <= 3 -> 0.0

            n <= 6 -> 1.0

            else -> 2.0
        }
    }

    /**
     * The edit cost of reading [input] as [expected] (0 when equal), or null when it is not a way to write it: they are
     * too far apart, or [input] is another word that people say.
     */
    fun distance(input: String, expected: String): Double? {
        if (input == expected) return 0.0
        val max = maxCost(input, expected)
        if (max <= 0.0) return null
        if (kotlin.math.abs(input.length - expected.length) > 2 * max + 1) return null
        val cost = cost(input, expected, max)
        return cost.takeIf { it <= max && !(it > SOUND_ALIKE_MAX && isAnotherWord(input, expected)) }
    }

    /** [distance] as the weight that a fuzzy match loses (0.1–0.5), 0 for equal keys, or null. */
    fun penalty(input: String, expected: String): Double? =
        distance(input, expected)?.let { if (it == 0.0) 0.0 else penaltyFor(it) }

    /**
     * Whether [input], which has the letters of [expected] but for ו and י, may be a way to spell it. A word that people
     * say has more of them or fewer ("תכנית", "תוכנית"), and not one in another place ("קניון", "קנינו").
     */
    fun maySpell(input: String, expected: String): Boolean =
        !isSaid(input) || input.isWithin(expected) || expected.isWithin(input)

    /**
     * Whether [input] is a word that people say and not [expected] in another form: "קניון" is not "קנינו", and "בחתונה"
     * is not "בתחנה", but "הקניות" is "קניות" and "האוטומציה" is "אוטומציות".
     */
    private fun isAnotherWord(input: String, expected: String): Boolean = isSaid(input) &&
        stems(expected).none { b -> stems(input).any { a -> cost(a, b, SOUND_ALIKE_MAX) <= SOUND_ALIKE_MAX } }

    /** Whether [key] is a word that people say as it is. */
    fun isWord(key: String): Boolean = key in words

    /** Whether [key] is a noun: people say it both with ה and without ("תחנה" and "התחנה"), unlike a name ("הרצל"). */
    fun isNoun(key: String): Boolean = key.removePrefix(THE).let { it in words && THE + it in words }

    /** Whether [key] is a word that people say, alone or after proclitic letters. */
    private fun isSaid(key: String): Boolean = words.isNotEmpty() && stems(key).any { it in words }

    /** Whether the letters of this key are in [other] in this order. */
    private fun String.isWithin(other: String): Boolean {
        var at = 0
        for (c in other) if (at < length && this[at] == c) at++
        return at == length
    }

    /** [key], and what is left of it after one and two proclitic letters. */
    private fun stems(key: String): List<String> = (0..minOf(MAX_PROCLITICS, key.length - MIN_STEM))
        .filter { from -> (0 until from).all { key[it] in PROCLITICS } }
        .map { key.substring(it) }

    /** Edit cost between keys [a] and [b]; returns a value above [max] as soon as it is clear the cost exceeds it. */
    fun cost(a: String, b: String, max: Double = Double.MAX_VALUE): Double {
        if (a == b) return 0.0
        val inflection = inflectionCost(a, b)
        val limit = if (inflection != null) minOf(max, inflection) else max
        val edit = editCost(a, b, limit)
        return if (inflection != null) minOf(inflection, edit) else edit
    }

    private fun inflectionCost(a: String, b: String): Double? {
        // The stem is the start of both, of three letters or more.
        if (a.length < 3 || b.length < 3 || a[0] != b[0] || a[1] != b[1] || a[2] != b[2]) return null
        for (sa in SUFFIXES) {
            if (!a.endsWith(sa)) continue
            val stemA = a.substring(0, a.length - sa.length)
            if (stemA.length < 3) continue
            for (sb in SUFFIXES) {
                if (sb == sa || !b.endsWith(sb)) continue
                if (b.length - sb.length == stemA.length && b.startsWith(stemA)) return INFLECTION_COST
            }
        }
        return null
    }

    private fun editCost(a: String, b: String, max: Double): Double {
        // Every letter that only one of the words has takes an edit of its own, so most pairs are too far apart already.
        val inA = letters(a)
        val inB = letters(b)
        val least = maxOf(leastCost(inA and inB.inv()), leastCost(inB and inA.inv()))
        if (least > max + ROUNDING) return least
        val n = a.length
        val m = b.length
        var prev2 = DoubleArray(m + 1)
        var prev = DoubleArray(m + 1)
        var cur = DoubleArray(m + 1)
        val places = IntArray(m) { place(b[it]) }
        for (j in 1..m) prev[j] = prev[j - 1] + indel[places[j - 1]]
        for (i in 1..n) {
            val ca = a[i - 1]
            val row = place(ca)
            cur[0] = prev[0] + indel[row]
            var rowMin = cur[0]
            for (j in 1..m) {
                val cb = b[j - 1]
                val column = places[j - 1]
                var best = prev[j - 1] + if (ca == cb) 0.0 else substitution[row * PLACES + column]
                val del = prev[j] + indel[row]
                if (del < best) best = del
                val ins = cur[j - 1] + indel[column]
                if (ins < best) best = ins
                if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb && ca != cb) {
                    val tr = prev2[j - 2] + TRANSPOSITION
                    if (tr < best) best = tr
                }
                cur[j] = best
                if (best < rowMin) rowMin = best
            }
            if (rowMin > max) return max + 1.0
            val t = prev2
            prev2 = prev
            prev = cur
            cur = t
        }
        return prev[m]
    }

    /** The least that one edit for each of [letters] costs. */
    private fun leastCost(letters: Int): Double {
        var rest = letters
        var sum = 0.0
        while (rest != 0) {
            sum += cheapest[rest.countTrailingZeroBits()]
            rest = rest and (rest - 1)
        }
        return sum
    }

    /** The letters of [word], as a bit for each place. */
    private fun letters(word: String): Int {
        var out = 0
        for (c in word) out = out or (1 shl place(c))
        return out
    }

    companion object {
        /** The letters from א to ת, after one place for every other character, whose edits cost 1. */
        private const val PLACES = 'ת' - 'א' + 2

        private fun place(c: Char): Int = if (HebrewLetters.isHebrewLetter(c)) c - 'א' + 1 else 0

        private const val DEFAULT_VAV_YOD = 0.25
        private const val TRANSPOSITION = 0.75

        /** Two sums of the same costs in another order can differ by less than this. */
        private const val ROUNDING = 1e-9
        private const val INFLECTION_COST = 0.3
        private val SUFFIXES = listOf("ימ", "ות", "ית", "ה", "ת", "י", "")
        private const val PROCLITICS = "ובהלמשכ"
        private const val MAX_PROCLITICS = 2
        private const val THE = "ה"

        /** The fewest letters of a word after proclitic letters, so "בית" is not "ב" and "ית". */
        private const val MIN_STEM = 3

        /** The cost of one sound-alike substitution (כח, טת, אע, כק, סש in confusions.yaml). */
        private const val SOUND_ALIKE_MAX = 0.35

        /** Maps an edit cost to the weight lost by a fuzzy match: 0.4 per unit of cost, between 0.1 and 0.5. */
        fun penaltyFor(cost: Double): Double = (cost * 0.4).coerceIn(0.1, 0.5)
    }
}
