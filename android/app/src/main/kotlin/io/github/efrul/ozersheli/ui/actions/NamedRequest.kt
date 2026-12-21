package io.github.efrul.ozersheli.ui.actions

/**
 * "כשאני אומר שלום בית תתקשר לנועה" (U57): what is said after "אומר" holds a name ("שלום בית") and a request ("תתקשר
 * לנועה"), with nothing between them. The editor opens with both guessed here, for the user to check before saving.
 */
object NamedRequest {
    /** The words that end "when I say", after which the name starts. */
    private val SAY = setOf(
        "אומר", "אומרת", "אומרים", "אגיד", "נגיד", "מגיד", "תשמע", "תשמעי", "תשמעו", "לך", "ממני",
    )

    /** Imperatives that do not start with ת, as the request's first word. */
    private val IMPERATIVES = setOf(
        "הדלק", "הדליקי", "הדליקו", "כבה", "כבי", "כבו", "פתח", "פתחי", "פתחו", "התקשר", "התקשרי", "התקשרו",
        "שלח", "שלחי", "שלחו", "נווט", "נווטי", "נווטו", "הפעל", "הפעילי", "הפעילו", "עבור", "עברי", "עברו",
        "תגיד", "להדליק", "לכבות", "לפתוח", "להתקשר", "לשלוח", "לנווט", "להפעיל",
    )

    /** At most this many words that understanding skipped as fillers ("שלום") are taken back from the request. */
    private const val MAX_RECOVERED = 3

    /**
     * [phrase] as the user said it in [request]: understanding skips fillers at the edge of a free slot, so "שלום" of
     * "שלום בית" may be missing. The words between "אומר" and [phrase] in [request] are put back.
     */
    fun recover(request: String?, phrase: String): String {
        if (request == null) return phrase
        val at = request.lastIndexOf(phrase).takeIf { it > 0 } ?: return phrase
        val before = request.substring(0, at).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val skipped = before.takeLastWhile { it.trim(',', '.') !in SAY }
        if (skipped.size == before.size || skipped.size > MAX_RECOVERED) return phrase
        return (skipped + phrase).joinToString(" ")
    }

    /**
     * [phrase] split into a name and a request: at a comma or "אז" when there is one, otherwise before the first word
     * after the first that reads as an imperative ("תתקשר", "תדליקי", "כבה"). Without one, all of it is the name and
     * the request is empty.
     */
    fun split(phrase: String): Pair<String, String> {
        val text = phrase.trim()
        text.indexOf(',').takeIf { it > 0 }?.let { comma ->
            return text.substring(0, comma).trim() to text.substring(comma + 1).trim()
        }
        val words = text.split(Regex("\\s+"))
        val at = words.indices.drop(1).firstOrNull { i -> words[i] == "אז" || isImperative(words[i]) }
            ?: return text to ""
        val rest = if (words[at] == "אז") words.drop(at + 1) else words.drop(at)
        return words.take(at).joinToString(" ") to rest.joinToString(" ")
    }

    private fun isImperative(word: String): Boolean {
        val w = word.removePrefix("ש")
        return w in IMPERATIVES || (w.length >= 4 && w.startsWith("ת"))
    }
}
