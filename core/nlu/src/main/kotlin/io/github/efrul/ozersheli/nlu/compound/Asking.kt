package io.github.efrul.ozersheli.nlu.compound

import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.Token
import io.github.efrul.ozersheli.nlu.text.TokenType

/**
 * The words of a request that ask to be asked before anything is done (docs/nlu/stage1-rules.md §5): "כשאני מגיע הביתה
 * | תשאל אותי אם | להדליק את הפנס", "…תציע לי | להעביר לשקט", "…תדליק את הפנס | אבל תשאל אותי קודם".
 */
internal object Asking {
    /** The tokens of these words, from the first up to the one after the last; null when there are none. */
    fun words(tokens: List<Token>): IntRange? {
        val words = tokens.map { if (it.type == TokenType.PUNCT) "" else it.key }
        return words.indices.firstNotNullOfOrNull { before(words, it) ?: after(words, it) }
    }

    /**
     * The words before what to ask about, which is in the infinitive: "תשאל אותי אם להדליק", "תציע לי להדליק". What is
     * not is asked for itself: "תשאל אותי אם לקחתי כדור".
     */
    private fun before(words: List<String>, verb: Int): IntRange? {
        val said = words[verb].removePrefix("ו")
        if (said !in ASK && said !in OFFER) return null
        var at = verb + 1
        while (at < words.size && (words[at] in ME || words[at] in FIRST)) at++
        if (said in ASK) {
            // "תזכיר לי לשאול אם להביא חלב" is for someone else to be asked.
            if (said !in TOLD && words.subList(verb + 1, at).none { it in ME }) return null
            if (at >= words.size || words[at] !in WHETHER) return null
            at++
            while (at < words.size && words[at] in WANTED) at++
        }
        val infinitive = words.getOrNull(at)?.takeIf { it.length > 2 && it.startsWith("ל") } ?: return null
        val past = PAST.any(infinitive::endsWith)
        return (verb until at).takeIf { infinitive !in ME && !past }
    }

    /** The words after all the rest: "ותשאל אותי קודם", "רק תשאלו לפני", "אחרי שתשאל אותי". */
    private fun after(words: List<String>, verb: Int): IntRange? {
        if (verb == 0) return null
        val once = words[verb] in ONCE_ASKED && words[verb - 1] in AFTER
        if (!once && words[verb].removePrefix("ו") !in ASK) return null
        val rest = words.drop(verb + 1).filter { it.isNotEmpty() }
        if (!once && words[verb].removePrefix("ו") !in TOLD && rest.none { it in ME }) return null
        if (rest.any { it !in ME && it !in FIRST } || (!once && rest.none { it in FIRST })) return null
        var from = if (once) verb - 1 else verb
        while (from > 1 && (words[from - 1].isEmpty() || words[from - 1] in LINKS)) from--
        return from until words.size
    }

    private fun keys(vararg words: String): Set<String> = words.map(HebrewNormalizer::key).toSet()

    /** To the assistant, and to nobody else. */
    private val TOLD = keys("תשאל", "תשאלי", "תשאלו")
    private val ASK = TOLD + keys("שאל", "שאלי", "שאלו", "לשאול", "שתשאל", "שתשאלי", "שתשאלו")
    private val OFFER = keys("תציע", "תציעי", "תציעו", "הצע", "הציעי", "הציעו")
    private val ONCE_ASKED = keys("שתשאל", "שתשאלי", "שתשאלו")
    private val ME = keys("אותי", "אותנו", "לי", "לנו")
    private val WHETHER = keys("אם", "האם")
    private val WANTED = keys("אני", "אנחנו", "רוצה", "רוצים", "רוצות", "כדאי", "צריך", "צריכה", "אפשר", "עכשיו")

    /** How "לקחתי" and "למדנו" end, which start as an infinitive does. */
    private val PAST = listOf("תי", "נו")
    private val FIRST = keys("קודם", "לפני", "כן", "זה")
    private val AFTER = keys("אחרי", "ואחרי", "לאחר")
    private val LINKS = keys("אבל", "רק", "ורק", "אך")
}
