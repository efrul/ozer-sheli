package io.github.efrul.ozersheli.zim

import java.time.DateTimeException
import java.time.LocalDate
import java.time.Period

/**
 * One thing that is asked of an article, "איפה נולד הרמב״ם", and where the article says it: in the box at its side
 * ([Article.facts]), in the years after the name that it opens with, or in a sentence of its own.
 */
enum class Fact(
    /** As a request names it: `born_where`. */
    val id: String,
    /** "מקום הלידה", of the one it is asked about. */
    val label: String,
    /** The names that the row of it has in the box, the best first. */
    private val rows: List<String>,
    /** A word that a sentence which says it has. */
    private val words: String,
    /** What it is asked of, when a name is also of something else: "טיטניק (סרט, 1997)" for who played in it. */
    val kinds: List<String> = emptyList(),
) {
    BORN_WHERE("born_where", "מקום הלידה", listOf("לידה", "מקום לידה"), "נולדה?"),
    BORN_WHEN("born_when", "תאריך הלידה", listOf("לידה", "תאריך לידה"), "נולדה?"),
    DIED_WHERE("died_where", "מקום הפטירה", listOf("פטירה", "נהרג", "נהרגה"), "נפטרה?|מתה?|נהרגה?|נרצחה?"),
    DIED_WHEN("died_when", "תאריך הפטירה", listOf("פטירה", "נהרג", "נהרגה"), "נפטרה?|מתה?|נהרגה?|נרצחה?"),
    BURIED("buried", "מקום הקבורה", listOf("מקום קבורה"), "נקברה?|קבורה?"),
    AGE("age", "הגיל", emptyList(), "בגיל"),
    SPOUSE(
        "spouse",
        "בן או בת הזוג",
        listOf("בת זוג", "בן זוג", "בנות זוג", "בני זוג", "בן או בת זוג"),
        "נישאה?|התחתנה?|נשוי|נשואה",
    ),
    CHILDREN("children", "הילדים", listOf("ילדים", "מספר ילדים"), "ילדיו|ילדיה|ילדים"),
    CHILDREN_COUNT("children_count", "מספר הילדים", listOf("מספר ילדים", "ילדים"), NEVER),
    PARTY("party", "המפלגה", listOf("מפלגה", "סיעה"), NEVER),
    RELIGION("religion", "הדת", listOf("דת", "השקפה דתית"), NEVER),
    CAPITAL("capital", "עיר הבירה", listOf("עיר בירה", "בירה", "בירת המחוז"), "בירתה?|בירתו|הבירה"),
    POPULATION("population", "מספר התושבים", listOf("אוכלוסייה", "‑ בעיר", "- בעיר"), "תושבים|נפש|אוכלוסייתה?"),
    LANGUAGE("language", "השפה הרשמית", listOf("שפה רשמית", "שפות רשמיות"), "השפה הרשמית|השפות הרשמיות"),
    AREA("area", "השטח", listOf("שטח", "שטח יבשתי"), "שטחה|שטחו|בשטח|קמ\"ר"),
    HEIGHT("height", "הגובה", listOf("גובה מעל פני הים", "גובה", "גובה מרבי"), "גובהה?|גובהו|לגובה|בגובה"),
    LENGTH("length", "האורך", listOf("אורך"), "אורכה?|אורכו|לאורך|באורך"),
    FOUNDED(
        "founded",
        "תאריך הייסוד",
        listOf("תאריך ייסוד", "תאריך הקמה", "ייסוד", "הקמה"),
        "נוסדה?|הוקמה?|קמה|ייסודה|הקמתה|עצמאותה|בעצמאות",
    ),
    FOUNDERS("founders", "המייסדים", listOf("מייסדים", "מייסד", "מייסדת"), "ייסדו?|ייסדה|מייסדיה?|מייסדיו"),
    AUTHOR(
        "author",
        "המחבר או המחברת",
        listOf("מאת", "מחבר", "מילים", "כתיבה"),
        "כתבה?|חיברה?|מאת|נכתבה?|מחברו|מחברה",
        listOf("ספר", "רומן", "שיר", "מחזה", "סדרת ספרים"),
    ),
    COMPOSER(
        "composer",
        "הלחן",
        listOf("לחן", "מלחין"),
        "הלחינה?|לחן|הולחן|הולחנה",
        listOf("שיר", "יצירה", "אופרה"),
    ),
    INVENTOR(
        "inventor",
        "הממציא או המגלה",
        listOf("ממציא", "ממציאים", "ממציאה", "מגלה", "מגלים"),
        "(?:הומצאה?|התגלתה|התגלה|פותחה?) (?:[^.]{0,60} )?(?:על ידי|בידי)",
    ),
    INVENTED("invented", "תאריך ההמצאה", listOf("תאריך המצאה", "שנת המצאה", "תאריך גילוי"), "הומצאה?|הומצאו"),
    FATHER("father", "שם האב", listOf("אב"), "אביו|אביה|בנו של|בתו של"),
    MOTHER("mother", "שם האם", listOf("אם"), "אימו|אמו|אימה|אמה"),
    CONTINENT(
        "continent",
        "היבשת",
        listOf("יבשת"),
        "יבשת|באירופה|באסיה|באפריקה|באוקיאניה|בצפון אמריקה|בדרום אמריקה|במרכז אמריקה",
    ),
    ANTHEM("anthem", "ההמנון", listOf("המנון לאומי", "המנון"), "ההמנון|המנונה"),
    LIVED("lived", "שנות החיים", emptyList(), NEVER),
    OCCUPATION("occupation", "העיסוק", listOf("עיסוק", "מקצוע", "תחום עיסוק", "תחום כתיבה"), "היה|הייתה|הוא|היא"),
    DEPTH("depth", "העומק", listOf("עומק מרבי", "עומק", "עומק ממוצע"), "עומקה?|עומקו|לעומק|בעומק"),
    WIDTH("width", "הרוחב", listOf("רוחב", "רוחב מרבי", "רוחב ממוצע"), "רוחבה?|רוחבו|לרוחב|ברוחב"),
    SYMBOL("symbol", "הסמל הכימי", listOf("סמל כימי"), "סמלו הכימי|שסמלו"),
    SEASONS("seasons", "מספר העונות", listOf("מספר עונות", "עונות"), "עונות", listOf("סדרת", "סדרה")),
    EPISODES("episodes", "מספר הפרקים", listOf("מספר פרקים", "פרקים"), "פרקים", listOf("סדרת", "סדרה")),
    CURRENCY("currency", "המטבע", listOf("מטבע", "מטבע רשמי"), "המטבע"),
    COUNTRY("country", "המדינה", listOf("מדינה", "ארץ", "מדינות", "מיקום"), "היא|הוא|הינה|הינו"),
    DIRECTOR(
        "director",
        "הבמאי או הבמאית",
        listOf("בימוי", "במאי", "במאים"),
        "ביימה?|ביימו|בבימויו?|בבימויה|בבימוים",
        listOf("סרט", "סדרת", "מחזמר", "מחזה"),
    ),
    ACTORS(
        "actors",
        "השחקנים",
        listOf("שחקנים ראשיים", "שחקנים", "משחק"),
        "בכיכובו?|בכיכובה|בכיכובם|מככבים|מככבת?|שיחקו",
        listOf("סרט", "סדרת", "מחזמר", "מחזה"),
    ),
    RELEASED(
        "released",
        "תאריך היציאה לאור",
        listOf("הקרנת בכורה", "תאריך הוצאה", "תאריך הפצה", "תאריך הפצה ראשוני", "תאריך יציאה"),
        "יצאה?|הוקרנה?|שודרה?|פורסמה?|ראתה? אור",
        listOf("סרט", "ספר", "סדרת", "רומן", "אלבום"),
    ),
    PAINTER(
        "painter",
        "הצייר או הציירת",
        listOf("צייר", "ציירת", "אמן", "יוצר"),
        "ציירה?|ציורו|ציורה|פרי מכחולו|פרי מכחולה",
        listOf("ציור"),
    ),
    PRIME_MINISTER("prime_minister", "ראש הממשלה", listOf("ראש הרשות המבצעת"), NEVER),
    PRESIDENT("president", "ראש המדינה", listOf("ראש המדינה"), NEVER),
    MAYOR("mayor", "ראש העיר", listOf("ראש העיר", "ראש העירייה", "ראשת העיר"), NEVER),
    HAPPENED(
        "happened",
        "התאריכים",
        listOf("תאריכים", "תאריך", "תאריך התרחשות", "תקופת התחרות", "תאריך יצירה", "תאריך החלטה"),
        "פרצה?|התרחשה?|נמשכה?|התחוללה?|התחוללו|נערכה?|נערכו|התקיימה?|התקיימו|התנהלה?|נחתמה?|" +
            "נחתמו|החלה?|החלו|הסתיימה?|הסתיימו|הייתה|היה|היו",
    ),
    ;

    /** Whether it is of now, and so is only as true as the file is new. */
    val changes: Boolean get() = this in setOf(PRIME_MINISTER, PRESIDENT, MAYOR)

    /** What [article] says of it as of [today], and whether it is a whole sentence of the article; null when nothing. */
    fun of(article: Article, today: LocalDate): Said? =
        value(article, today)?.takeIf { it.isNotBlank() }?.let { Said(it, whole = false) }
            ?: sentence(article)?.let { Said(it, whole = true) }
            ?: invention(article)?.let { Said(it, whole = true) }

    data class Said(val text: String, val whole: Boolean)

    private fun value(article: Article, today: LocalDate): String? = when (this) {
        BORN_WHERE, DIED_WHERE -> row(article)?.let(::place)

        BORN_WHEN -> date(article, this)

        DIED_WHEN -> date(article, this)

        AGE -> age(article, today)

        LIVED -> listOf(BORN_WHEN, DIED_WHEN).map { date(article, it) }.let { (born, died) ->
            born?.let { if (died == null) "מ-$it" else "$it – $died" }
        }

        CAPITAL -> row(article)?.replace(COORDINATES, "")?.replace(BIGGEST, "")?.trim(' ', ',')

        POPULATION, AREA, HEIGHT, LENGTH, DEPTH, WIDTH -> row(article)?.replace(RANK, "")?.replace(TWICE, "$1")?.trim()

        HAPPENED -> row(article)?.takeIf { it.any(Char::isDigit) }

        // A state also has "הקמה: עצמאות מהממלכה המאוחדת", and the date in a row of that name.
        FOUNDED -> (rows.map { article.facts[it] } + article.facts.filterKeys { it.startsWith("עצמאות ") }.values)
            .firstOrNull { it != null && it.any(Char::isDigit) }

        // The box says what the role is called, and in a row of that name who has it: "ראש המדינה: מלך ספרד", and then
        // "מלך ספרד: פליפה השישי".
        PRIME_MINISTER, PRESIDENT -> row(article)?.let { role -> article.facts[role]?.let { "$role: $it" } }

        else -> row(article)
    }

    /** A row is also named with a note: "אוכלוסייה, (הערכה 1 בנובמבר 2026)". */
    private fun row(article: Article): String? = rows.firstNotNullOfOrNull { name ->
        article.facts[name] ?: article.facts.entries.firstOrNull { it.key.startsWith("$name,") }?.value
    }

    /**
     * The first sentence of the opening that has a word of it, and a number when a number was asked for. What is further
     * on is often of someone else: the statue of who was asked about, the company that came before.
     */
    private fun sentence(article: Article): String? {
        val says = Regex("""(?<![א-ת])[וש]?(?:$words)(?![א-ת])""")
        fun answers(sentence: String) = sentence.length <= LONGEST &&
            when (this) {
                HAPPENED -> YEAR.containsMatchIn(sentence)
                in NUMBERS -> NUMBER.containsMatchIn(sentence)
                else -> true
            }

        fun first(paragraphs: Sequence<Article.Paragraph>, says: Regex) =
            paragraphs.flatMap { Reading.sentences(it.text) }.firstOrNull { answers(it) && says.containsMatchIn(it) }
        return first(article.paragraphs.asSequence().takeWhile { it.heading == null }, says)
            ?: inventing(article)?.let { first(article.paragraphs.asSequence(), it) }
    }

    /** What a chapter of its own opens with: "המצאת הטלפון", which had many inventors. */
    private fun invention(article: Article): String? {
        if (this != INVENTOR && this != INVENTED) return null
        val chapter = listOf("המצאת", "המצאה", "ההמצאה").firstNotNullOfOrNull(article::chapter) ?: return null
        return Reading.of(chapter).parts.firstOrNull()
    }

    /** Who invented it is told in the history of it, in a sentence that has to name it: "המציא את הטלפון". */
    private fun inventing(article: Article): Regex? {
        if (this != INVENTOR && this != INVENTED) return null
        val name = "ה?" + Regex.escape(article.title.substringBefore(" (").removePrefix("ה"))
        val by = if (this == INVENTOR) " (?:[^.]{0,60} )?(?:על ידי|בידי)" else ""
        val found = """(?:המציאה?|המציאו|גילה|גילתה|גילו) את $name(?![א-ת])"""
        return Regex("""$found|(?<![א-ת])$name (?:הומצאה?|התגלתה|התגלה)$by""")
    }

    companion object {
        fun of(id: String): Fact? = entries.firstOrNull { it.id == id }

        /**
         * What a day of somebody's is a fact of, and whose it is: "יארצייט של הרמב״ם", "יום ההולדת של ביאליק". Null when it
         * is no such day, or when the name is one that a family says: "אזכרה של סבא", "יום ההולדת של דנה".
         */
        fun ofDay(said: String): Pair<Fact, String>? {
            val (day, name) = DAY_OF.matchEntire(said.trim())?.destructured ?: return null
            val known = ' ' in name || name.any { it in "\"״" }
            return if (known) (if ("הולדת" in day) BORN_WHEN else DIED_WHEN) to name else null
        }

        private val DAY_OF = Regex(
            "ה?(יום ה?הולדת|יומולדת|יארצייט|יאהרצייט|יורצייט|הילולה|הילולת|אזכרה|יום השנה|יום ה?פטירה)" +
                "(?: של)? (.+)",
        )

        private const val LONGEST = 300

        private val NUMBERS =
            setOf(BORN_WHEN, DIED_WHEN, AGE, POPULATION, AREA, HEIGHT, LENGTH, DEPTH, WIDTH) +
                setOf(FOUNDED, INVENTED, RELEASED, SEASONS, EPISODES)
        private val YEAR = Regex("""(?<![\d,.])\d{3,4}(?![\d,.]\d|\d)""")
        private val NUMBER = Regex("""\d|מיליון|מיליארד|אלף|אלפים""")

        /** Older than anyone who is alive: the article does not say that they died. */
        private const val OLDEST = 115

        private val MONTHS = listOf(
            "ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי", "אוגוסט", "ספטמבר", "אוקטובר", "נובמבר", "דצמבר",
        )
        private val DAY = Regex("""(\d{1,2}) ב(${MONTHS.joinToString("|")}) (\d{3,4})""")

        /** "1138", "המאה ה-8 לפנה"ס", "כ' בטבת ד'תתקס"ה", "ד'ת"ת או ד'תת"א". */
        private val DATED = Regex("""\d{3,4}|\d.*לפנה|המאה|(?<![א-ת])[דה]['׳]ת""")
        private val AGE_NOTE = Regex("""\s*\((?:בגיל|בן|בת) ([^()]*)\)""")
        private val COORDINATES = Regex("""\d{1,3}(?:\.\d+)?°[^א-ת(]*""")
        private val BIGGEST = Regex("""[,\s]*\(והעיר הגדולה ביותר\)""")
        private val RANK = Regex("""\s*\((?:דירוג: )?\d+(?: בעולם)?\)""")

        /** "324 מטר מטר": the box says the unit, and so does what was written in it. */
        private val TWICE = Regex("""(?<=\s)(\S+) \1$""")
        private val BORN = Regex("""נולדה? ב[-־ ]?(\d[^;()]*)""")
        private val DASH = Regex("""\s+[–—-]\s+""")

        /** The parts of a row, "2 במאי 1860, י' באייר ה'תר"ך, פשט, האימפריה האוסטרית": first when, and then where. */
        private fun parts(row: String): List<String> = row.replace(AGE_NOTE, "").split(", ").map { it.trim() }

        private fun place(row: String): String = parts(row).dropWhile { DATED.containsMatchIn(it) }.joinToString(", ")

        private fun date(article: Article, which: Fact): String? =
            which.row(article)?.let { row -> parts(row).takeWhile { DATED.containsMatchIn(it) }.joinToString(", ") }
                ?.ifEmpty { null }
                ?: opening(article).let { (born, died) -> if (which == BORN_WHEN) born else died }

        /** The years after the name: "(2 במאי 1860 – 3 ביולי 1904)", or "(נולד ב-14 בספטמבר 1934)" of who is alive. */
        private fun opening(article: Article): Pair<String?, String?> {
            val text = article.paragraphs.firstOrNull()?.text.orEmpty()
            val noted = text.substringAfter('(', "").substringBefore(')')
            BORN.find(noted)?.let { if (!DASH.containsMatchIn(noted)) return it.groupValues[1].trim(' ', ',') to null }
            val years = noted.split(';').map { it.trim().split(DASH) }
                .firstOrNull { ends -> ends.size == 2 && ends.all(DATED::containsMatchIn) } ?: return null to null
            return years[0].replace(Regex("^נולדה? ב[-־ ]?"), "") to years[1]
        }

        private fun age(article: Article, today: LocalDate): String? {
            val died = DIED_WHEN.row(article)
            died?.let(AGE_NOTE::find)?.let { return it.groupValues[1] }
            val born = date(article, BORN_WHEN)?.let(::day) ?: return null
            val last = date(article, DIED_WHEN)
            val until = if (last != null) day(last) ?: return null else today.takeIf { died == null } ?: return null
            val years = Period.between(born, until).years
            return years.takeIf { it >= 0 && (last != null || it <= OLDEST) }?.toString()
        }

        private fun day(text: String): LocalDate? = DAY.find(text)?.destructured?.let { (day, month, year) ->
            try {
                LocalDate.of(year.toInt(), MONTHS.indexOf(month) + 1, day.toInt())
            } catch (_: DateTimeException) {
                null
            }
        }
    }
}

/** Of what only the box is asked about: who has a role now is not in the sentences on who had it. */
private const val NEVER = "(?!)"
