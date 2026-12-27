package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.SaidCalendar
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.slots.SaidWhen.Repeat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** What a line that names an event says of when it is (docs/nlu/stage1-rules.md §4, "מתי, בשורה חופשית"). */
class SaidWhenTest {
    /** Tuesday, half past seven in the evening. */
    private val now = LocalDateTime.of(2026, 12, 22, 19, 30)

    private fun of(line: String, at: LocalDateTime = now) = SaidWhen.of(line, at).copy(words = emptyList())

    private fun day(month: Int, day: Int, year: Int = 2026) = LocalDate.of(year, month, day)

    private fun at(hour: Int, minute: Int = 0) = LocalTime.of(hour, minute)

    private val tomorrow = day(12, 23)

    @Test
    fun `the day and the hour leave the name, wherever they stand`() {
        val meeting = SaidWhen("פגישה עם דני", tomorrow, time = at(14))
        assertEquals(meeting, of("פגישה עם דני מחר בשתיים"))
        assertEquals(meeting, of("מחר בשתיים פגישה עם דני"))
        assertEquals(meeting, of("מחר פגישה עם דני ב-14:00"))
        assertEquals(meeting, of("פגישה מחר, בשעה 2, עם דני"))
        assertEquals(SaidWhen("אסיפת הורים", time = at(20, 30)), of("בשמונה וחצי בערב אסיפת הורים"))
        assertEquals(SaidWhen("רופא שיניים", time = at(17, 30)), of("רופא שיניים 17:30"))
        assertEquals(SaidWhen("חוג ציור", tomorrow, time = at(8)), of("חוג ציור מחר 8"))
    }

    @Test
    fun `a line without when stays as it is`() {
        for (line in listOf(
            "לקנות 3 ספרים", "פגישה בקומה 5", "יום ההולדת של נגה", "ארוחה בבית של סבתא", "לקנות יין לשבת",
            "אוכל של שבת", "פרק שלישי", "היום הראשון בגן", "לעבור ב-3 חנויות", "להשתתף בשלושה שיעורים",
            "לקנות ב-20 שקל", "לקבוע תור לרופא", "ערב משחקים", "בוקר של כיף", "עוגה לכל יום הולדת",
            "כל יום הולדת אצל סבתא", "חוג כל ראשון ורביעי",
        )) {
            assertEquals(SaidWhen(line), of(line))
        }
        assertEquals(SaidWhen("יום ההולדת של נגה"), of(" יום ההולדת  של נגה "))
    }

    @Test
    fun `a line that only says when has nothing else for a name`() {
        assertEquals(SaidWhen("מחר בשמונה", tomorrow, time = at(8)), of("מחר בשמונה"))
        assertEquals(SaidWhen("17:30", time = at(17, 30)), of("17:30"))
        assertEquals(SaidWhen(""), of("  "))
    }

    @Test
    fun `a date keeps the calendar it was said by`() {
        assertEquals(
            SaidWhen("יום הולדת לאמא", day(7, 22, 2027), SaidCalendar.HEBREW),
            of("יום הולדת לאמא י״ז בתמוז"),
        )
        assertEquals(
            SaidWhen("הרצאה", day(1, 5, 2027), SaidCalendar.GREGORIAN, at(18)),
            of("הרצאה ב-5.1 בשש"),
        )
        assertEquals(
            SaidWhen("טיסה", day(1, 15, 2027), SaidCalendar.GREGORIAN),
            of("ביום שישי ה-15 בינואר טיסה"),
        )
    }

    @Test
    fun `a day that ends the name stays in it`() {
        assertEquals(SaidWhen("צום י״ז בתמוז", day(7, 22, 2027), SaidCalendar.HEBREW), of("צום י״ז בתמוז"))
        assertEquals(SaidWhen("מסיבת ט״ו בשבט", day(1, 23, 2027), SaidCalendar.HEBREW), of("מסיבת ט״ו בשבט"))
        assertEquals(SaidWhen("ארוחת שישי", day(12, 25), time = at(19)), of("ארוחת שישי בשבע"))
        assertEquals(SaidWhen("קבלת שבת", day(12, 25), time = at(16)), of("קבלת שבת בארבע"))
        assertEquals(SaidWhen("שבת חתן", day(12, 26)), of("שבת חתן"))
        assertEquals(SaidWhen("טיול", day(12, 26)), of("טיול בשבת"))
    }

