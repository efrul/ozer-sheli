package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * What is learned on a day in the fixed daily cycles, besides the daf yomi ([HebrewDates.dafYomi]):
 *
 * - the Rambam, one chapter a day ([rambam]) or three ([rambamThree]), since 27 Nisan 5744. Each cycle opens with the
 *   Rambam's introduction and his counts of the mitzvot, which are told by their names;
 * - two mishnayot a day ([mishna]), since 1 Sivan 5707;
 * - Tehillim by the day of the Hebrew month ([tehillim]).
 */
class DailyLearning(private val dates: HebrewDates = HebrewDates()) {
    /** "הלכות נדרים פרק ה׳", or null before the first cycle. */
    fun rambam(date: LocalDate): String? {
        val day = dayOf(date, RAMBAM_START, RAMBAM_UNITS) ?: return null
        if (day < INTRODUCTION) return introduction(day / INTRODUCTION_PART)
        val (section, chapter) = chapterAt(day - INTRODUCTION, ONE_A_DAY)
        // The order of the prayers has five parts, and the last two are one day.
        if (section == PRAYERS && chapter == PRAYER_DAYS) return "$section פרקים ${range(chapter, chapter + 1)}"
        return chapters(section, listOf(chapter))
    }

    /** "הלכות ממרים פרקים א׳ עד ג׳", or null before the first cycle. */
    fun rambamThree(date: LocalDate): String? {
        val day = dayOf(date, RAMBAM_START, RAMBAM_UNITS / CHAPTERS) ?: return null
        if (day < INTRODUCTION / INTRODUCTION_PART) return introduction(day)
        val first = day * CHAPTERS - INTRODUCTION
        return (first until first + CHAPTERS).map { chapterAt(it, THREE_A_DAY) }
            .groupBy({ it.first }, { it.second })
            .map { (section, numbers) -> chapters(section, numbers) }
            .joinToString(", ")
    }

    /** "נגעים פרק י״א, משניות י״א ו-י״ב", or null before the first cycle. */
    fun mishna(date: LocalDate): String? {
        val day = dayOf(date, MISHNA_START, MISHNAYOT.size / 2) ?: return null
        val (first, second) = MISHNAYOT.subList(day * 2, day * 2 + 2)
        val one = "${first.tractate} פרק ${number(first.chapter)}"
        return when {
            first.tractate != second.tractate ->
                "$one משנה ${number(first.mishna)}, ו${second.tractate} פרק ${number(second.chapter)} " +
                    "משנה ${number(second.mishna)}"

            first.chapter != second.chapter ->
                "$one משנה ${number(first.mishna)}, ופרק ${number(second.chapter)} משנה ${number(second.mishna)}"

            else -> "$one, משניות ${range(first.mishna, second.mishna)}"
        }
    }

    /** "פרקים פ״ח ו-פ״ט", by the day of the Hebrew month. The 29th of a short month has the 30th's too. */
    fun tehillim(date: LocalDate): String {
        val calendar = dates.calendar(date)
        val day = calendar.jewishDayOfMonth
        return when {
            day == PSALM_119_DAY -> "פרק ${number(PSALM_119)}, עד פסוק ${number(PSALM_119_HALF)}"

            day == PSALM_119_DAY + 1 -> "פרק ${number(PSALM_119)}, מפסוק ${number(PSALM_119_HALF + 1)}"

            else -> {
                val last = if (day == SHORT_MONTH && calendar.daysInJewishMonth == SHORT_MONTH) day + 1 else day
                "פרקים ${range(TEHILLIM[day - 1], TEHILLIM.getOrElse(last) { PSALMS + 1 } - 1)}"
            }
        }
    }

    private fun introduction(part: Int): String = "הקדמת הרמב״ם, " + INTRODUCTION_PARTS[part]

    private fun chapters(section: String, numbers: List<Int>): String {
        if (section == HAGGADAH) return section
        val name = if (section == PRAYERS) section else "הלכות $section"
        return if (numbers.size ==
            1
        ) {
            "$name פרק ${number(numbers[0])}"
        } else {
            "$name פרקים ${range(numbers.first(), numbers.last())}"
        }
    }

    private fun range(first: Int, last: Int): String =
        if (last == first + 1) "${number(first)} ו-${number(last)}" else "${number(first)} עד ${number(last)}"

    private fun number(n: Int): String = dates.number(n)

    private class Mishna(val tractate: String, val chapter: Int, val mishna: Int)

