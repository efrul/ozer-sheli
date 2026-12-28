package io.github.efrul.ozersheli.zim

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDate

class FactTest {
    private val today = LocalDate.parse("2026-12-27")

    private fun article(opening: String, vararg facts: Pair<String, String>) =
        Article("ערך", listOf(Article.Paragraph(opening)), facts.toMap())

    private fun Fact.said(article: Article) = of(article, today)?.text

    @Test
    fun `a day of somebody known is when they were born or died, and of the family it is not`() {
        assertEquals(Fact.DIED_WHEN to "הרמב״ם", Fact.ofDay("יארצייט של הרמב״ם"))
        assertEquals(Fact.DIED_WHEN to "רבי נחמן מברסלב", Fact.ofDay("ההילולה של רבי נחמן מברסלב"))
        assertEquals(Fact.BORN_WHEN to "חיים נחמן ביאליק", Fact.ofDay("יום ההולדת של חיים נחמן ביאליק"))
        for (said in listOf("אזכרה של סבא", "יום ההולדת של דנה", "חתונה של דנה כהן", "יום הנישואין שלנו")) {
            assertEquals(null, Fact.ofDay(said), said)
        }
    }

    @Test
    fun `where and when are told apart in one row of the box`() {
        val herzl = article(
            "עיתונאי.",
            "לידה" to "2 במאי 1860, י' באייר ה'תר\"ך, פשט, האימפריה האוסטרית",
            "פטירה" to "3 ביולי 1904 (בגיל 44), כ' בתמוז ה'תרס\"ד, אדלך, אוסטרו-הונגריה",
        )
        assertEquals("פשט, האימפריה האוסטרית", Fact.BORN_WHERE.said(herzl))
        assertEquals("2 במאי 1860, י' באייר ה'תר\"ך", Fact.BORN_WHEN.said(herzl))
        assertEquals("אדלך, אוסטרו-הונגריה", Fact.DIED_WHERE.said(herzl))
        assertEquals("3 ביולי 1904, כ' בתמוז ה'תרס\"ד", Fact.DIED_WHEN.said(herzl))
        assertEquals("44", Fact.AGE.said(herzl))

        val rashi = article("פרשן.", "לידה" to "1040, ד'ת\"ת או ד'תת\"א, טרואה, צרפת")
        assertEquals("טרואה, צרפת", Fact.BORN_WHERE.said(rashi))
        assertEquals("1040, ד'ת\"ת או ד'תת\"א", Fact.BORN_WHEN.said(rashi))
        assertEquals(null, Fact.AGE.said(rashi))
    }

    @Test
    fun `the age of who is alive is of today, and not of the day the file was made`() {
        val alive = article("זמרת.", "לידה" to "28 בדצמבר 1982 (בת 41), חיפה, ישראל")
        assertEquals("43", Fact.AGE.said(alive))
        assertEquals("44", Fact.AGE.of(alive, LocalDate.parse("2026-12-28"))?.text)
        assertEquals(null, Fact.AGE.said(article("סופר.", "לידה" to "28 בדצמבר 1782, חיפה")))
        assertEquals(null, Fact.AGE.said(article("סופר.", "לידה" to "28 בדצמבר 1950, חיפה", "פטירה" to "2001, חיפה")))
    }

    @Test
    fun `without a box, the opening says when`() {
        val both = article("דב לוי (14 במרץ 1879, י\"ט באדר ה'תרל\"ט – 18 באפריל 1955) היה פיזיקאי.")
        assertEquals("14 במרץ 1879, י\"ט באדר ה'תרל\"ט", Fact.BORN_WHEN.said(both))
        assertEquals("18 באפריל 1955", Fact.DIED_WHEN.said(both))
        assertEquals("76", Fact.AGE.said(both))
        val alive = article("רות כהן (נולדה ב-14 בספטמבר 1934) היא ציירת.")
        assertEquals("14 בספטמבר 1934", Fact.BORN_WHEN.said(alive))
        assertEquals("92", Fact.AGE.said(alive))
        assertEquals(null, Fact.DIED_WHEN.said(alive))
    }

