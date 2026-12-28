package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.engine.ResultRow

/**
 * The first part of an answer as the sheet shows it (docs/design/screens.md §3): [value], what was asked for or what was
 * done, in large letters, and [label], what it is, in small ones. "השקיעה היום: 16:39" is "16:39" and "השקיעה היום", and
 * "כיוונתי תזכורת מחר ב-08:00: לקנות חלב" is "לקנות חלב" and "כיוונתי תזכורת מחר ב-08:00".
 */
data class Headline(val value: String, val label: String? = null) {
    /** A time, a sum, a percentage: it is the whole answer, and the largest thing on the sheet. */
    val isFigure: Boolean get() = value.length <= FIGURE_MAX && value.any(Char::isDigit)

    companion object {
        private const val FIGURE_MAX = 10
        private const val LABEL_MAX = 90
        private const val VALUE_MAX = 60
        private val FIGURE = Regex("""\d{1,2}:\d{2}|\d+(?:[.,]\d+)?%""")
        private val EQUALS = Regex("""(.+?) = (.+)""")

        /** "15% מ-240 זה 36": the percentage is of the question, and the sum is the answer. */
        private val PERCENT_OF = Regex("""(\d+(?:[.,]\d+)?% מ-\S+) זה (\S+)""")
        private val COLON = Regex("""(.+?): (.+)""")
        private val QUOTED = Regex("""([^"]+): "([^"]+)"""")

        /** "כיוונתי שעון מעורר ל-07:00", "הפעלתי טיימר ל-10 דקות". */
        private val SET_TO = Regex("""(.+?) ל-(\d.*)""")

        /** What joins a figure to the words before it. */
        private val JOINT = Regex("""(?:\s(?:ב|ל|על)-|[:,\-])?\s*$""")

        /** [text] of an answer, or, with [done], of something that was done. */
        fun of(text: String, done: Boolean): Headline {
            val plain = text.trim().removeSuffix(".").trim()
            return if (done) ofAction(plain) else ofAnswer(plain)
        }

        private fun ofAction(text: String): Headline {
            (COLON.matchEntire(text) ?: SET_TO.matchEntire(text))?.let { m ->
                if (m.groupValues[1].length <= LABEL_MAX) return Headline(m.groupValues[2], m.groupValues[1])
            }
            return Headline(text)
        }

        private fun ofAnswer(text: String): Headline {
            EQUALS.matchEntire(text)?.let { return Headline(it.groupValues[2], it.groupValues[1]) }
            PERCENT_OF.matchEntire(text)?.let { return Headline(it.groupValues[2], it.groupValues[1]) }
            // What was asked is the answer, and not when: "ביקשתם היום ב-01:25: "מה השעה"".
            QUOTED.matchEntire(text)?.let { return Headline(it.groupValues[2], it.groupValues[1]) }
            val figure = FIGURE.findAll(text).singleOrNull()
            if (figure != null && text.length <= LABEL_MAX) {
                val before = text.substring(0, figure.range.first).replace(JOINT, "")
                val after = text.substring(figure.range.last + 1).trimEnd()
                val label = (before + if (before.isEmpty()) after.trimStart(' ', ',') else after).trim()
                if (label.isNotEmpty()) return Headline(figure.value, label)
            }
            COLON.matchEntire(text)?.let { m ->
                val (label, value) = m.destructured
                if (label.length <= LABEL_MAX && value.length <= VALUE_MAX) return Headline(value, label)
            }
            return Headline(text)
        }
    }
}

/** An answer that lists times in one sentence, as rows: "זמני היום בירושלים: עלות השחר 05:18, זריחה 06:36, …". */
data class TimesInText(val title: String?, val rows: List<ResultRow>) {
    companion object {
        /** "זריחה 06:36", "הדלקת נרות ב-16:03". */
        private val ONE = Regex("""(.+?) (?:ב-)?(\d{1,2}:\d{2})""")

        /** "סוף זמן תפילה 09:24 לפי המג״א ו-10:00 לפי הגר״א": a row for each opinion. */
        private val TWO = Regex("""(.+?) (\d{1,2}:\d{2}) (לפי \S+) ו-(\d{1,2}:\d{2}) (לפי \S+)""")

        /** "סוף זמן תפילה מחר לפי המג״א: 09:34, ולפי הגר״א: 10:00": one time, by two opinions. */
        private val BY_TWO = Regex("""(.+?) (לפי \S+): (\d{1,2}:\d{2}), ו(לפי \S+): (\d{1,2}:\d{2})""")
        private const val TITLE_MAX = 60

        /** Null when a part of [text] is not a time with its name, or when there is only one. */
        fun of(text: String): TimesInText? {
            val plain = text.trim().removeSuffix(".")
            BY_TWO.matchEntire(plain)?.destructured?.let { (what, by, first, bySecond, second) ->
                return TimesInText(what, listOf(ResultRow(by, value = first), ResultRow(bySecond, value = second)))
            }
            val colon = plain.indexOf(": ")
            val title = if (colon in 1..TITLE_MAX) plain.substring(0, colon) else null
            val list = if (title == null) plain else plain.substring(colon + 2)
            val rows = list.split(", ").flatMap { item ->
                TWO.matchEntire(item)?.destructured?.let { (name, first, by, second, bySecond) ->
                    listOf(
                        ResultRow(name, detail = by, value = first),
                        ResultRow(name, detail = bySecond, value = second),
                    )
                } ?: ONE.matchEntire(item)?.destructured?.let { (name, time) -> listOf(ResultRow(name, value = time)) }
                    ?: return null
            }
            return TimesInText(title, rows).takeIf { rows.size > 1 }
        }
    }
}