    @Test
    fun `the eve of a holy day is no evening`() {
        assertEquals(SaidWhen("הדלקת נרות", day(12, 25)), of("הדלקת נרות בערב שבת"))
        assertEquals(SaidWhen("ערב שבת אצל סבתא", day(12, 25)), of("ערב שבת אצל סבתא"))
        assertEquals(SaidWhen("ארוחה בערב חג"), of("ארוחה בערב חג"))
        assertEquals(SaidWhen("ארוחה בערב ראש השנה"), of("ארוחה בערב ראש השנה"))
    }

    @Test
    fun `parts of the day place the hour, also apart from it`() {
        val party = SaidWhen("מסיבה", day(12, 22), time = at(21))
        assertEquals(party, of("מסיבה הערב בתשע"))
        assertEquals(party, of("הערב מסיבה בתשע"))
        assertEquals(SaidWhen("ארוחת ערב", tomorrow, time = at(19)), of("ארוחת ערב מחר בשבע"))
        assertEquals(SaidWhen("ארוחת בוקר", tomorrow, time = at(8)), of("ארוחת בוקר מחר בשמונה"))
        assertEquals(SaidWhen("קפה עם רונית", tomorrow, time = at(12)), of("קפה עם רונית מחר בצהריים"))
        assertEquals(SaidWhen("ריצה", tomorrow, time = at(16)), of("מחר אחר הצהריים ריצה"))
    }

    @Test
    fun `an hour to end at, and how long it takes`() {
        assertEquals(SaidWhen("חזרה", time = at(20), end = at(21, 30)), of("חזרה מ-20:00 עד 21:30"))
        assertEquals(SaidWhen("חזרה", tomorrow, time = at(17), end = at(19)), of("חזרה מחר מחמש עד שבע"))
        assertEquals(SaidWhen("חזרה", time = at(20), end = at(22)), of("חזרה משמונה עד עשר בערב"))
        assertEquals(SaidWhen("חזרה", day(12, 22), time = at(20), end = at(22)), of("הערב חזרה משמונה עד עשר"))
        assertEquals(SaidWhen("חזרה", time = at(9), end = at(10, 30)), of("חזרה בין 9:00 ל-10:30"))
        assertEquals(SaidWhen("חזרה", time = at(20), end = at(21, 30)), of("חזרה 20:00-21:30"))
        assertEquals(SaidWhen("משמרת", time = at(22), end = at(2)), of("משמרת מ-22:00 עד 2:00"))
        assertEquals(SaidWhen("חזרה", tomorrow, time = at(17), end = at(18, 30)), of("חזרה מחר בחמש לשעה וחצי"))
        assertEquals(SaidWhen("חזרה", tomorrow, time = at(17), end = at(19)), of("חזרה למשך שעתיים מחר בחמש"))
    }

    @Test
    fun `whole days, and times from now`() {
        assertEquals(SaidWhen("כנס", tomorrow, wholeDay = true), of("כנס מחר כל היום"))
        assertEquals(SaidWhen("להתקשר לבנק", day(12, 22), time = at(21, 30)), of("להתקשר לבנק בעוד שעתיים"))
        assertEquals(SaidWhen("תור לרופא", day(12, 29)), of("תור לרופא בעוד שבוע"))
        assertEquals(SaidWhen("תור לרופא", day(12, 29), time = at(8)), of("בעוד שבוע תור לרופא בשמונה"))
    }