    @Test
    fun `a sentence that says it is the answer when nothing else is`() {
        val article = article("גלית היא סופרת. היא נולדה בחיפה, וגדלה בעכו. ספרה הראשון ראה אור ב-1990.")
        assertEquals(Fact.Said("היא נולדה בחיפה, וגדלה בעכו.", whole = true), Fact.BORN_WHERE.of(article, today))
        assertEquals(null, Fact.BURIED.of(article, today))
        val city = article("העיר שלישית באוכלוסייתה. תושביה הם תושבים ותיקים. היא נוסדה ב-1909.", "ייסוד" to "עצמאות")
        assertEquals(null, Fact.POPULATION.of(city, today))
        assertEquals("היא נוסדה ב-1909.", Fact.FOUNDED.said(city))
        val later = Article("ערך", listOf(Article.Paragraph("פסל שלו בגובה 3 מטרים.", heading = "הנצחה")))
        assertEquals(null, Fact.HEIGHT.of(later, today))
    }

    @Test
    fun `numbers of places are said without their rank and the coordinates`() {
        val country = article(
            "מדינה.",
            "עיר בירה" to "פראג 50°5′N 14°28′E / 50.083°N 14.467°E, (והעיר הגדולה ביותר)",
            "אוכלוסייה בעבר" to "7",
            "אוכלוסייה, (הערכה 1 בנובמבר 2026)" to "10,827,529 נפש (88 בעולם)",
            "שטח" to "78,866 קמ\"ר (דירוג: 115)",
        )
        assertEquals("פראג", Fact.CAPITAL.said(country))
        assertEquals("10,827,529 נפש", Fact.POPULATION.said(country))
        assertEquals("78,866 קמ\"ר", Fact.AREA.said(country))
        val disputed = article("", "עיר בירה" to "ירושלים (הכרה חלקית) 31°47′N 35°13′E")
        assertEquals("ירושלים (הכרה חלקית)", Fact.CAPITAL.said(disputed))
        assertEquals("324 מטר", Fact.HEIGHT.said(article("", "גובה" to "324 מטר מטר")))
    }

    @Test
    fun `who made it, where it is and when it was are in the box too`() {
        val song = article("שיר.", "מילים" to "נפתלי הרץ אימבר", "לחן" to "שמואל כהן")
        assertEquals("נפתלי הרץ אימבר", Fact.AUTHOR.said(song))
        assertEquals("שמואל כהן", Fact.COMPOSER.said(song))
        val war = article("מלחמה.", "תאריכים" to "5 ביוני 1967 – 10 ביוני 1967 (6 ימים)", "תאריך" to "לא ידוע")
        assertEquals("5 ביוני 1967 – 10 ביוני 1967 (6 ימים)", Fact.HAPPENED.said(war))
        val land = article("היא מדינה באפריקה, לחוף הים.")
        assertEquals("היא מדינה באפריקה, לחוף הים.", Fact.CONTINENT.said(land))
        assertEquals(null, Fact.ANTHEM.said(land))
        val state = article("מדינה.", "הקמה" to "עצמאות מהאימפריה", "עצמאות מהאימפריה" to "25 במאי 1946")
        assertEquals("25 במאי 1946", Fact.FOUNDED.said(state))
        val declared = article("המדינה הוקמה בלב הים. היא הכריזה על עצמאותה ב-14 במאי 1948.")
        assertEquals("היא הכריזה על עצמאותה ב-14 במאי 1948.", Fact.FOUNDED.said(declared))
        val lived = article("משורר.", "לידה" to "3 במרץ 1850, צפת", "פטירה" to "7 ביוני 1920, יפו")
        assertEquals("3 במרץ 1850 – 7 ביוני 1920", Fact.LIVED.said(lived))
        assertEquals("דוד", Fact.FATHER.said(article("מלך.", "אב" to "דוד", "אם" to "בת שבע")))
    }

    @Test
    fun `every fact is found by its id`() {
        assertEquals(Fact.entries, Fact.entries.map { Fact.of(it.id) })
    }

    @Test
    fun `who invented it is told where it names it, or in a chapter of the invention`() {
        fun article(then: Article.Paragraph) = Article("מצנח (כלי)", listOf(Article.Paragraph("כלי."), then))
        val history = Article.Paragraph("אדם אחר המציא את הגלגל. דוד לוי המציא את המצנח בשנת 1802.", "היסטוריה")
        assertEquals("דוד לוי המציא את המצנח בשנת 1802.", Fact.INVENTOR.said(article(history)))
        assertEquals("דוד לוי המציא את המצנח בשנת 1802.", Fact.INVENTED.said(article(history)))
        val many = Article.Paragraph("היו לו ממציאים רבים.", "המצאת המצנח")
        assertEquals("היו לו ממציאים רבים.", Fact.INVENTOR.said(article(many)))
        assertEquals(null, Fact.INVENTOR.said(article(Article.Paragraph("הוא גילה שהחומר יציב."))))
    }
}