    private companion object {
        val RAMBAM_START: LocalDate = LocalDate.of(1984, 4, 29)
        val MISHNA_START: LocalDate = LocalDate.of(1947, 5, 20)
        const val CHAPTERS = 3

        /** The days of one cycle of a chapter a day; three chapters a day end in a third of them. */
        const val RAMBAM_UNITS = 1017
        const val INTRODUCTION = 12
        const val INTRODUCTION_PART = 3
        val INTRODUCTION_PARTS = listOf("מסירת התורה שבעל פה", "מניין מצוות עשה", "מניין מצוות לא תעשה", "סדר ההלכות")

        const val PRAYERS = "סדר התפילות"
        const val PRAYER_DAYS = 4
        const val HAGGADAH = "נוסח ההגדה"
        const val PSALMS = 150
        const val PSALM_119 = 119
        const val PSALM_119_HALF = 96
        const val PSALM_119_DAY = 25
        const val SHORT_MONTH = 29

        /** The day of the cycle of [length] days that began on [start], from 0; null before it. */
        fun dayOf(date: LocalDate, start: LocalDate, length: Int): Int? =
            ChronoUnit.DAYS.between(start, date).takeIf { it >= 0 }?.let { (it % length).toInt() }

        fun chapterAt(index: Int, sections: List<Pair<String, Int>>): Pair<String, Int> {
            var left = index
            for ((name, chapters) in sections) {
                if (left < chapters) return name to left + 1
                left -= chapters
            }
            error("no chapter $index")
        }

        /** Names with their numbers: "קריאת שמע 4; ציצית 3". */
        fun table(text: String): List<Pair<String, List<Int>>> =
            text.replace(Regex("\\s+"), " ").split(";").map { row ->
                val words = row.trim().split(' ')
                val name = words.takeWhile { it.toIntOrNull() == null }
                name.joinToString(" ") to words.drop(name.size).map { it.toInt() }
            }

        /** The first chapter of Tehillim of each day of the month. */
        val TEHILLIM = listOf(
            1, 10, 18, 23, 29, 35, 39, 44, 49, 55, 60, 66, 69, 72, 77, 79, 83, 88, 90, 97, 104, 106, 108, 113, 119, 119,
            120, 135, 140, 145,
        )

        /** The sections of the Mishneh Torah with how many chapters each has. */
        val ONE_A_DAY: List<Pair<String, Int>> = table(
            """
            יסודי התורה 10; דעות 7; תלמוד תורה 7; עבודה זרה 12; תשובה 10; קריאת שמע 4; תפילה וברכת כוהנים 15;
            תפילין ומזוזה וספר תורה 10; ציצית 3; ברכות 11; מילה 3; סדר התפילות 4; שבת 30; עירובין 8; שביתת עשור 3;
            שביתת יום טוב 8; חמץ ומצה 8; נוסח ההגדה 1; שופר וסוכה ולולב 8; שקלים 4; קידוש החודש 19; תעניות 5;
            מגילה וחנוכה 4; אישות 25; גירושין 13; ייבום וחליצה 8; נערה בתולה 3; סוטה 4; איסורי ביאה 22;
            מאכלות אסורות 17; שחיטה 14; שבועות 12; נדרים 13; נזירות 10; ערכים וחרמין 8; כלאיים 10; מתנות עניים 10;
            תרומות 15; מעשר 14; מעשר שני ונטע רבעי 11; ביכורים 12; שמיטה ויובל 13; בית הבחירה 8; כלי המקדש 10;
            ביאת המקדש 9; איסורי מזבח 7; מעשה הקרבנות 19; תמידים ומוספים 10; פסולי המוקדשים 19; עבודת יום הכיפורים 5;
            מעילה 8; קרבן פסח 10; חגיגה 3; בכורות 8; שגגות 15; מחוסרי כפרה 5; תמורה 4; טומאת מת 25; פרה אדומה 15;
            טומאת צרעת 16; מטמאי משכב ומושב 13; שאר אבות הטומאות 20; טומאת אוכלים 16; כלים 28; מקוואות 11;
            נזקי ממון 14; גניבה 9; גזלה ואבדה 18; חובל ומזיק 8; רוצח ושמירת נפש 13; מכירה 30; זכייה ומתנה 12;
            שכנים 14; שלוחים ושותפים 10; עבדים 9; שכירות 13; שאלה ופיקדון 8; מלווה ולווה 27; טוען ונטען 16; נחלות 11;
            סנהדרין 26; עדות 22; ממרים 7; אבל 14; מלכים ומלחמות 12
            """,
        ).map { (name, chapters) -> name to chapters.single() }

        /** The same for three a day: the parts of the prayers are apart, and the Haggadah goes with the chapter before. */
        val THREE_A_DAY = ONE_A_DAY.filter { it.first != HAGGADAH }
            .map { (name, chapters) -> name to if (name == PRAYERS) chapters + 1 else chapters }

        /** Every mishna in its order, from how many each chapter has. */
        val MISHNAYOT: List<Mishna> = table(
            """
            ברכות 5 8 6 7 5 8 5 8 5; פאה 6 8 8 11 8 11 8 9; דמאי 4 5 6 7 11 12 8; כלאיים 9 11 7 9 8 9 8 6 10;
            שביעית 8 10 10 10 9 6 7 11 9 9; תרומות 10 6 9 13 9 6 7 12 7 12 10; מעשרות 8 8 10 6 8;
            מעשר שני 7 10 13 12 15; חלה 9 8 10 11; עורלה 9 17 9; ביכורים 11 11 12 5;
            שבת 11 7 6 2 4 10 4 7 7 6 6 6 7 4 3 8 8 3 6 5 3 6 5 5; עירובין 10 6 9 11 9 10 11 11 4 15;
            פסחים 7 8 8 9 10 6 13 8 11 9; שקלים 7 5 4 9 6 6 7 8; יומא 8 7 11 6 7 8 5 9; סוכה 11 9 15 10 8;
            ביצה 10 10 8 7 7; ראש השנה 9 9 8 9; תענית 7 10 9 8; מגילה 11 6 6 10; מועד קטן 10 5 9; חגיגה 8 7 8;
            יבמות 4 10 10 13 6 6 6 6 6 9 7 6 13 9 10 7; כתובות 10 10 9 12 9 7 10 8 9 6 6 4 11;
            נדרים 4 5 11 8 6 10 9 7 10 8 12; נזיר 7 10 7 7 7 11 4 2 5; סוטה 9 6 8 5 5 4 8 7 15;
            גיטין 6 7 8 9 9 7 9 10 10; קידושין 10 10 13 14; בבא קמא 4 6 11 9 7 6 7 7 12 10;
            בבא מציעא 8 11 12 12 11 8 11 9 13 6; בבא בתרא 6 14 8 9 11 8 4 8 10 8; סנהדרין 6 5 8 5 5 6 11 7 6 6 6;
            מכות 10 8 16; שבועות 7 5 11 13 5 7 8 6; עדויות 14 10 12 12 7 3 9 7; עבודה זרה 9 7 10 12 12;
            אבות 18 16 18 22 23 11; הוריות 5 7 8; זבחים 4 5 6 6 8 7 6 12 7 8 8 6 8 10;
            מנחות 4 5 7 5 9 7 6 7 9 9 9 5 11; חולין 7 10 7 7 5 7 6 6 8 4 2 5; בכורות 7 9 4 10 6 12 7 10 8;
            ערכין 4 6 5 4 6 5 5 7 8; תמורה 6 3 5 4 6 5 6; כריתות 7 6 10 3 8 9; מעילה 4 9 8 6 5 6; תמיד 4 5 9 3 6 3 4;
            מידות 9 6 8 7 4; קינים 4 5 6; כלים 9 8 8 4 11 4 6 11 8 8 9 8 8 8 6 8 17 9 10 7 3 10 5 17 9 9 12 10 8 4;
            אהלות 8 7 7 3 7 7 6 6 16 7 9 8 6 7 10 5 5 10; נגעים 6 5 8 11 5 8 5 10 3 10 12 7 12 13;
            פרה 4 5 11 4 9 5 12 11 9 6 9 11; טהרות 9 8 8 13 9 10 9 9 9 8; מקוואות 8 10 4 5 6 11 7 5 7 8;
            נידה 7 7 7 7 9 14 5 4 11 8; מכשירין 6 11 8 10 11 8; זבים 6 4 3 7 12; טבול יום 5 8 6 7; ידיים 5 4 5 8;
            עוקצין 6 10 12
            """,
        ).flatMap { (tractate, chapters) ->
            chapters.flatMapIndexed { chapter, count -> (1..count).map { Mishna(tractate, chapter + 1, it) } }
        }
    }
}

