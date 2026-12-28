package io.github.efrul.ozersheli.zim

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ArticleTextTest {
    private fun read(body: String) = ArticleText.of("<body><div class=\"mw-parser-output\">$body</div></body>", "ערך")

    private fun paragraphs(body: String) = read(body).paragraphs.map { it.text }

    @Test
    fun `only the text of the paragraphs is read`() {
        val body = """
            <!-- הערה <p>לא</p> --><style>p { color: red }</style>
            <div class="hatnote">ערך זה עוסק באיש. <p>לא</p></div>
            <div class="ambox"><p>ערך זה דורש עריכה.</p></div>
            <figure><img alt="a > b" src="x.png"><figcaption>תמונה</figcaption></figure>
            <p class="mw-empty-elt"></p>
            <p><b>דוד&nbsp;לוי</b><sup class="reference"><a href="#n1">[1]</a></sup> היה <a href="./סופר">סופר</a>
            &quot;גדול&quot;<span style="display: none">נסתר</span> , ומשורר &amp; צייר&#33;</p>
            <p>פסקה שנייה<br>בשתי שורות.</p>
            <div class="catlinks"><p>קטגוריות</p></div>
        """
        assertEquals(listOf("דוד לוי היה סופר \"גדול\", ומשורר & צייר!", "פסקה שנייה בשתי שורות."), paragraphs(body))
    }

    @Test
    fun `names in other letters are left out and years are not`() {
        assertEquals(
            "תאודור הרצל (2 במאי 1860 – 3 ביולי 1904) היה עיתונאי.",
            ArticleText.clean("תאודור הרצל (בגרמנית: Theodor Herzl; 2 במאי 1860 – 3 ביולי 1904) היה עיתונאי."),
        )
        assertEquals("דמוקרטיה היא שיטת משטר.", ArticleText.clean("דמוקרטיה (ביוונית: Δημοκρατία) היא שיטת משטר."))
        assertEquals("רוסיה, מדינה.", ArticleText.clean("רוסיה (ברוסית: Россия, בליטון (רו'): Rossiya; האזנה), מדינה."))
        assertEquals("סוקרטס (470 (או 469) – 399) היה.", ArticleText.clean("סוקרטס (470 (או 469) – 399) היה."))
        assertEquals("ירושלים (בירת ישראל), עיר.", ArticleText.clean("ירושלים (בירת ישראל) , עיר."))
        assertEquals("כך נטען.", ArticleText.clean("כך נטען[דרוש מקור] ( )."))
    }

    @Test
    fun `what a page says of the day it was packed is left out`() {
        assertEquals(
            listOf("הלוח העברי הוא לוח שנה.", "עוד."),
            paragraphs("<p>היום בלוח העברי</p><p>יום שני <a>[ריענון]</a></p><p>הלוח העברי הוא לוח שנה.</p><p>עוד.</p>"),
        )
    }

    @Test
    fun `paragraphs know their heading, and what comes after the article is not read`() {
        val article = read(
            "<p>פתיחה.</p><h2><span></span>חייו</h2><p>נולד בעיר.</p><h3>ילדותו</h3><p>למד.</p>" +
                "<h2>ראו גם</h2><p>לא</p><h2>עוד</h2><p>לא</p>",
        )
        assertEquals(
            listOf("פתיחה." to null, "נולד בעיר." to "חייו", "למד." to "ילדותו"),
            article.paragraphs.map { it.text to it.heading },
        )
    }

    @Test
    fun `a list that a paragraph announces is read with it, and another list is not`() {
        assertEquals(
            listOf("יש שלושה סוגים: עץ, אבן, ברזל קל.", "ועוד משהו."),
            paragraphs(
                "<p>יש שלושה סוגים:</p><ul><li>עץ;</li><li>אבן.</li><li>ברזל קל</li></ul>" +
                    "<p>ועוד משהו.</p><ul><li>לא</li></ul>",
            ),
        )
        assertEquals(listOf("אלה הנתונים."), paragraphs("<p>אלה הנתונים:</p><table><tr><td>1</td></tr></table>"))
        val long = paragraphs("<p>החברים:</p><ul>" + "<li>שם ארוך של חבר אחד</li>".repeat(40) + "</ul>").single()
        assertTrue(long.endsWith("חבר אחד ועוד.") && long.length < 320, long)
    }

    @Test
    fun `parentheses keep nothing of a name that was left out`() {
        assertEquals(
            listOf("שמעון לוי (2 באוגוסט 1923) היה סופר."),
            paragraphs("<p>שמעון לוי (<span class=\"noprint\">?</span>; להאזנה כאן; 2 באוגוסט 1923) היה סופר.</p>"),
        )
    }

    @Test
    fun `the box at the side gives facts and no paragraphs`() {
        val article = read(
            """<table class="infobox vcard"><caption>דוד לוי</caption><tbody>
            <tr><td colspan="2"><p>תמונה</p></td></tr>
            <tr><th scope="row">לידה</th><td><a href="./1860">1860</a><br>פשט</td></tr>
            <tr><th>מדינה</th><td><span style="display:none">ישראל</span><a href="./ישראל">ישראל</a></td></tr>
            <tr><td><table><tr><th>פנימי</th><td>לא</td></tr></table></td></tr>
            <tr><th>יצירות</th><td><ul><li>ספר</li><li>שיר</li></ul></td></tr>
            </tbody></table><p>דוד לוי היה סופר.</p>""",
        )
        assertEquals(mapOf("לידה" to "1860, פשט", "מדינה" to "ישראל", "יצירות" to "ספר, שיר"), article.facts)
        assertEquals(listOf("דוד לוי היה סופר."), article.paragraphs.map { it.text })
    }

    @Test
    fun `an article that links to a page of meanings is still an article`() {
        val article = read(
            "<p>משה <span class=\"nodisambig\"><a href=\"./תות\">תות</a></span></p>" +
                "<ul><li><a href=\"./א\">א</a></li></ul>",
        )
        assertTrue(article.meanings.isEmpty())
        assertEquals("משה תות", article.paragraphs.first().text)
    }

    @Test
    fun `broken HTML is taken as it comes`() {
        assertEquals("אחת", ArticleText.of("<p>אחת</p>", "ערך").paragraphs.single().text)
        assertEquals(listOf("אחת", "שתיים < שלוש"), paragraphs("<p>אחת</p><p>שתיים < שלוש"))
        val broken = listOf(
            "<p",
            "<table class=\"infobox\"><tr><td>x",
            "<!-- ",
            "<script>",
            "<p>&#xFFFFFF;&#99999999;",
            "<a href=",
        )
        broken.forEach(::read)
    }

    @Test
    fun `an article is cut into parts of whole sentences`() {
        val sentence = "זה משפט שיש בו כמה מילים, והוא נגמר כאן. "
        val article = Article(
            "ערך",
            listOf(
                Article.Paragraph(sentence.repeat(10).trim()),
                Article.Paragraph("קצר.", "חייו"),
                Article.Paragraph("א. ב. יהושע כתב 3.5 ספרים (לא. הרבה). וזהו.", "חייו"),
            ),
        )
        val parts = Reading.of(article).parts
        assertEquals(sentence.repeat(4).trim(), parts[0])
        assertTrue(parts.dropLast(1).all { it.endsWith(".") && it.length <= 420 })
        assertEquals("חייו: קצר. א. ב. יהושע כתב 3.5 ספרים (לא. הרבה). וזהו.", parts.last())
        assertEquals(
            listOf("א. ב. יהושע כתב 3.5 ספרים (לא. הרבה).", "וזהו."),
            Reading.sentences("א. ב. יהושע כתב 3.5 ספרים (לא. הרבה). וזהו."),
        )
    }
}
