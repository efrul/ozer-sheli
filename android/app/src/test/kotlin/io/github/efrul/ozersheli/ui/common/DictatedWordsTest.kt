package io.github.efrul.ozersheli.ui.common

import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.ui.common.Dictated.DropLine
import io.github.efrul.ozersheli.ui.common.Dictated.DropWord
import io.github.efrul.ozersheli.ui.common.Dictated.Stop
import io.github.efrul.ozersheli.ui.common.Dictated.Words
import io.github.efrul.ozersheli.ui.notes.NoteDraft
import io.github.efrul.ozersheli.ui.notes.dictated
import org.junit.Assert.assertEquals
import org.junit.Test

/** Marks, corrections and the end of a long dictation, as they are said (docs/design/screens.md §4). */
class DictatedWordsTest {
    private fun text(said: String) =
        DictatedWords.read(said).joinToString("|") { (it as? Words)?.text ?: it.toString() }

    @Test
    fun `marks are written as marks`() {
        assertEquals("שלום, מה שלומך?", text("שלום פסיק מה שלומך סימן שאלה"))
        assertEquals("קניות:\nחלב\nלחם.", text("קניות נקודתיים שורה חדשה חלב שורה חדשה לחם נקודה"))
        assertEquals("ראשון\n\nשני", text("ראשון פסקה חדשה שני"))
        assertEquals("תל אביב-יפו (מרכז)!", text("תל אביב מקף יפו פתח סוגריים מרכז סגור סוגריים סימן קריאה"))
        assertEquals("the engine wrote its own", "שלום, מה שלומך?", text("שלום, מה שלומך?"))
    }

    @Test
    fun `a point that is a word stays a word`() {
        assertEquals("יש עוד נקודה חשובה", text("יש עוד נקודה חשובה"))
        assertEquals("נקודה אחת למחשבה", text("נקודה אחת למחשבה"))
        assertEquals("הנקודה היא שאיחרנו.", text("הנקודה היא שאיחרנו נקודה"))
    }

    @Test
    fun `corrections and the end are not written`() {
        assertEquals(listOf(DropWord), DictatedWords.read("תמחקו את המילה האחרונה"))
        assertEquals(listOf(DropWord), DictatedWords.read("מחק מילה אחרונה."))
        assertEquals(listOf(Words("חלב"), DropWord, Words("לחם")), DictatedWords.read("חלב תמחקי את המילה האחרונה לחם"))
        assertEquals(listOf(DropLine), DictatedWords.read("למחוק את השורה האחרונה"))
        assertEquals("a thing to do", "לא לשכוח למחוק את השורה האחרונה", text("לא לשכוח למחוק את השורה האחרונה"))
        assertEquals("תמחק את התמונות", text("תמחק את התמונות"))
        assertEquals(listOf(Words("להתראות"), Stop), DictatedWords.read("להתראות סוף הכתבה"))
        assertEquals(listOf(Stop), DictatedWords.read("תפסיקו את ההכתבה"))
        assertEquals("in a text it is a word", "זהו", text("זהו"))
        assertEquals(listOf(Words("ביצים"), Stop), DictatedWords.read("ביצים זהו", rows = true))
    }

    @Test
    fun `the parts of a dictation go on in one paragraph, after a line of their own`() {
        val said =
            listOf("הגענו לחוף", "פסיק והיה חם", "נקודה", "שורה חדשה", "בערב חזרנו מאוחר", "תמחקו את המילה האחרונה")
        val body = said.flatMap { DictatedWords.read(it) }.foldIndexed(NoteDraft(body = "יומן")) { i, draft, part ->
            draft.dictated(if (part is Words) part.copy(first = i == 0) else part)
        }.body
        assertEquals("יומן\nהגענו לחוף, והיה חם.\nבערב חזרנו", body)
        assertEquals("יומן\nהגענו לחוף, והיה חם.", NoteDraft(body = body).dictated(DropLine).body)
        assertEquals("", NoteDraft(body = "יומן").dictated(DropWord).body)
    }

    @Test
    fun `in a checklist each line is a row, and the last open one is corrected`() {
        val done = NoteItem(id = 9, noteId = 1, text = "כבר קנינו", done = true)
        val start = NoteDraft(checklist = true, items = listOf(done))
        val rows = start.dictated(Words("חלב\nלחם שחור", first = true)).dictated(Words(", ביצים"))
        assertEquals(listOf("חלב", "לחם שחור", "ביצים"), rows.open.map { it.text })
        val fewer = rows.dictated(DropLine).dictated(DropWord)
        assertEquals(listOf("חלב", "לחם"), fewer.open.map { it.text })
        assertEquals(listOf("חלב"), fewer.dictated(DropWord).open.map { it.text })
        assertEquals(start, start.dictated(DropWord))
    }
}
