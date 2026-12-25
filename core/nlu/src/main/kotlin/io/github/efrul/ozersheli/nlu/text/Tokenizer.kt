package io.github.efrul.ozersheli.nlu.text

/** What a [Token] is. */
enum class TokenType {
    /** Hebrew word, possibly with ׳ or ״ ("ד״ר", "ג׳"), or a hyphen-joined proclitic ("ל-אמא" → "לאמא"). */
    WORD,

    /** Latin letters and digits ("whatsapp", "mp3"). */
    LATIN,

    /** Digits, with an optional decimal part ("10", "3.5"; "1,000" becomes "1000"). */
    NUMBER,

    /** Clock time "7:30", "19:30". */
    TIME,

    /** Numeric date "15/1", "15/1/2027", "15.1.2027" (day first). */
    DATE,

    /** Phone number "054-1234567", "+972541234567", "*2700". */
    PHONE,

    /** Web address. */
    URL,

    /** A proclitic standing alone: before digits or Latin ("ב-10" → "ב" + "10") or split off by speech recognition ("ל אמא"). */
    PROCLITIC,

    /** A meaningful symbol ("%"). */
    SYMBOL,

    /** Punctuation: a boundary, never a word. */
    PUNCT,
}

/**
 * One token of normalized text.
 *
 * @property text normalized surface form.
 * @property key comparison key ([HebrewNormalizer.key]).
 */
class Token internal constructor(
    val text: String,
    val type: TokenType,
    /** Index in the normalized text of every character of [text] (a joining hyphen is skipped). */
    internal val positions: IntArray,
) {
    val key: String = HebrewNormalizer.key(text)

    /** Start offset in the normalized text. */
    val start: Int get() = positions[0]

    /** End offset (exclusive) in the normalized text. */
    val end: Int get() = positions[positions.size - 1] + 1

    /** Normalized-text offset where character [charIndex] of [text] starts. */
    internal fun startOf(charIndex: Int): Int = positions[charIndex.coerceIn(0, positions.size - 1)]

    override fun toString(): String = "$text/$type"
}

/**
 * Splits normalized text into [Token]s (docs/nlu/stage1-rules.md §1.2):
 * - `ב-10`, `ב10` → proclitic `ב` + number `10`; `ל-WhatsApp` → `ל` + `whatsapp`;
 * - `ל-אמא` → `לאמא` (the lattice splits it later); `תל-אביב` → `תל`, `אביב`;
 * - times `7:30`, dates `15/1`, phone numbers `054-1234567`, URLs, acronyms with `״`.
 */
object Tokenizer {
    private val URL_RE = Regex(
        "^(https?://\\S+|www\\.\\S+|[a-z0-9][a-z0-9-]*(\\.[a-z0-9-]+)*\\." +
            "(com|net|org|io|co|il|gov|edu|info|me|app|dev|ly|tv|us|uk|ai)(\\.[a-z]{2})?(/\\S*)?)$",
    )
    private val PHONE_RE = Regex("^\\+?\\d[\\d-]*\\d$")
    private val STAR_CODE_RE = Regex("^\\*\\d{3,5}$")
    private val TIME_RE = Regex("^([01]?\\d|2[0-4]):[0-5]\\d$")
    private val DATE_RE = Regex("^\\d{1,2}/\\d{1,2}(/\\d{2,4})?$|^\\d{1,2}\\.\\d{1,2}\\.\\d{2,4}$")
    private val NUMBER_RE = Regex("^\\d+(\\.\\d+)?$")
    private val THOUSANDS_RE = Regex("^\\d{1,3}(,\\d{3})+(\\.\\d+)?$")
    private val PERCENT_RE = Regex("^\\d+(\\.\\d+)?%$")

    /** Proclitic stacks that, standing alone, are not words themselves (unlike "של" or "מה"). */
    private val STANDALONE_PROCLITICS =
        setOf("ו", "ה", "ב", "כ", "ל", "מ", "ש", "וב", "ול", "וכ", "ומ", "וש", "וה", "כש", "וכש")

    /** Tokenizes raw text (normalizing it first). */
    fun tokenize(raw: String): List<Token> = tokenize(HebrewNormalizer.normalize(raw))

    /** Tokenizes already normalized text. */
    fun tokenize(text: NormalizedText): List<Token> {
        val s = text.text
        val out = ArrayList<Token>()
        var i = 0
        while (i < s.length) {
            if (s[i] == ' ') {
                i++
                continue
            }
            var j = i
            while (j < s.length && s[j] != ' ') j++
            chunk(s, i, j, out)
            i = j
        }
        return out
    }

    private fun chunk(s: String, from: Int, to: Int, out: MutableList<Token>) {
        var a = from
        var b = to
        while (a < b && isLeadingPunct(s, a, b)) {
            out += single(s, a, TokenType.PUNCT)
            a++
        }
        val trailing = ArrayList<Int>()
        while (b > a && isTrailingPunct(s[b - 1])) {
            trailing += b - 1
            b--
        }
        if (a < b) core(s, a, b, out)
        for (k in trailing.indices.reversed()) out += single(s, trailing[k], TokenType.PUNCT)
    }

