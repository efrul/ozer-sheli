package io.github.efrul.ozersheli.zim

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.random.Random

class EncyclopediaTest {
    private fun page(body: String) = "<html><head><script>var x = '<p>לא</p>'</script></head><body><h1>כותרת</h1>" +
        "<div class=\"mw-parser-output\">$body</div></body></html>"

    private fun article(name: String) = page("<p><b>$name</b> הוא ערך לבדיקה, ויש בו משפט אחד.</p>")

    private val meanings = page(
        """<p>האם התכוונתם ל...</p><ul>
            <li><a href="./%D7%AA%D7%95%D7%AA_(%D7%A4%D7%A8%D7%99)">תות (פרי)</a> – פרי אדום</li>
            <li><a href="./תות_(להקה)">תות (להקה)</a>, להקה מהצפון</li>
            <li><a href="./אין_כזה">אין כזה</a></li></ul>
            <table class="dmbox"><tr><td>פירושונים</td></tr></table>""",
    )

    private val names = listOf(
        "רמב\"ם", "תל אביב-יפו", "הכותל המערבי", "פוטוסינתזה", "כהן", "דוד לוי", "ג'ירפה", "Python",
        "תות (פרי)", "תות (להקה)", "רמה (גאוגרפיה)", "רמה (שם)", "אילן א", "אילן ב",
        "הירח", "ירח (להקה)", "ירח (סרט)", "ממלכת טוגו",
        "ג'ורג' וושינגטון", "ש\"י עגנון", "פאי", "פאי המלך",
    )

    private val wiki = names
        .fold(ZimWriter()) { file, name -> file.article(name, article(name.substringBefore(" ("))) }
        .article("תות", meanings)
        .article("רמה", page(""))
        .article("ירח", page(""))
        .article("טוגו", page(""))
        .redirect("נשר הגדול", "רמב\"ם")
        .redirect("עגנון", "ש\"י עגנון")
        .let { Encyclopedia(ZimFile.open(BytesSource(it.bytes()))) }

    /** "שכונת" is not in the title, which is close to what was said and not the same. */
    @Test
    fun `what is said of a place before its name is left out when there is no such article`() {
        assertEquals("פוטוסינתזה", title("המושג פוטוסינטזה"))
        assertEquals("תל אביב-יפו", title("היישוב תל אביב יפו"))
        assertEquals("תות (פרי)", title("תות (פרי"))
    }

    private fun title(said: String) = (wiki.find(said) as? Lookup.Found)?.article?.title

    @Test
    fun `finds an article by what people call it`() {
        val expected = mapOf(
            "רמב\"ם" to "רמב\"ם",
            "הרמב״ם" to "רמב\"ם",
            "הרמבם" to "רמב\"ם",
            "רמבם?" to "רמב\"ם",
            "הנשר הגדול" to "רמב\"ם",
            "תל אביב יפו" to "תל אביב-יפו",
            "תל־אביב יפו" to "תל אביב-יפו",
            "כותל המערבי" to "הכותל המערבי",
            "הכותל" to "הכותל המערבי",
            "פוטוסינטזה" to "פוטוסינתזה",
            "הרב דוד לוי" to "דוד לוי",
            "דוד לוי ז״ל" to "דוד לוי",
            "ירח" to "הירח",
            "טוגו" to "ממלכת טוגו",
            "ג׳ירפה" to "ג'ירפה",
            "גירפה" to "ג'ירפה",
            "גורג וושינגטון" to "ג'ורג' וושינגטון",
            "שי עגנון" to "ש\"י עגנון",
            "המספר פאי" to "פאי",
            "המלך פאי" to "פאי המלך",
            "המשורר כהן" to null,
            "המשורר עגנון" to "ש\"י עגנון",
            "הסופר שי עגנון" to "ש\"י עגנון",
            "ג'ירפות" to null,
            "python" to "Python",
            "כֹּהֵן" to "כהן",
            "הרב כהן" to null,
            "משהו אחר לגמרי" to null,
            "" to null,
        )
        assertEquals(expected, expected.mapValues { title(it.key) })
    }

    @Test
    fun `asks which of the meanings that the file has`() {
        val which = wiki.find("תות") as Lookup.Which
        assertEquals("תות", which.title)
        assertEquals(
            listOf(
                Article.Meaning("תות_(פרי)", "תות (פרי)", "פרי אדום"),
                Article.Meaning("תות_(להקה)", "תות (להקה)", "להקה מהצפון"),
            ),
            which.options,
        )
        assertTrue(wiki.open(which.options[0].path) is Lookup.Found)
    }

    @Test
    fun `a list of meanings that came out empty is made of the titles`() {
        val which = wiki.find("רמה") as Lookup.Which
        assertEquals(listOf("רמה (גאוגרפיה)", "רמה (שם)"), which.options.map { it.title })
        assertEquals(listOf("אילן א", "אילן ב"), (wiki.find("אילן") as Lookup.Which).options.map { it.title })
    }

