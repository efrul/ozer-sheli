package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.nlu.Lexicon

/**
 * Puts a request in the plural, the way the app writes requests ("תזכירו לי…", ADR-0011): a pack's examples are mostly
 * in the masculine ("תזכיר לי…"), and the skills screen shows them to everyone. The first word, when it is a verb in
 * the masculine, becomes its plural from the lexicon, which lists the future and the imperative of each verb as
 * masculine, feminine and plural (nlu-data/he/verbs.yaml); "אתה" and the verb after it become plural too. Only the first
 * word, where the request is: further on, the same letters are often another word ("מי התקשר אליי", "האוטובוס הבא"). The result is only a candidate: the skills
 * screen shows it only when it passes the pack's test like the example did ([SkillsCatalog.build]).
 */
class PluralSentences(lexicon: Lexicon) {
    private val plurals: Map<String, String> = buildMap {
        for (forms in lexicon.verbs.values) {
            for (list in listOf(forms.fut, forms.imp)) {
                // Only lists that are whole triples; a pack may have added single forms to a verb.
                if (list.size % 3 != 0) continue
                list.chunked(3).forEach { (masculine, _, plural) -> putIfAbsent(masculine, plural) }
            }
        }
    }

    /** [text] with its masculine requests in the plural; [text] itself when it has none. */
    fun of(text: String): String {
        var result = text
        for ((singular, plural) in PHRASES) result = result.replace(singular, plural)
        val bare = result.substringBefore(' ').trimEnd(*PUNCTUATION)
        val plural = plurals[bare] ?: return result
        return plural + result.removePrefix(bare)
    }

    private companion object {
        val PUNCTUATION = charArrayOf('?', '!', '.', ',')

        /** Addressing the assistant as "you", in either gender, longest first. */
        val PHRASES = listOf(
            "אתה יודע" to "אתם יודעים",
            "את יודעת" to "אתם יודעים",
            "אתה יכול" to "אתם יכולים",
            "את יכולה" to "אתם יכולים",
            "אתה" to "אתם",
        ).map { (singular, plural) -> Regex("(?<![א-ת])$singular(?![א-ת])") to plural }
    }
}
