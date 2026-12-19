package io.github.efrul.ozersheli.data.repo

/**
 * Minimal Hebrew text keys for matching user names of lists and notes. The real fuzzy matching lives in
 * core:nlu (`text.match`); this is only what the data layer needs to find "רשימת הקניות" → "קניות".
 */
object HebrewText {
    private val niqqud = Regex("[\\u0591-\\u05C7]")
    private val punctuation = Regex("[\"'`׳״.,:;!?()\\[\\]{}\\-–—_/\\\\]")
    private val spaces = Regex("\\s+")
    private val listPrefixes = listOf("רשימת ה", "רשימת ", "רשימה של ה", "רשימה של ", "רשימה ", "ה")

    /** Lower-case, no niqqud or punctuation, single spaces. */
    fun normalize(text: String): String = text
        .lowercase()
        .replace(niqqud, "")
        .replace(punctuation, " ")
        .replace(spaces, " ")
        .trim()

    /** Drops a leading definite article "ה" from a word of three letters or more. */
    fun stripArticle(text: String): String = if (text.length >= 4 && text.startsWith("ה")) text.substring(1) else text

    private val functionWords = setOf("של", "את", "על", "עם", "אל", "גם", "או", "זה", "זאת", "שלי", "שלנו")

    /** The words of [text] that say something, without "ה": "הקוד של האזעקה" → קוד, אזעקה. */
    fun contentWords(text: String): List<String> =
        normalize(text).split(' ').filter { it.isNotEmpty() && it !in functionWords }.map(::stripArticle)

    /**
     * Whether [word] (a content word of a query) is said by [other], a word of a text: the same word or a longer form
     * of it ("קוד" → "קודים"), also after one proclitic ("לאזעקה").
     */
    fun saysWord(other: String, word: String): Boolean =
        other.startsWith(word) || (other.length > word.length && other[0] in "בלמושכ" && other.startsWith(word, 1))

    /** Comparison key of a list name: "רשימת הקניות" → "קניות". */
    fun listKey(name: String): String {
        var key = normalize(name)
        for (prefix in listPrefixes) {
            if (key.startsWith(prefix) && key.length - prefix.length >= 2) {
                key = key.removePrefix(prefix)
                break
            }
        }
        return key.trim()
    }

    /** Display name for a new list said as "רשימת הקניות": "קניות". */
    fun listDisplayName(name: String): String {
        val trimmed = name.trim()
        val key = listKey(trimmed)
        return if (key.isEmpty()) trimmed else key
    }
}
