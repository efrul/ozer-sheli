package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The expected learnings were checked against another calendar of the same cycles. */
class DailyLearningTest {
    private val learning = DailyLearning()

    private fun day(date: String) = LocalDate.parse(date)

    @Test
    fun `the Rambam of a day, one chapter and three`() {
        assertEquals("הלכות נדרים פרק ה׳", learning.rambam(day("2026-12-28")))
        assertEquals("הלכות ממרים פרקים א׳ עד ג׳", learning.rambamThree(day("2026-12-28")))
        assertEquals("הקדמת הרמב״ם, מסירת התורה שבעל פה", learning.rambamThree(day("2027-01-08")))
        assertNull(learning.rambam(day("1984-04-28")))
    }

    @Test
    fun `two mishnayot a day, also from one chapter to the next`() {
        assertEquals("נגעים פרק י״א, משניות י״א ו-י״ב", learning.mishna(day("2026-12-28")))
        assertEquals("נגעים פרק ח׳ משנה י׳, ופרק ט׳ משנה א׳", learning.mishna(day("2026-12-16")))
        assertEquals("ברכות פרק א׳, משניות א׳ ו-ב׳", learning.mishna(day("1947-05-20")))
    }

    @Test
    fun `Tehillim by the day of the Hebrew month`() {
        assertEquals("פרקים פ״ח ו-פ״ט", learning.tehillim(day("2026-12-28")))
        // 29 Tevet is the last day of its month.
        assertEquals("פרקים ק״מ עד ק״נ", learning.tehillim(day("2027-01-08")))
        assertEquals("פרק קי״ט, עד פסוק צ״ו", learning.tehillim(day("2027-01-04")))
        assertEquals("פרק קי״ט, מפסוק צ״ז", learning.tehillim(day("2027-01-05")))
        assertEquals("פרקים א׳ עד ט׳", learning.tehillim(day("2027-01-09")))
    }

    @Test
    fun `every day of the cycles has its learning`() {
        for (i in 0L until 2100) {
            val date = day("2026-12-28").plusDays(i)
            assertTrue(learning.rambam(date)!!.isNotEmpty() && learning.rambamThree(date)!!.isNotEmpty())
            assertTrue(learning.mishna(date)!!.isNotEmpty() && learning.tehillim(date).isNotEmpty())
        }
    }

    @Test
    fun `the builtin tells one learning or all of them`() = runTest {
        val context = BuiltinContext(LocalDateTime.parse("2026-12-28T10:00"))
        suspend fun ask(vararg args: Pair<String, Any?>) = HebcalLearning().invoke(mapOf(*args), context)
        assertEquals("משנה יומית: נגעים פרק י״א, משניות י״א ו-י״ב.", ask("study" to "mishna").data["text"])
        assertEquals(
            "רמב״ם, פרק ליום: הלכות נדרים פרק ה׳.\nרמב״ם, שלושה פרקים: הלכות ממרים פרקים א׳ עד ג׳.",
            ask("study" to "rambam").data["text"],
        )
        assertEquals(5, (ask().data["text"] as String).lines().size)
        assertEquals("פרקים צ׳ עד צ״ו", ask("date" to "2026-12-29").data["tehillim"])
        assertFalse(ask("study" to "zohar").ok)
    }
}
