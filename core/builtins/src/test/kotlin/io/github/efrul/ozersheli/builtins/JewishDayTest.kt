package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** What is said in the prayers on a day, the moon and the year ([HebcalPrayer], [HebcalMonth]), and [DateSince]. */
class JewishDayTest {
    // Monday, 18 Tevet 5787.
    private val context =
        BuiltinContext(LocalDateTime.parse("2026-12-28T10:00"), zone = ZoneId.of("Asia/Jerusalem"))

    private suspend fun Builtin.ask(vararg args: Pair<String, Any?>): BuiltinResult = invoke(mapOf(*args), context)

    private suspend fun prayer(part: String, date: String = "") =
        HebcalPrayer().ask("part" to part, "date" to date).data

    private suspend fun month(what: String) = HebcalMonth().ask("what" to what).data["text"]

    @Test
    fun `whether tachanun is said`() = runTest {
        assertEquals("היום אומרים תחנון.", prayer("tachanun")["text"])
        assertEquals("בשבת לא אומרים תחנון.", prayer("tachanun", "2027-01-02")["text"])
        assertEquals("ביום שישי אומרים תחנון בשחרית, ולא במנחה.", prayer("tachanun", "2027-01-01")["text"])
        assertEquals("ב-23 בינואר 2027 לא אומרים תחנון (ט״ו בשבט).", prayer("tachanun", "2027-01-23")["text"])
        // The days after Shavuot, on which some say it and some do not.
        assertNull(prayer("tachanun", "2027-06-14")["said"])
    }

    @Test
    fun `hallel and yaaleh veyavo`() = runTest {
        assertEquals(false, prayer("hallel")["said"])
        assertEquals("ב-9 בינואר 2027 אומרים חצי הלל (ראש חודש שבט).", prayer("hallel", "2027-01-09")["text"])
        assertTrue("הלל שלם" in prayer("hallel", "2027-04-22")["text"].toString(), "Pesach")
        assertNull(prayer("hallel", "2027-05-12")["said"], "Independence Day")
        assertEquals(true, prayer("yaale", "2027-01-09")["said"])
        assertEquals(false, prayer("yaale")["said"])
        assertFalse(HebcalPrayer().ask("part" to "kedusha").ok)
    }

    @Test
    fun `all that is said on a day, and nothing of what is not`() = runTest {
        suspend fun all(date: String) = prayer("all", date)["text"].toString().lines()
        val rain = "אומרים \"משיב הרוח ומוריד הגשם\", עד מוסף של א׳ בפסח. " +
            "בברכת השנים: \"ותן טל ומטר לברכה\", עד ערב פסח."
        assertEquals(listOf("ב-5 בינואר 2027 אומרים תחנון.", rain), all("2027-01-05"))
        assertEquals(
            listOf("ב-9 בינואר 2027 לא אומרים תחנון (ראש חודש שבט).", "אומרים חצי הלל.", "אומרים יעלה ויבוא.", rain),
            all("2027-01-09"),
        )
        assertTrue("אומרים על הניסים." in all("2027-03-23"), "Purim")
    }

    @Test
    fun `which rain is said, and until when`() = runTest {
        assertEquals(
            "היום אומרים \"משיב הרוח ומוריד הגשם\", עד מוסף של א׳ בפסח. " +
                "בברכת השנים: \"ותן טל ומטר לברכה\", עד ערב פסח.",
            prayer("rain")["text"],
        )
        assertEquals(
            "ב-1 ביוני 2027 אומרים \"מוריד הטל\", עד מוסף של שמיני עצרת. " +
                "בברכת השנים: \"ותן ברכה\", ו\"ותן טל ומטר\" מתחיל בליל ז׳ בחשון.",
            prayer("rain", "2027-06-01")["text"],
        )
        // Abroad the request for rain begins sixty days after the tekufa.
        val london = HebcalPrayer({ ZmanimPlaces.find("london")!! })
        val autumn = london.ask("part" to "rain", "date" to "2027-11-15").data["text"].toString()
        assertTrue("מתחיל בליל 5 בדצמבר" in autumn || "מתחיל בליל 6 בדצמבר" in autumn, autumn)
    }