    private fun core(s: String, a: Int, b: Int, out: MutableList<Token>) {
        // Proclitic glued to digits, Latin, + or * ("ב-10", "ל-whatsapp", "ל-054…").
        var k = a
        while (k < b && HebrewLetters.isHebrewLetter(s[k])) k++
        if (k > a) {
            if (k < b) {
                var n = k
                if (s[n] == '-') n++
                if (n < b && isProcliticTarget(s[n]) && HebrewLetters.isProcliticStack(s.substring(a, k))) {
                    out += range(s, a, k, TokenType.PROCLITIC)
                    core(s, n, b, out)
                    return
                }
            }
            // None of the patterns below starts with a Hebrew letter: a Hebrew word does not try them.
            scan(s, a, b, out)
            return
        }
        val c = s.substring(a, b)
        when {
            URL_RE.matches(c) -> out += range(s, a, b, TokenType.URL)

            STAR_CODE_RE.matches(c) -> out += range(s, a, b, TokenType.PHONE)

            PHONE_RE.matches(c) && isPhoneLike(c) -> out += range(s, a, b, TokenType.PHONE)

            TIME_RE.matches(c) -> out += range(s, a, b, TokenType.TIME)

            DATE_RE.matches(c) -> out += range(s, a, b, TokenType.DATE)

            NUMBER_RE.matches(c) -> out += range(s, a, b, TokenType.NUMBER)

            THOUSANDS_RE.matches(c) -> out += filtered(s, a, b, TokenType.NUMBER) { it != ',' }

            PERCENT_RE.matches(c) -> {
                out += range(s, a, b - 1, TokenType.NUMBER)
                out += single(s, b - 1, TokenType.SYMBOL)
            }

            else -> scan(s, a, b, out)
        }
    }

    private fun scan(s: String, a: Int, b: Int, out: MutableList<Token>) {
        var i = a
        while (i < b) {
            val ch = s[i]
            when {
                HebrewLetters.isHebrewLetter(ch) -> i = hebrewRun(s, i, b, out)

                ch.isDigit() -> {
                    var j = i
                    while (j < b && (s[j].isDigit() || (s[j] == '.' && j + 1 < b && s[j + 1].isDigit() && j > i))) j++
                    if (j < b && HebrewLetters.isLatinLetter(s[j])) {
                        while (j < b && (HebrewLetters.isLatinLetter(s[j]) || s[j].isDigit())) j++
                        out += range(s, i, j, TokenType.LATIN)
                    } else {
                        val text = s.substring(i, j)
                        out += range(s, i, j, if (TIME_RE.matches(text)) TokenType.TIME else TokenType.NUMBER)
                    }
                    i = j
                }

                HebrewLetters.isLatinLetter(ch) -> {
                    var j = i
                    while (j < b && (HebrewLetters.isLatinLetter(s[j]) || s[j].isDigit() || s[j] == '\'')) j++
                    out += range(s, i, j, TokenType.LATIN)
                    i = j
                }

                ch == '%' -> {
                    out += single(s, i, TokenType.SYMBOL)
                    i++
                }

                ch == '-' || ch == '+' -> i++

                // separators
                else -> {
                    out += single(s, i, TokenType.PUNCT)
                    i++
                }
            }
        }
    }

    /** A Hebrew run with internal ״, trailing ׳ and hyphen-joined proclitics; returns the index after it. */
    private fun hebrewRun(s: String, from: Int, b: Int, out: MutableList<Token>): Int {
        val sb = StringBuilder()
        val pos = IntArrayBuilder(8)
        var j = from
        while (j < b) {
            val c = s[j]
            when {
                HebrewLetters.isHebrewLetter(c) -> {
                    sb.append(c)
                    pos.add(j)
                }

                c == HebrewLetters.GERSHAYIM && j + 1 < b && HebrewLetters.isHebrewLetter(s[j + 1]) -> {
                    sb.append(c)
                    pos.add(j)
                }

                c == HebrewLetters.GERESH -> {
                    sb.append(c)
                    pos.add(j)
                }

                c == '-' && j + 1 < b && HebrewLetters.isHebrewLetter(s[j + 1]) &&
                    HebrewLetters.isProcliticStack(sb.toString()) -> Unit

                // "ל-אמא": drop the hyphen
                else -> break
            }
            j++
        }
        val text = sb.toString()
        val type = if (text in STANDALONE_PROCLITICS) TokenType.PROCLITIC else TokenType.WORD
        out += Token(text, type, pos.toArray())
        return j
    }

    private fun isProcliticTarget(c: Char): Boolean =
        c.isDigit() || HebrewLetters.isLatinLetter(c) || c == '+' || c == '*'

    private fun isPhoneLike(c: String): Boolean {
        val digits = c.count { it.isDigit() }
        if (c.contains("--")) return false
        return when {
            c.startsWith("+") -> digits in 8..15
            c.startsWith("0") -> digits in 9..11
            c.contains('-') -> digits in 7..13
            else -> false
        }
    }

    private fun isLeadingPunct(s: String, a: Int, b: Int): Boolean {
        val c = s[a]
        if (c == '+' || c == '*') return !(a + 1 < b && s[a + 1].isDigit())
        if (c == '-') return true
        return isPunctChar(c)
    }

    private fun isTrailingPunct(c: Char): Boolean = c == '-' || (isPunctChar(c) && c != '*')

    private fun isPunctChar(c: Char): Boolean {
        if (c.isLetterOrDigit() || c == HebrewLetters.GERESH || c == HebrewLetters.GERSHAYIM || c == '%') return false
        return true
    }

    private fun single(s: String, i: Int, type: TokenType): Token = Token(s[i].toString(), type, intArrayOf(i))

    private fun range(s: String, a: Int, b: Int, type: TokenType): Token =
        Token(s.substring(a, b), type, IntArray(b - a) { a + it })

    private inline fun filtered(s: String, a: Int, b: Int, type: TokenType, keep: (Char) -> Boolean): Token {
        val sb = StringBuilder()
        val pos = IntArrayBuilder(b - a)
        for (i in a until b) {
            if (keep(s[i])) {
                sb.append(s[i])
                pos.add(i)
            }
        }
        return Token(sb.toString(), type, pos.toArray())
    }
}