    @Test
    fun `the last day of every month, and the first of a Hebrew one`() {
        val end = SaidWhen("סגירת קופה", day(12, 31), SaidCalendar.GREGORIAN, at(17), repeat = Repeat.MONTH_END)
        assertEquals(end, of("סגירת קופה ביום האחרון של כל חודש בחמש"))
        assertEquals(end, of("בסוף כל חודש בחמש סגירת קופה"))
        assertEquals(
            SaidWhen("יום לימוד", day(1, 8, 2027), SaidCalendar.HEBREW, repeat = Repeat.HEBREW_MONTH_END),
            of("יום לימוד בסוף כל חודש עברי"),
        )
        assertEquals(
            SaidWhen("סעודה", day(1, 9, 2027), SaidCalendar.HEBREW, repeat = Repeat.HEBREW_MONTHLY),
            of("סעודה כל ראש חודש"),
        )
        assertEquals(SaidWhen("סעודה", day(1, 9, 2027), SaidCalendar.HEBREW), of("סעודה בראש חודש שבט"))
    }

    @Test
    fun `an event that comes back`() {
        assertEquals(
            SaidWhen("חוג ציור", day(12, 29), time = at(17), repeat = Repeat.WEEKLY),
            of("חוג ציור כל יום שלישי בחמש"),
        )
        assertEquals(SaidWhen("חוג ציור", day(12, 23), repeat = Repeat.WEEKLY), of("כל רביעי חוג ציור"))
        assertEquals(SaidWhen("חוג כל ראשון ורביעי", time = at(17)), of("חוג כל ראשון ורביעי בחמש"))
        assertEquals(
            SaidWhen("אזכרה לסבא", day(7, 22, 2027), SaidCalendar.HEBREW, repeat = Repeat.YEARLY),
            of("אזכרה לסבא כל שנה בי״ז בתמוז"),
        )
        assertEquals(SaidWhen("פגישת צוות", tomorrow, repeat = Repeat.WEEKLY), of("פגישת צוות מחר כל שבוע"))
        assertEquals(SaidWhen("לקחת כדור", time = at(8), repeat = Repeat.DAILY), of("לקחת כדור כל יום בשמונה"))
        assertEquals(SaidWhen("ועד בית", tomorrow, repeat = Repeat.MONTHLY), of("ועד בית מחר פעם בחודש"))
    }

    @Test
    fun `an hour of a reminder is the next one`() {
        fun of(line: String) = SaidWhen.of(line, now, TimePreference.FUTURE).copy(words = emptyList())
        assertEquals(SaidWhen("לקנות חלב", time = at(20)), of("תזכיר לי בשמונה לקנות חלב"))
        assertEquals(SaidWhen("לקנות חלב", time = at(7)), of("לקנות חלב בשבע"))
        assertEquals(SaidWhen("לקנות חלב", tomorrow, time = at(8)), of("לקנות חלב מחר בשמונה"))
        assertEquals(SaidWhen("לקנות חלב", day(12, 22), time = at(20)), of("לקנות חלב היום בשמונה"))
    }

    @Test
    fun `it may be said as to the assistant`() {
        assertEquals(SaidWhen("פגישה עם דני", tomorrow), of("תוסיפי לי ליומן פגישה עם דני מחר"))
        assertEquals(SaidWhen("תור לרופא", tomorrow), of("לקבוע ביומן תור לרופא מחר"))
        assertEquals(SaidWhen("להתקשר לבנק", tomorrow, time = at(8)), of("תזכיר לי להתקשר לבנק מחר בשמונה"))
        assertEquals(SaidWhen("תוסיף"), of("תוסיף"))
    }

    @Test
    fun `it says where the words that left the name stand`() {
        val line = "מחר פגישה עם דני בשתיים וחצי"
        val words = SaidWhen.of(line, now).words.map { line.substring(it) }
        assertEquals(listOf("מחר", "בשתיים", "וחצי"), words)
        assertEquals(emptyList<IntRange>(), SaidWhen.of("שבת חתן", now).words)
        assertNull(SaidWhen.of("פגישה עם דני", now).date)
    }
}