    @Test
    fun `lists of one meaning that lead to each other are no answer`() {
        fun list(to: String) = page(
            "<p>האם התכוונתם ל...</p><ul><li><a href=\"./$to\">$to</a></li></ul><table class=\"dmbox\"></table>",
        )
        val file = ZimWriter().article("כהן", list("לוי")).article("לוי", list("כהן"))
            .article("בר", list("בר_(פירושונים)")).redirect("בר (פירושונים)", "בר")
            .article("גל", list("גל_(ים)")).article("גל (ים)", article("גל"))
        val wiki = Encyclopedia(ZimFile.open(BytesSource(file.bytes())))
        assertEquals(Lookup.Nothing, wiki.find("כהן"))
        assertEquals(Lookup.Nothing, wiki.find("בר"))
        assertEquals("גל (ים)", (wiki.find("גל") as? Lookup.Found)?.article?.title)
    }

    @Test
    fun `a chapter of an article is found by what it is of`() {
        val land = page(
            "<p>לוביה היא מדינה.</p><h2>היסטוריה וארכאולוגיה</h2><h3>העת העתיקה</h3><p>בראשית היו שבטים.</p>" +
                "<h2>כלכלה</h2><p>הכלכלה נשענת על נפט.</p><h3>תחבורה</h3><p>אין בה רכבות.</p>",
        )
        val file = ZimWriter().article("לוביה", land).article("כלכלת טוניס", article("כלכלת טוניס"))
        val wiki = Encyclopedia(ZimFile.open(BytesSource(file.bytes())))
        fun parts(said: String) = (wiki.find(said) as? Lookup.Found)?.article?.let { it.title to Reading.of(it).parts }
        assertEquals(
            "לוביה, כלכלה" to listOf("הכלכלה נשענת על נפט.", "תחבורה: אין בה רכבות."),
            parts("הכלכלה של לוביה"),
        )
        assertEquals(
            "לוביה, היסטוריה וארכאולוגיה" to listOf("העת העתיקה: בראשית היו שבטים."),
            parts("ההיסטוריה של לוביה"),
        )
        assertEquals("לוביה, תחבורה" to listOf("אין בה רכבות."), parts("התחבורה של לוביה"))
        assertEquals("כלכלת טוניס", parts("הכלכלה של טוניס")?.first)
        assertEquals(null, parts("המטבח של לוביה"))
        assertEquals(null, parts("הכלכלה של ארץ אחרת"))
    }

    @Test
    fun `who directed it is asked of the film, and not of the ship`() {
        fun film(by: String) = page("""<table class="infobox"><tr><th>בימוי</th><td>$by</td></tr></table><p>סרט.</p>""")
        val file = ZimWriter().article("ספינה", article("ספינה")).article("ספינה (סרט, 1997)", film("דוד לוי"))
            .article(
                "מגדל",
                article("מגדל"),
            ).article("מגדל (סרט)", film("דנה כהן")).article("מגדל (סרט, 1950)", film("רון"))
        val wiki = Encyclopedia(ZimFile.open(BytesSource(file.bytes())))
        val today = LocalDate.of(2026, 12, 27)
        fun title(found: Lookup) = (found as? Lookup.Found)?.article?.title
        assertEquals("ספינה (סרט, 1997)", title(wiki.find("ספינה", Fact.DIRECTOR, today)))
        assertEquals("ספינה", title(wiki.find("ספינה", Fact.COUNTRY, today)))
        assertEquals("ספינה", title(wiki.find("ספינה", Fact.PAINTER, today)))
        assertEquals(2, (wiki.find("המגדל", Fact.DIRECTOR, today) as Lookup.Which).options.size)
    }

    @Test
    fun `any article is one worth reading`() {
        val long = "הוא כתב ספרים רבים שלומדים בהם עד היום, והיה גם רופא בחצר המלך ומנהיג הקהילה. " +
            "הוא עסק גם באסטרונומיה ובמתמטיקה ובעוד תחומים."
        val file = ZimWriter()
            .article("קצר", article("קצר"))
            .article("רשימת ספרים", page("<p>$long</p>"))
            .article("1948", page("<p>$long</p>"))
            .article("רוצח", page("<p>$long נרצח.</p>"))
            .article("רמב\"ם", page("<p>$long</p>"))
            .redirect("הנשר הגדול", "רמב\"ם")
        val wiki = Encyclopedia(ZimFile.open(BytesSource(file.bytes())))
        val titles = (1..20).map { (wiki.any(Random(it)) as Lookup.Found).article.title }
        assertEquals(setOf("רמב\"ם"), titles.toSet())
        val short = Encyclopedia(ZimFile.open(BytesSource(ZimWriter().article("קצר", article("קצר")).bytes())))
        assertEquals(Lookup.Nothing, short.any(Random(1)))
    }

    @Test
    fun `counts the letters between two names`() {
        assertEquals(0, Encyclopedia.distance("שלום", "שלום", 2))
        assertEquals(1, Encyclopedia.distance("שלום", "שלם", 2))
        assertEquals(2, Encyclopedia.distance("שבתאי צבי", "שבתי צבא", 2))
        assertTrue(Encyclopedia.distance("שלום", "כיסא", 2) > 2)
    }
}
