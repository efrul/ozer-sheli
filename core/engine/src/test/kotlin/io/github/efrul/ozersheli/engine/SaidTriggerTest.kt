package io.github.efrul.ozersheli.engine

import org.junit.jupiter.api.Assertions.assertEquals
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
    fun `what is on or off is named in place of its pronoun`() {
        assertEquals("אם הוויפי דלוק תכבה את הוויפי", SaidTrigger.named("אם הוויפי דלוק תכבה אותו"))
        assertEquals(
            "כשאני יוצא והבלוטוס כבוי תדליק את הבלוטוס",
            SaidTrigger.named("כשאני יוצא והבלוטוס כבוי תדליק אותו"),
        )
        for (text in listOf("תדליק את הפנס ותכבה אותו", "אם הוויפי דלוק תכבה בלוטוס")) {
            assertEquals(text, SaidTrigger.named(text))
        }
    }
}
