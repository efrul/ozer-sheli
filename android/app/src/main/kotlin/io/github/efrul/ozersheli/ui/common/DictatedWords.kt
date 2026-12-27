package io.github.efrul.ozersheli.ui.common

/** What was said while dictating at length: words to write, or a correction of what is written. */
sealed interface Dictated {
    /** Words, with their marks and new lines; [first] of this dictation, and so on a line of their own. */
    data class Words(val text: String, val first: Boolean = false) : Dictated

    /** "תמחקו את המילה האחרונה" */
    data object DropWord : Dictated

    /** "תמחקו את השורה האחרונה" */
    data object DropLine : Dictated

    /** "סוף הכתבה" */
    data object Stop : Dictated
}

/**
 * Reads what is said in a long dictation (docs/design/screens.md §4): "פסיק", "נקודה" and "שורה חדשה" are written as
 * marks, and a few requests correct what was written or end the dictation.
 */
object DictatedWords {
    /**
     * [said] in the order it is done. In [rows], as in a list, "זהו" and "סיימתי" at its end also end the dictation: in
     * a text they may be a part of it.
     */
    fun read(said: String, rows: Boolean = false): List<Dictated> {
        val words = said.trim().split(SPACES).filter { it.isNotEmpty() }
        val keys = words.map { it.trim(*QUIET) }
        val parts = mutableListOf<Dictated>()
        val text = StringBuilder()
        fun flush() {
            if (text.isNotBlank() || '\n' in text) parts += Dictated.Words(text.toString())
            text.clear()
        }

        var at = 0
        while (at < words.size) {
            val drop = dropAt(keys, at)
            val mark = markAt(keys, at)
            when {
                endsAt(keys, at, rows) -> {
                    flush()
                    return parts + Dictated.Stop
                }

                drop != null -> {
                    flush()
                    parts += drop.first
                    at += drop.second
                }

                mark != null -> {
                    text.replace(0, text.length, join(text.toString(), mark.first))
                    at += mark.second
                }

                else -> {
                    text.replace(0, text.length, join(text.toString(), words[at]))
                    at++
                }
            }
        }
        flush()
        return parts
    }

    /** [said] as it is shown before its end is known: with its marks, and a correction still in words. */
    fun shown(said: String): String = read(said).joinToString(" ") { part ->
        when (part) {
            is Dictated.Words -> part.text
            Dictated.DropWord -> "תמחקו את המילה האחרונה"
            Dictated.DropLine -> "תמחקו את השורה האחרונה"
            Dictated.Stop -> "סוף הכתבה"
        }
    }

    /** [words] after [before]: a mark holds to the word before it, and a new line needs no space. */
    fun join(before: String, words: String): String = if (words.isEmpty()) before else upTo(before, words) + words

    /** [before] with the space, if any, that [words] need after it. */
    fun upTo(before: String, words: String): String = when {
        before.isEmpty() -> ""
        words.firstOrNull()?.let { it in HOLDS_BEFORE } == true -> before.trimEnd(' ')
        before.last() in HOLDS_AFTER -> before
        else -> "$before "
    }

    /** [text] with the words of one part of a dictation. */
    fun add(text: String, words: Dictated.Words): String = when {
        text.isBlank() -> words.text
        words.first && words.text.first() !in HOLDS_BEFORE -> text.trimEnd() + "\n" + words.text
        else -> join(text, words.text)
    }

    /** [text] without its last word, and the mark after it; the lines before it stay. */
    fun withoutLastWord(text: String): String {
        val end = text.trimEnd()
        return end.dropLastWhile { !it.isWhitespace() }.trimEnd(' ')
    }

    /** [text] without its last line. */
    fun withoutLastLine(text: String): String = text.trimEnd().substringBeforeLast('\n', "")

    private fun markAt(keys: List<String>, at: Int): Pair<String, Int>? {
        val (words, mark) = MARKS.firstOrNull { (words, _) -> keys.has(words, at) } ?: return null
        val point = words == POINT && (keys.getOrNull(at - 1) in BEFORE_A_POINT || keys.getOrNull(at + 1) in OF_A_POINT)
        return if (point) null else mark to words.size
    }