    @Test
    fun `the molad is as it is reckoned by hand`() = runTest {
        // Thursday, 23 hours, 55 minutes and 5 parts: BaHaRaD and 71,569 months of 29 days, 12 hours and 793 parts.
        assertEquals("המולד של שבט: יום חמישי, 7 בינואר, 23:55 ו-5 חלקים.", month("molad"))
        assertEquals(
            "מברכים את חודש שבט בשבת, 2 בינואר. ראש חודש: יום שבת, 9 בינואר. המולד: יום חמישי, 7 בינואר, 23:55 ו-5 חלקים.",
            month("mevarchim"),
        )
    }

    @Test
    fun `the moon is blessed this month, or the next one when it is over`() = runTest {
        // On the 18th of the month it is over.
        assertTrue(month("levana").toString().startsWith("ברכת הלבנה של שבט: "), month("levana").toString())
        val earlier = context.copy(now = LocalDateTime.parse("2026-12-20T10:00"))
        val text = HebcalMonth().invoke(mapOf("what" to "levana"), earlier).data["text"].toString()
        assertTrue(text.startsWith("ברכת הלבנה של טבת: "), text)
    }

    @Test
    fun `the tekufa, a leap year and the shmita`() = runTest {
        // A quarter of 365 days and a quarter after another, since the evening of 7.4.2009.
        assertEquals("תקופת טבת: יום רביעי, 6 בינואר ב-22:30.", month("tekufa"))
        assertEquals("תשפ״ז היא שנה מעוברת, עם שני חודשי אדר. השנה המעוברת הבאה: תש״צ.", month("leap"))
        assertEquals("תשפ״ז היא השנה ה-5 לשמיטה. שנת השמיטה הבאה: תשפ״ט.", month("shmita"))
    }

    @Test
    fun `how long ago a day was, and an age`() = runTest {
        // The date slot gives the next 3rd of March, and the past one is meant.
        val march = DateSince().ask("date" to "2027-03-03").data
        assertEquals("עברו 300 ימים, שהם 9 חודשים ו-25 ימים", march["text"])
        assertEquals("2026-03-03", march["date"])
        assertEquals("עבר יום אחד", DateSince().ask("date" to "2026-12-27").data["text"])
        // י׳ בניסן by the Hebrew calendar, 5 בינואר by its own, and Tuesday of the week before.
        assertEquals("2026-03-28", DateSince().ask("date" to "2027-04-17[u-ca=hebrew]").data["date"])
        assertEquals("2026-01-01", DateSince().ask("date" to "2027-01-01[u-ca=gregory]").data["date"])
        assertEquals("2026-12-22", DateSince().ask("date" to "2026-12-29").data["date"])
        // כ״ה באדר ב׳ of 5787 is after כ״ה באדר of 5786.
        assertEquals("2026-03-14", DateSince().ask("date" to "2027-04-03[u-ca=hebrew]").data["date"])
        assertEquals("36", DateSince().ask("date" to "1990-05-03", "year" to "").data["age"])
        assertEquals("40 או 41", DateSince().ask("date" to "", "year" to 1985).data["age"])
        assertEquals("עברה שנה", DateSince().ask("year" to 2025).data["text"])
        assertEquals("עברו שנתיים", DateSince().ask("year" to 2024).data["text"])
        assertFalse(DateSince().ask("date" to "2029-01-01").ok)
        assertFalse(DateSince().ask("date" to "2026-12-28").ok)
    }

    @Test
    fun `how many days a month has`() = runTest {
        assertEquals("פברואר 2027: 28 ימים", MonthLength().ask("month" to "2").data["text"])
        assertEquals("פברואר 2028: 29 ימים", MonthLength().ask("month" to "2", "year" to 2028).data["text"])
        assertEquals("דצמבר 2026: 31 ימים", MonthLength().ask("month" to "12").data["text"])
        assertFalse(MonthLength().ask("month" to "13").ok)
    }
}
