package io.github.efrul.ozersheli.ui.automations

/**
 * "כשאני אומר שלום בית תתקשר לנועה" (U57): what is said after "אומר" holds the words of a command ("שלום בית") and a
 * request ("תתקשר לנועה"), with nothing between them. When the request is not understood, the engine cannot tell where
 * it starts, and the command's page opens with both guessed here, to be put right before it is saved.
 */
object NamedRequest {
    /** Imperatives that do not start with ת, as the request's first word. */
    private val IMPERATIVES = setOf(
        "הדלק", "הדליקי", "הדליקו", "כבה", "כבי", "כבו", "פתח", "פתחי", "פתחו", "התקשר", "התקשרי", "התקשרו",
        "שלח", "שלחי", "שלחו", "נווט", "נווטי", "נווטו", "הפעל", "הפעילי", "הפעילו", "עבור", "עברי", "עברו",
        "תגיד", "להדליק", "לכבות", "לפתוח", "להתקשר", "לשלוח", "לנווט", "להפעיל",
    )

    /**
     * [phrase] split into a command's words and a request: at a comma or "אז" when there is one, otherwise before the
     * first word after the first that reads as an imperative ("תתקשר", "תדליקי", "כבה"). Without one, all of it is the
     * words and the request is empty.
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