    private fun dropAt(keys: List<String>, at: Int): Pair<Dictated, Int>? {
        val whole = at == 0
        if (keys[at] !in DROP && !(whole && keys[at] in DROP_WHOLE)) return null
        var next = at + 1
        if (keys.getOrNull(next) == "את") next++
        val what = keys.getOrNull(next)?.removePrefix("ה") ?: return null
        val last = keys.getOrNull(next + 1)?.removePrefix("ה")
        if (last != "אחרונה" && last != "אחרון") return null
        val size = next + 2 - at
        if (keys[at] !in DROP && keys.size != size) return null
        return when (what) {
            "מילה" -> Dictated.DropWord to size
            "שורה", "פריט" -> Dictated.DropLine to size
            else -> null
        }
    }

    private fun endsAt(keys: List<String>, at: Int, rows: Boolean): Boolean {
        val rest = keys.drop(at)
        return rest in ENDS || (rows && rest in ENDS_ROWS)
    }

    private fun List<String>.has(words: List<String>, at: Int) =
        at + words.size <= size && words.indices.all { this[at + it] == words[it] }

    private val SPACES = Regex("\\s+")

    /** What an engine may write after a word by itself. */
    private val QUIET = charArrayOf('.', ',', '!', '?', ':', '"')

    private val POINT = listOf("נקודה")

    /** The longer ones first. */
    private val MARKS: List<Pair<List<String>, String>> = listOf(
        "נקודה פסיק" to ";",
        "שלוש נקודות" to "…",
        "סימן שאלה" to "?",
        "סימן קריאה" to "!",
        "פסקה חדשה" to "\n\n",
        "שורה חדשה" to "\n",
        "ירידת שורה" to "\n",
        "לרדת שורה" to "\n",
        "רדו שורה" to "\n",
        "רד שורה" to "\n",
        "פתח סוגריים" to "(",
        "לפתוח סוגריים" to "(",
        "סוגריים פותחים" to "(",
        "סגור סוגריים" to ")",
        "לסגור סוגריים" to ")",
        "סוגריים סוגרים" to ")",
        "קו מפריד" to "–",
        "נקודתיים" to ":",
        "פסיק" to ",",
        "נקודה" to ".",
        "מקף" to "-",
    ).map { (said, mark) -> said.split(' ') to mark }

    /** "יש עוד נקודה חשובה": a point of what is said, and not the mark. */
    private val BEFORE_A_POINT =
        setOf(
            "עוד", "יש", "אין", "על", "כל", "אותה", "באותה", "מאותה", "איזו", "שום", "זו", "זאת",
        )
    private val OF_A_POINT = setOf(
        "אחת", "אחרת", "נוספת", "חשובה", "מעניינת", "טובה", "ראשונה", "שנייה", "שניה", "שלישית", "אחרונה", "למחשבה",
        "עיוורת", "מרכזית", "קטנה", "של",
    )

    private val DROP = setOf("תמחק", "תמחקי", "תמחקו", "מחק", "מחקי", "מחקו", "תוריד", "תורידי", "תורידו")

    /** Only when nothing else was said: "למחוק את השורה האחרונה" may be a thing to do. */
    private val DROP_WHOLE = setOf("למחוק", "להוריד", "מחיקת")

    private val ENDS: Set<List<String>> = (
        listOf(
            "תסיים", "תסיימי", "תסיימו", "לסיים", "תפסיק", "תפסיקי", "תפסיקו", "להפסיק", "תעצור", "תעצרי", "תעצרו",
            "לעצור",
        ).map { "$it את ההכתבה" } + listOf("סוף הכתבה", "סוף ההכתבה", "סיום הכתבה", "סיימתי להכתיב")
        ).mapTo(HashSet()) { it.split(' ') }

    private val ENDS_ROWS = setOf("זהו", "סיימתי", "זה הכול", "זה הכל").mapTo(HashSet()) { it.split(' ') }

    /** Marks that are written right after the word before them. */
    private const val HOLDS_BEFORE = ".,?!:;…)-\n"

    /** And those that the next word is written right after. */
    private const val HOLDS_AFTER = "(-\n"
}
