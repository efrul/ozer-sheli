package io.github.efrul.ozersheli.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Other words for what an automation waits for (docs/platform/automation.md §3.1). */
class SaidTriggerTest {
    @Test
    fun `a while after something is what waits, and the request without it`() {
        val said = SaidTrigger.after("תכבה וויפי חמש דקות אחרי שאני יוצא")
        assertEquals(listOf("תכבה וויפי חמש דקות", "וויפי חמש דקות", "חמש דקות", "דקות"), said.map { it.length })
        assertEquals("תכבה וויפי כשאני יוצא", said[2].rest)
    }

    @Test
    fun `an hour after Shabbat, or after a call, says no clause`() {
        for (text in listOf(
            "שעה אחרי שבת תדליק וויפי",
            "אחרי שאני יוצא תכבה",
            "שעה אחרי האוכל תזכיר לי",
            "תכבה וויפי",
        )) {
            assertEquals(emptyList<Any>(), SaidTrigger.after(text), text)
        }
    }

    @Test
    fun `hours at the end go before the every`() {
        assertEquals(
            listOf("בין שמונה לעשר כל שעה תזכיר לי לשתות"),
            SaidTrigger.hoursFirst("כל שעה תזכיר לי לשתות בין שמונה לעשר"),
        )
        assertTrue(
            "בין שמונה לעשר כל שעה תזכיר לי לשתות" in SaidTrigger.hoursFirst("תזכיר לי לשתות כל שעה בין שמונה לעשר"),
        )
        // "מים עד" is no hour, so both ways are tried.
        assertTrue(
            "משמונה בבוקר עד שש כל שעה תזכיר לי לשתות מים" in
                SaidTrigger.hoursFirst("כל שעה תזכיר לי לשתות מים עד שש"),
        )
        for (text in listOf("תזכיר לי לשתות בין שמונה לעשר", "כל שעה תזכיר לי לשתות מים")) {
            assertEquals(emptyList<String>(), SaidTrigger.hoursFirst(text), text)
        }
    }

    @Test
    fun `after one hour and before another is between them`() {
        assertEquals(
            "כשאני מגיע הביתה בין שמונה לעשר תדליק את הפנס",
            SaidTrigger.between("כשאני מגיע הביתה אחרי שמונה ולפני עשר תדליק את הפנס"),
        )
        assertEquals(
            "כשאני מגיע הביתה בין שמונה וחצי בערב לעשר בלילה תדליק את הפנס",
            SaidTrigger.between("כשאני מגיע הביתה אחרי שמונה וחצי בערב ולפני עשר בלילה תדליק את הפנס"),
        )
        assertEquals("כשאבא מתקשר בין 8:00 ל-10:00 תענה", SaidTrigger.between("כשאבא מתקשר אחרי 8:00 ועד 10:00 תענה"))
        for (text in listOf(
            "כשאני מגיע הביתה אחרי שמונה תדליק את הפנס",
            "אחרי שמונה דקות ולפני עשר תדליק את הפנס",
            "אחרי השקיעה ולפני עשר תדליק את הפנס",
        )) {
            assertEquals(text, SaidTrigger.between(text))
        }
    }

    @Test
    fun `what is on or off is named in place of its pronoun`() {
        assertEquals("אם הוויפי דלוק תכבה את הוויפי", SaidTrigger.named("אם הוויפי דלוק תכבה אותו"))
        assertEquals(
            "כשאני יוצא והבלוטוס כבוי תדליק את הבלוטוס",
            SaidTrigger.named("כשאני יוצא והבלוטוס כבוי תדליק אותו"),
        )
        for (text in listOf(
            "תדליק את הפנס ותכבה אותו",
            "אם הוויפי דלוק תכבה בלוטוס",
            "כשהמסך דלוק תפתח את הקובץ ותמחק אותו",
        )) {
            assertEquals(text, SaidTrigger.named(text))
        }
    }
}
