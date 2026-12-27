package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.wiki.WikiSource
import io.github.efrul.ozersheli.zim.ChannelSource
import io.github.efrul.ozersheli.zim.Encyclopedia
import io.github.efrul.ozersheli.zim.ZimException
import io.github.efrul.ozersheli.zim.ZimFile
import io.github.efrul.ozersheli.zim.ZimWriter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDateTime

/** `wiki.answer` and `wiki.next`: "מי היה הרמב״ם", and after it "המשך" (ADR-0023). */
class WikiBuiltinsTest {
    private val now = LocalDateTime.parse("2026-12-27T20:00")

    /** An encyclopedia of a few articles; none when [writer] is null, and one that cannot be read when there is a [problem]. */
    private class Source(writer: ZimWriter?) : WikiSource {
        private val file = writer?.writeTo(File.createTempFile("wiki", ".zim").apply { deleteOnExit() })
        var problem: IOException? = null

        override suspend fun <T> read(block: (Encyclopedia) -> T): T? {
            problem?.let { throw it }
            return file?.let { Encyclopedia(ZimFile.open(ChannelSource.of(it))).use(block) }
        }
    }

    private val sentence = "הוא כתב ספרים רבים שלומדים בהם עד היום, והיה גם רופא בחצר המלך ומנהיג של הקהילה במצרים. "
    private val source = Source(
        ZimWriter()
            .metadata("Title", "ויקיפדיה")
            .article(
                "רמב\"ם",
                "<p>רבי משה בן מימון היה פוסק ופילוסוף.</p><p>${sentence.repeat(2)}</p>" +
                    "<h2>חייו</h2><p>נולד בקורדובה.</p>",
            )
            .article("תות (פרי)", "<p>תות הוא פרי.</p>")
            .article("תות (סדרה)", "<p>תות היא סדרה.</p>"),
    )
    private val talk = WikiTalk()
    private val answer = WikiAnswer(source, talk)
    private val next = WikiNext(talk)

    private suspend fun ask(query: String, at: LocalDateTime = now, dry: Boolean = false): BuiltinResult =
        answer.invoke(mapOf("query" to query), BuiltinContext(at, dryRun = dry))

    private suspend fun more(at: LocalDateTime = now) = next.invoke(emptyMap(), BuiltinContext(at))

    private fun BuiltinResult.text() = data["text"] as String?

    @Test
    fun `the answer says which article it is, and the rest comes part by part`() = runTest {
        val first = ask("הרמב״ם")
        val opening = first.text()!!
        assertTrue(opening, opening.startsWith("רמב\"ם, מתוך ויקיפדיה.\nרבי משה בן מימון היה פוסק ופילוסוף."))
        assertEquals(true, first.data["more"])

        val parts = List(10) { more() }
        assertTrue(parts[0].text()!!.startsWith("רמב\"ם, המשך.\n"))
        val last = parts.first { it.data["more"] == false }
        assertTrue(last.text()!!.endsWith("חייו: נולד בקורדובה."))
        assertEquals("זה כל מה שיש בקובץ על רמב\"ם.", parts.last().text())
    }

    @Test
    fun `an article stays open for a few minutes`() = runTest {
        assertEquals(false, more().data["open"])
        ask("הרמב״ם")
        assertEquals(true, more(now.plusMinutes(9)).data["open"])
        assertEquals(true, more(now.plusMinutes(18)).data["open"])
        assertEquals(false, more(now.plusMinutes(40)).data["open"])
        assertNull(more(now.plusMinutes(40)).text())
    }

    @Test
    fun `a preview opens nothing`() = runTest {
        assertEquals(true, ask("הרמב״ם", dry = true).data["found"])
        assertEquals(false, more().data["open"])
    }

    @Test
    fun `a name with a few meanings asks which, and the one that is picked is opened`() = runTest {
        val which = ask("תות")
        assertEquals("לאיזו משמעות של תות הכוונה? תות (סדרה) ותות (פרי).", which.text())
        @Suppress("UNCHECKED_CAST")
        val items = which.data["items"] as List<Map<String, Any?>>
        assertEquals("מה זה תות (סדרה)", items[0]["request"])
        assertEquals(false, more().data["open"])
        // The last parenthesis is dropped with the punctuation of a request.
        assertEquals("תות (פרי), מתוך ויקיפדיה.\nתות הוא פרי.", ask("תות (פרי").text())
    }

    @Test
    fun `a name that is not in the file says so`() = runTest {
        val nothing = ask("מכונית מעופפת")
        assertEquals("אין ערך על \"מכונית מעופפת\" בוויקיפדיה שבטלפון.", nothing.text())
        assertEquals(true, nothing.data["file"])
        assertEquals(false, nothing.data["found"])
    }

    @Test
    fun `without a file there is nothing to say, and the pack searches the web`() = runTest {
        val none = WikiAnswer(Source(null), talk).invoke(mapOf("query" to "הרמב״ם"), BuiltinContext(now))
        assertTrue(none.ok)
        assertEquals(false, none.data["file"])
        assertNull(none.text())
    }

    @Test
    fun `a file that is gone or damaged is said, and does not fail`() = runTest {
        source.problem = FileNotFoundException("content://x")
        assertTrue(ask("הרמב״ם").text()!!.startsWith("קובץ ויקיפדיה לא נמצא במקום שלו."))
        source.problem = ZimException("cut")
        val damaged = ask("הרמב״ם")
        assertTrue(damaged.text()!!.startsWith("קובץ ויקיפדיה שבטלפון פגום."))
        assertFalse(damaged.data["found"] as Boolean)
    }
}
