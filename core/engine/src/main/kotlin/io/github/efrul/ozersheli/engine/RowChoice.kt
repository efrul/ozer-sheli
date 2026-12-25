package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.skills.ParamValues
import java.time.LocalDateTime

/** The [rows] of an answer that asked which one was meant ([Response.Done.asksWhich]), since [at]. */
internal class RowChoice(private val rows: List<ResultRow>, val at: LocalDateTime) {
    /**
     * The request of the row that one of [texts] picks, as a tap on it would send: by its title ("נועם לוי"), by words
     * that no other row has ("לוי", "בנייד"), or by its place ("השני"). Null when none of them does, or more than one
     * row fits, as after the same name again.
     */
    fun pick(texts: List<String>): String? = texts.firstNotNullOfOrNull { row(it)?.request }

    /** The same rows, asked about again [now]. */
    fun again(now: LocalDateTime) = RowChoice(rows, now)

    private fun row(text: String): ResultRow? {
        val said = words(text)
        if (said.isEmpty()) return null
        return rows.singleOrNull { words(it.title) == said }
            ?: Words.ordinal(ParamValues.normalizeText(text))?.let(rows::getOrNull)
            ?: fitting(said.filterNot { it in LINKS })
    }

    /** The one row that has all of [said], in any order, in its title or under it. */
    private fun fitting(said: List<String>): ResultRow? {
        if (said.isEmpty()) return null
        return rows.singleOrNull { row ->
            val has = words(row.title) + words(row.detail.orEmpty())
            said.all { word -> forms(word).any { it in has } }
        }
    }

    /** [word] as it is, and without a letter joined to it: "ללוי", "בנייד". */
    private fun forms(word: String): List<String> =
        if (word.length > 2 && word.first() in JOINED) listOf(word, word.drop(1)) else listOf(word)

    private fun words(text: String): List<String> = ParamValues.normalizeText(text).split(' ').map {
        it.trim(',', '.', '?', '!', ':', '·')
    }.filter { it.isNotEmpty() }

    private companion object {
        const val JOINED = "לבה"

        /** Words that say nothing of which one: "אל נועם לוי", "את זה של הבית". */
        val LINKS = setOf("אל", "את", "עם", "של", "זה", "זאת")
    }
}