/**
 * `hebcal.learning { study, date }` → `text`, a line for each daily learning of [LocalDate] `date` (today by default),
 * and `rambam`, `rambam3`, `mishna`, `tehillim`, `dafYomi`. study: `rambam` (one chapter a day and three), `rambam1`,
 * `rambam3`, `mishna` or `tehillim`; without it all of them, with the daf yomi.
 */
class HebcalLearning(private val dates: HebrewDates = HebrewDates()) : Builtin {
    override val id: String = "hebcal.learning"

    private val learning = DailyLearning(dates)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val date = Args.date(args, "date", context.now) ?: context.now.toLocalDate()
        val told = linkedMapOf(
            "dafYomi" to dates.dafYomi(date),
            "rambam" to learning.rambam(date),
            "rambam3" to learning.rambamThree(date),
            "mishna" to learning.mishna(date),
            "tehillim" to learning.tehillim(date),
        )
        val lines = when (val study = Args.text(args, "study")) {
            null -> NAMES.keys
            "rambam" -> setOf("rambam", "rambam3")
            "rambam1" -> setOf("rambam")
            "rambam3", "mishna", "tehillim" -> setOf(study)
            else -> throw ArgumentException("unknown study '$study'")
        }.mapNotNull { key -> told[key]?.let { "${NAMES.getValue(key)}: $it." } }
        if (lines.isEmpty()) return@guarded BuiltinResult.fail("no cycle on $date")
        BuiltinResult(data = told + mapOf("date" to date.toString(), "text" to lines.joinToString("\n")))
    }

    private companion object {
        val NAMES = linkedMapOf(
            "dafYomi" to "הדף היומי",
            "rambam" to "רמב״ם, פרק ליום",
            "rambam3" to "רמב״ם, שלושה פרקים",
            "mishna" to "משנה יומית",
            "tehillim" to "תהילים",
        )
    }
}
