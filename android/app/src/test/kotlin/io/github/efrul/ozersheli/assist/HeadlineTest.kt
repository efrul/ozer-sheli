package io.github.efrul.ozersheli.assist

import androidx.compose.ui.text.style.TextDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What stands large on the answer sheet, and what small (docs/design/screens.md §3). */
class HeadlineTest {
    @Test
    fun `an answer that begins with a name in English still goes from right to left`() {
        assertEquals(TextDirection.Rtl, answerDirection("Samsung Music לא התחיל לנגן את האלבום."))
        assertEquals(TextDirection.Content, answerDirection("054-1234567"))
        assertEquals(TextDirection.Content, answerDirection("Good morning"))
    }

    private fun answer(text: String) = Headline.of(text, done = false)

    private fun action(text: String) = Headline.of(text, done = true)

    @Test
    fun `an answer of one figure is the figure, with its words under it`() {
        assertEquals(Headline("16:39", "שקיעה היום בירושלים"), answer("שקיעה היום בירושלים: 16:39."))
        assertEquals(Headline("16:39", "השקיעה היום בירושלים"), answer("השקיעה היום ב-16:39 בירושלים"))
        assertEquals(Headline("23:18", "השעה"), answer("השעה 23:18."))
        assertEquals(Headline("80%", "הסוללה"), answer("הסוללה ב-80%."))
        assertEquals(Headline("60", "12 כפול 5"), answer("12 כפול 5 = 60"))
        assertEquals(Headline("36", "15% מ-240"), answer("15% מ-240 זה 36"))
        assertTrue(answer("השעה 23:18.").isFigure)
    }

    @Test
    fun `an answer with a name and a value is the value`() {
        assertEquals(Headline("חולין מ״ב", "הדף היומי היום"), answer("הדף היומי היום: חולין מ״ב."))
        assertEquals(Headline("052-123-4567", "המספר של נועם"), answer("המספר של נועם: 052-123-4567."))
        assertFalse(answer("הדף היומי היום: חולין מ״ב.").isFigure)
        assertEquals(
            Headline("מה אומרים היום בתפילה", "ביקשתם היום ב-01:25"),
            answer("ביקשתם היום ב-01:25: \"מה אומרים היום בתפילה\"."),
        )
    }

    @Test
    fun `what cannot be split stays as it was said`() {
        assertEquals(Headline("היום יום שלישי, 22 בדצמבר"), answer("היום יום שלישי, 22 בדצמבר."))
        // Two times: neither is the answer by itself.
        val both = "סוף זמן קריאת שמע לפי המג״א 08:24 ולפי הגר״א 09:03"
        assertEquals(Headline(both), answer(both))
        assertEquals(Headline("שלום! במה אפשר לעזור?"), answer("שלום! במה אפשר לעזור?"))
    }

    @Test
    fun `an action says what was done in small, and to what in large`() {
        assertEquals(
            Headline("לקנות חלב", "כיוונתי תזכורת מחר ב-08:00"),
            action("כיוונתי תזכורת מחר ב-08:00: לקנות חלב"),
        )
        assertEquals(Headline("07:00", "כיוונתי שעון מעורר"), action("כיוונתי שעון מעורר ל-07:00"))
        assertEquals(Headline("10 דקות", "הפעלתי טיימר"), action("הפעלתי טיימר ל-10 דקות"))
        assertEquals(Headline("הדלקתי את הפנס"), action("הדלקתי את הפנס."))
        assertFalse(action("הדלקתי את הפנס.").isFigure)
    }
}
