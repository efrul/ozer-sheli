package io.github.efrul.ozersheli.zim

/**
 * An article cut to what is said at once: the first [parts] is the answer to "מי היה הרמב״ם", and each "המשך" is the next.
 * A part is whole sentences, about as many as an answer that is heard can have.
 */
data class Reading(val title: String, val parts: List<String>) {
    companion object {
        /** A part goes on until it has this many letters, and stops before the sentence that would pass [LONGEST]. */
        private const val ENOUGH = 160
        private const val LONGEST = 420

        /** Of [article], in its order. A part does not run from one heading into another, and says a new one first. */
        fun of(article: Article): Reading {
            val parts = mutableListOf<String>()
            var heading: String? = null
            var part = StringBuilder()
            fun close() {
                if (part.isNotEmpty()) parts += part.toString()
                part = StringBuilder()
            }
            for (paragraph in article.paragraphs) {
                if (paragraph.heading != heading) {
                    close()
                    heading = paragraph.heading
                    heading?.let { part.append(it).append(": ") }
                }
                for (sentence in sentences(paragraph.text)) {
                    if (part.length >= ENOUGH || (part.isNotEmpty() && part.length + sentence.length > LONGEST)) {
                        // A heading alone is not an answer.
                        if (part.length > (heading?.length ?: 0) + 2) close()
                    }
                    if (part.isNotEmpty() && !part.endsWith(" ")) part.append(' ')
                    part.append(sentence)
                }
            }
            close()
            return Reading(article.title, parts)
        }

        /** [text] cut after each sentence. A dot of an initial ("א. ב. יהושע", "י.ל. פרץ"), of a number or in parentheses ends none. */
        internal fun sentences(text: String): List<String> {
            val sentences = mutableListOf<String>()
            var from = 0
            var depth = 0
            for (i in text.indices) {
                when (text[i]) {
                    '(' -> depth++

                    ')' -> depth = maxOf(0, depth - 1)

                    '.', '!', '?' -> {
                        val ends =
                            depth == 0 && text.getOrNull(i + 1) == ' ' && (text[i] != '.' || wordBefore(text, i) > 1)
                        if (ends) {
                            sentences += text.substring(from, i + 1).trim()
                            from = i + 1
                        }
                    }
                }
            }
            text.substring(from).trim().let { if (it.isNotEmpty()) sentences += it }
            return sentences
        }

        private fun wordBefore(text: String, dot: Int): Int {
            var i = dot - 1
            while (i >= 0 && !text[i].isWhitespace() && text[i] != '.') i--
            return dot - 1 - i
        }
    }
}
