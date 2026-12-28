package io.github.efrul.ozersheli.nlu.slots

import com.kosherjava.zmanim.hebrewcalendar.JewishDate
import io.github.efrul.ozersheli.nlu.Fixtures
import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.match.HebrewFuzzy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** Wednesday 2026-12-16, 14:00. */
private val NOW: LocalDateTime = LocalDateTime.of(2026, 12, 16, 14, 0)

class HebrewNumbersTest {
    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "אחת|1", "שתיים|2", "שניים|2", "שלוש|3", "שלושה|3", "עשר|10", "אחת עשרה|11", "חמישה עשר|15",
            "עשרים|20", "עשרים ואחת|21", "שלושים וחמש|35", "מאה|100", "מאתיים|200", "שלוש מאות|300",
            "שלוש מאות ועשרים|320", "אלף|1000", "אלפיים|2000", "שלושת אלפים|3000", "מיליון|1000000",
            "שלוש וחצי|3.5", "חצי|0.5", "רבע|0.25", "15|15", "3.5|3.5", "1,000|1000", "אפס|0",
        ],
    )
    fun `parses numbers`(text: String, value: Double) {
        assertEquals(value, HebrewNumbers.parse(text)!!, 1e-9)
    }

    @ParameterizedTest(name = "{0} = {1}%")
    @CsvSource(
        delimiter = '|',
        value = [
            "20 אחוז|20", "עשרים אחוזים|20", "15%|15", "חמישים אחוז|50", "מקסימום|100", "מקסימלית|100", "מינימום|0",
            "חצי|50",
        ],
    )
    fun `parses percents`(text: String, value: Double) {
        assertEquals(value, HebrewNumbers.parsePercent(text)!!, 1e-9)
    }

    @Test
    fun `percent words are not numbers`() {
        for (t in listOf("מקסימום", "מלא")) assertNull(HebrewNumbers.parse(t), t)
        assertEquals(0.5, HebrewNumbers.parse("חצי")!!, 1e-9)
    }

    @Test
    fun `reads a number in Hebrew letters only with its marks`() {
        assertEquals(23, HebrewNumbers.gematria("כ״ג"))
        assertEquals(15, HebrewNumbers.gematria("ט״ו"))
        assertEquals(3, HebrewNumbers.gematria("ג׳"))
        assertEquals(30, HebrewNumbers.gematria("ל׳"))
        assertEquals(3, HebrewNumbers.gematria("לג׳"), "a proclitic before one letter")
        assertNull(HebrewNumbers.gematria("כג"), "without the marks the letters are a word")
        assertNull(HebrewNumbers.gematria("סופ״ש"), "letters that are no number")
        assertNull(HebrewNumbers.gematria("ג׳ו"))
        assertNull(HebrewNumbers.parse("כ״ג"), "only an integer slot reads letters")
    }

    @Test
    fun `reads a number below zero only where it may be one`() {
        assertEquals(-40.0, HebrewNumbers.parseSignedWords(listOf("מינוס", "ארבעים")))
        assertEquals(40.0, HebrewNumbers.parseSignedWords(listOf("ארבעים")))
        assertNull(HebrewNumbers.parseSignedWords(listOf("מינוס")))
        assertNull(HebrewNumbers.parse("מינוס ארבעים"))
    }

    @Test
    fun `rejects what is not a number`() {
        for (t in listOf("שלום", "עשרים שלום", "", "אחת אחת")) assertNull(HebrewNumbers.parse(t), t)
    }

    @Test
    fun `reads digits, and nothing that only looks like them`() {
        assertEquals(7.0, HebrewNumbers.parseWords(listOf("007")))
        assertEquals(12.25, HebrewNumbers.parseWords(listOf("12.25")))
        assertEquals(12.0, HebrewNumbers.parsePrefix(listOf("ו12"), 0, andFirst = true)?.value)
        for (word in listOf("3.", ".5", "1.2.3", "3a", "-4", ".", "٣")) {
            assertNull(HebrewNumbers.parseWords(listOf(word)), word)
        }
    }

    @Test
    fun `reads ordinals only when asked for one`() {
        val ordinals = mapOf("ראשון" to 1, "בשלישי" to 3, "הששי" to 6, "לשביעי" to 7, "העשירי" to 10, "מהראשון" to 1)
        for ((word, position) in ordinals) assertEquals(position, HebrewNumbers.ordinal(word), word)
        for (word in listOf("עשר", "אחד", "ראש", "שבת")) assertNull(HebrewNumbers.ordinal(word), word)
        assertNull(HebrewNumbers.parse("עשירי"), "an ordinal is no number")
    }
}

class HebrewDurationsTest {
    @ParameterizedTest(name = "{0} = {1}s")
    @CsvSource(
        delimiter = '|',
        value = [
            "דקה|60", "שתי דקות|120", "עשר דקות|600", "10 דקות|600", "רבע שעה|900", "חצי שעה|1800", "שעה|3600",
            "שעתיים|7200", "שעה וחצי|5400", "שעה ועשר דקות|4200", "חצי דקה|30", "שלושים שניות|30", "דקה וחצי|90",
            "שלוש דקות וחצי|210", "יומיים|172800", "שבוע|604800",
            "ישר דקות|600",
            "לישר דקות|600",
        ],
    )
    fun `parses durations`(text: String, seconds: Long) {
        assertEquals(seconds, HebrewDurations.parse(text))
    }

    @Test
    fun `rejects bare numbers and other words`() {
        for (t in listOf("עשר", "שלום", "")) assertNull(HebrewDurations.parse(t), t)
    }

    @ParameterizedTest(name = "{0} = {1}s")
    @CsvSource(delimiter = '|', value = ["20|1200", "לעשרים|1200", "ל-45|2700", "עשרים וחמש|1500", "180|10800"])
    fun `a number alone is that many minutes`(text: String, seconds: Long) {
        assertEquals(seconds, HebrewDurations.minutesAlone(SlotWords.words(text)))
    }

    @Test
    fun `a year, a part and other words are no number of minutes`() {
        for (t in listOf("2026", "181", "0", "3.5", "חצי", "שלום", "עשר דקות", "20 ביצים", "")) {
            assertNull(HebrewDurations.minutesAlone(SlotWords.words(t)), t)
        }
    }

    @Test
    fun `units said alone are one length only when they are joined`() {
        assertEquals(90_000L, HebrewDurations.parse("יום ושעה"))
        assertEquals(4_800L, HebrewDurations.parse("שעה עשרים"))
        // "כל יום | שעה לפני הנץ", "כל יום | עשרים דקות לפני השקיעה".
        for (t in listOf("יום שעה", "יום שעתיים", "יום עשרים דקות", "שעה דקה")) assertNull(HebrewDurations.parse(t), t)
        // An hour or two.
        assertEquals(3_600L, HebrewDurations.parse("שעה שעתיים"))
        assertEquals(172_800L, HebrewDurations.parse("יומיים"))
    }

    @Test
    fun `a slot for a length of time prefers a number with its unit`() {
        val parsers = SlotParsers(Fixtures.global, HebrewFuzzy())
        fun parse(text: String) =
            parsers.parse(SlotSpec(SlotType.DURATION), text.split(' '), text, NOW)!!.let { it.value to it.penalty }
        val (alone, costly) = parse("20")
        val (whole, free) = parse("20 דקות")
        assertEquals(1200L, (alone as SlotValue.Duration).seconds)
        assertEquals(1200L, (whole as SlotValue.Duration).seconds)
        assertTrue(costly > free)
    }
}

class HebrewTimesTest {
    @ParameterizedTest(name = "{0} ({1}) → {2}")
    @CsvSource(
        delimiter = '|',
        value = [
            "בשמונה|FUTURE|20:00", // 14:00 now: the next eight o'clock is tonight
            "שמונה בבוקר|FUTURE|08:00",
            "שמונה וחצי|FUTURE|20:30",
            "רבע לשמונה|FUTURE|19:45",
            "עשרים לתשע|FUTURE|20:40",
            "שלוש ועשרים|FUTURE|15:20",
            "7:30|FUTURE|19:30", // an hour without a leading zero can be either
            "07:30|FUTURE|07:30",
            "19:30|FUTURE|19:30",
            "בשבע בערב|FUTURE|19:00",
            "בשש|MORNING|06:00",
            "בשש בערב|MORNING|18:00",
            "בשלוש|DAYTIME|15:00",
            "בתשע|DAYTIME|09:00",
            "בצהריים|FUTURE|12:00",
            "שתיים בלילה|FUTURE|02:00",
            "חמש ורבע|MORNING|05:15",
            "בערב|DAYTIME|19:00",
            "בוקר|DAYTIME|08:00",
            "לילה|DAYTIME|22:00",
            // A distance from an hour. Alone, "לפני" is half an hour before it, and "אחרי" is when it comes.
            "עשרים דקות לפני חצות|FUTURE|23:40",
            "רבע שעה אחרי חצות|FUTURE|00:15",
            "עשר דקות לפני שמונה|FUTURE|19:50",
            "חצי שעה לפני שבע|MORNING|06:30",
            "רבע שעה אחרי שמונה בבוקר|FUTURE|08:15",
            "שעה לפני 19:30|FUTURE|18:30",
            "עשר דקות לפני אחת|DAYTIME|12:50",
            "קצת לפני רבע לשמונה|FUTURE|19:35",
            "לפני שמונה|FUTURE|19:30",
            "אחרי שמונה|FUTURE|20:00",
            "שלוש אחרי הצהריים|FUTURE|15:00",
            "לילה בחצות|FUTURE|00:00", // of "כל לילה בחצות"
        ],
    )
    fun `parses and places times`(text: String, prefer: TimePreference, expected: String) {
        assertEquals(expected, HebrewTimes.parse(text, NOW, prefer).toString())
    }

    @Test
    fun `rejects non-times`() {
        for (t in listOf("שלום", "25:00", "מחר")) assertNull(HebrewTimes.parse(t, NOW), t)
        for (prefer in listOf(TimePreference.MORNING, TimePreference.FUTURE)) {
            assertNull(HebrewTimes.parse("בבוקר", NOW, prefer), "a part of day alone is not a time for $prefer")
        }
        assertNull(HebrewTimes.parse("ערב טוב", NOW, TimePreference.DAYTIME))
        assertNull(HebrewTimes.parse("עשר דקות", NOW), "a duration, as in כל עשר דקות")
        assertEquals("08:20", HebrewTimes.parse("שמונה ועשרים דקות", NOW, TimePreference.MORNING).toString())
    }

    @Test
    fun `fewer than five minutes past an hour are said with their unit`() {
        assertEquals("07:03", HebrewTimes.parse("שבע ושלוש דקות", NOW, TimePreference.MORNING).toString())
        assertEquals("07:05", HebrewTimes.parse("שבע וחמש", NOW, TimePreference.MORNING).toString())
        // The digits of a longer number, one at a time ("קו 1 2 ו-2"), or two things ("מנות אחת ושתיים").
        for (digits in listOf("2 ו-2", "אחת ושתיים", "שבע ושלוש")) assertNull(HebrewTimes.parse(digits, NOW), digits)
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "בעוד עשרים דקות|14:20",
            "עוד שעה|15:00",
            "לעוד רבע שעה|14:15",
            "תוך חצי שעה|14:30",
            "בעוד שעה וחצי|15:30",
            "עוד דקה וחצי|14:02", // rounded up to the minute
        ],
    )
    fun `reads a time from now`(text: String, expected: String) {
        for (prefer in TimePreference.entries) {
            assertEquals(expected, HebrewTimes.parse(text, NOW, prefer).toString(), "$text ($prefer)")
        }
    }

    @Test
    fun `a time from now is shorter than a day`() {
        assertNull(HebrewTimes.parse("בעוד יומיים", NOW, TimePreference.MORNING), "a date")
        assertNull(HebrewTimes.parse("בעוד", NOW, TimePreference.MORNING))
        assertNull(HebrewTimes.parse("עוד שמונה", NOW, TimePreference.MORNING), "a number, not a duration")
    }

    @ParameterizedTest(name = "{1} at {0} → {2}")
    @CsvSource(
        delimiter = '|',
        value = [
            "20:30|לתשע|21:00", // the evening reading comes in half an hour
            "13:10|שתיים|14:00",
            "12:17|אחת וחצי|13:30",
            "20:16|שמונה חמישים וחמש|20:55",
            "15:00|בשבע|07:00", // 19:00 is four hours away: still the morning
            "22:00|שבע וחצי|07:30", // 19:30 has passed
            "18:00|6:10|06:10", // an hour people wake up at stays in the morning
            "18:00|שש וחצי|06:30",
            "17:00|רבע לשמונה|07:45",
            "18:00|בעשר|10:00",
            "05:00|בשש|06:00",
            "22:00|בשתים עשרה|00:00", // midnight, two hours away
            "10:00|בשתים עשרה|12:00",
            "20:00|בשמונה|08:00", // the evening reading is now, not soon
        ],
    )
    fun `an alarm takes the evening reading when it comes soon`(now: String, text: String, expected: String) {
        val at = NOW.toLocalDate().atTime(java.time.LocalTime.parse(now))
        assertEquals(expected, HebrewTimes.parse(text, at, TimePreference.MORNING).toString())
    }
}

class HebrewDatesTest {
    private val today: LocalDate = NOW.toLocalDate()

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "היום|2026-12-16", "מחר|2026-12-17", "מחרתיים|2026-12-18", "אתמול|2026-12-15",
            "ביום שלישי|2026-12-22", "שלישי הבא|2026-12-22", "ביום רביעי|2026-12-16", "רביעי הבא|2026-12-23",
            "ביום שישי|2026-12-18",
            "בשבת|2026-12-19", "ב-15 בינואר|2027-01-15", "15/1|2027-01-15", "1.5.2027|2027-05-01",
            "5 באוקטובר 1990|1990-10-05", "14 במאי שנת 1948|1948-05-14", "5.10.90|1990-10-05", "5.10.35|2035-10-05",
            "20 בדצמבר|2026-12-20", "בעוד שבוע|2026-12-23", "בעוד יומיים|2026-12-18",
            "ראש חודש|2027-01-09", "בראש חודש שבט|2027-01-09", "ביום האחרון של החודש|2026-12-31",
            "בסוף החודש|2026-12-31", "באמצע החודש|2027-01-15",
            "בסוף החודש העברי|2027-01-08", "היום האחרון של טבת|2027-01-08",
            "ביום האחרון של שבט|2027-02-07",
            "לפני שלושה ימים|2026-12-13", "לפני שבוע|2026-12-09", "לפני שנה|2025-12-16", "לפני 45 יום|2026-11-01",
            "בתחילת החודש|2027-01-01", "שנה מהיום|2027-12-16", "עשרה ימים מהיום|2026-12-26",
        ],
    )
    fun `parses dates`(text: String, expected: String) {
        assertEquals(expected, HebrewDates.parse(text, today).toString())
    }

    @Test
    fun `rejects non-dates`() {
        for (t in listOf(
            "שלום",
            "בשמונה",
            "ראש חודש ינואר",
            "היום האחרון",
            "סוף",
            "לפני יום שני",
            "לפני שעה",
        )) {
            assertNull(HebrewDates.parse(t, today), t)
        }
    }

    @Test
    fun `the eve of shabbat is friday`() {
        for (t in listOf("ערב שבת", "בערב שבת", "בערב שבת הקרוב", "ערב שבת הקרובה")) {
            assertEquals("2026-12-18", HebrewDates.parse(t, today).toString(), t)
        }
        for (t in listOf("ערב חג", "בערב פסח")) assertNull(HebrewDates.parse(t, today), t)
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "ב-20 לחודש|2026-12-20", "ב-10 לחודש|2027-01-10", "בראשון לחודש|2027-01-01", "בעשירי לחודש|2027-01-10",
            "הראשון לחודש|2027-01-01", "עד העשירי לחודש|2027-01-10", "בשלישי בחודש|2027-01-03",
            "בעשרים לחודש|2026-12-20", "הראשון בינואר|2027-01-01", "בשביעי באוקטובר|2027-10-07",
            "האחד עשר בינואר|2027-01-11",
        ],
    )
    fun `reads a day of the month said as a number or an ordinal`(text: String, expected: String) {
        assertEquals(expected, HebrewDates.parse(text, today).toString())
    }

    @Test
    fun `the next one of a day that is tomorrow is a week later`() {
        // Today is a Wednesday, and tomorrow is said by its name.
        assertEquals("2026-12-17", HebrewDates.parse("ביום חמישי", today).toString())
        assertEquals("2026-12-17", HebrewDates.parse("חמישי הקרוב", today).toString())
        assertEquals("2026-12-24", HebrewDates.parse("ביום חמישי הבא", today).toString())
        assertEquals("2026-12-18", HebrewDates.parse("שישי הבא", today).toString())
    }

    @Test
    fun `an ordinal without the month is still a weekday`() {
        assertEquals("2026-12-20", HebrewDates.parse("בראשון", today).toString())
        assertEquals("2026-12-20", HebrewDates.parse("ראשון הבא", today).toString())
        assertNull(HebrewDates.parse("עשירי", today), "an ordinal past שישי is no weekday")
    }
}

class SaidDateTimeTest {
    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "מחר|2026-12-17T09:00 day",
            "ביום שלישי|2026-12-22T09:00 day",
            "בעוד שבוע|2026-12-23T14:00 day",
            "י״ז בתמוז|2027-07-22T09:00 day HEBREW",
            "כו טבת בשמונה בערב|2027-01-05T20:00 HEBREW",
            "ב-5 בינואר|2027-01-05T09:00 day GREGORIAN",
            "ב-5 בינואר בשלוש|2027-01-05T15:00 GREGORIAN",
            // The eve of Shabbat is a day. After an hour, "בערב" is the hour's.
            "בערב שבת|2026-12-18T09:00 day",
            "ערב שבת בשתיים|2026-12-18T14:00",
            "בשמונה בערב שבת|2026-12-19T20:00",
            // A part of a day is a time, and so is a while from now.
            "הערב|2026-12-16T19:00",
            "בעוד שעתיים|2026-12-16T16:00",
            "מחר בשמונה|2026-12-17T08:00",
        ],
    )
    fun `a date and time says how it was said`(text: String, expected: String) {
        val said = HebrewDateTimes.parseSaid(text, NOW)!!
        val text = listOfNotNull(said.at.toString(), "day".takeIf { said.dayOnly }, said.calendar?.name)
        assertEquals(expected, text.joinToString(" "))
        // Without `as_said` the value is only the date and time, as in every pack that does not ask for more.
        assertEquals(SlotValue.DateTime(said.at, "x"), said.value("x", asSaid = false))
        assertEquals(SlotValue.DateTime(said.at, "x", said.dayOnly, said.calendar), said.value("x", asSaid = true))
    }
}

class HebrewDateTimesTest {
    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "מחר בשמונה|2026-12-17T08:00",
            "מחר בשמונה בערב|2026-12-17T20:00",
            "בשמונה|2026-12-16T20:00",
            "בעוד שעתיים|2026-12-16T16:00",
            "בעוד חצי שעה|2026-12-16T14:30",
            "הערב|2026-12-16T19:00",
            "ביום שישי בצהריים|2026-12-18T12:00",
            "ביום שישי בעשר|2026-12-18T10:00",
            "מחר|2026-12-17T09:00",
            "מחר רבע שעה לפני שלוש|2026-12-17T14:45",
            "עשרים דקות לפני חצות|2026-12-16T23:40",
            "אחרי שלוש שעות|2026-12-16T17:00",
            "מחרתיים בשמונה|2026-12-18T08:00",
            "ב-15 בינואר בשבע וחצי|2027-01-15T07:30",
            "בראשון לחודש בתשע|2027-01-01T09:00",
            "בעשירי לחודש בשמונה|2027-01-10T08:00",
            // The week first, and then its day.
            "בשבוע הבא ביום שלישי בעשר|2026-12-22T10:00",
            "שבוע הבא ביום ראשון בשמונה בבוקר|2026-12-20T08:00",
            // The evening after Shabbat, at an hour.
            "במוצאי שבת בתשע|2026-12-19T21:00",
            "במוצ״ש בשמונה וחצי|2026-12-19T20:30",
            "בתשע במוצאי שבת|2026-12-19T21:00",
            // Half a year is six months, and ten days and a half keep the hour.
            "בעוד חצי שנה|2027-06-16T14:00",
            "בעוד שבוע וחצי|2026-12-26T14:00",
            // The midnight to come.
            "היום בחצות|2026-12-17T00:00",
            "הערב בחצות|2026-12-17T00:00",
            "בסוף היום|2026-12-16T19:00",
            // A day of a month with a dot, and no hour and minutes.
            "ב-7.3 בשמונה בערב|2027-03-07T20:00",
            "ב-10.12|2027-12-10T09:00",
            "ב-30 בחודש הבא בעשר|2027-01-30T10:00",
            "ב-29 בפברואר בעשר|2028-02-29T10:00",
            // The part of the day after the day is the hour's.
            "בעשר מחר בבוקר|2026-12-17T10:00",
            "בשמונה מחר בערב|2026-12-17T20:00",
            "בליל שבת בעשר|2026-12-18T22:00",
        ],
    )
    fun `parses date and time together`(text: String, expected: String) {
        assertEquals(expected, HebrewDateTimes.parse(text, NOW).toString())
    }

    @Test
    fun `an hour of today that passed is the one of the evening`() {
        // Said at 19:13, and the calendar's hours are of the day: "מחר בעשר" is 10:00.
        val evening = NOW.withHour(19).withMinute(13)
        for ((text, expected) in listOf(
            "היום בעשר" to "2026-12-16T22:00",
            "היום בשעה שמונה" to "2026-12-16T20:00",
            "בעשר היום" to "2026-12-16T22:00",
            "היום בשלוש" to "2026-12-16T15:00", // passed in both readings: as it was said
            "היום בעשר בבוקר" to "2026-12-16T10:00",
            "מחר בעשר" to "2026-12-17T10:00",
        )) {
            assertEquals(expected, HebrewDateTimes.parse(text, evening, TimePreference.DAYTIME).toString(), text)
        }
        val morning = NOW.withHour(8)
        assertEquals("2026-12-16T10:00", HebrewDateTimes.parse("היום בעשר", morning, TimePreference.DAYTIME).toString())
    }

    @Test
    fun `rejects non-datetimes`() {
        assertNull(HebrewDateTimes.parse("לקנות חלב", NOW))
        // Zmanim, and no midnight and no nine in the morning.
        for (text in listOf("בחצות היום", "במוצאי שבת")) assertNull(HebrewDateTimes.parse(text, NOW), text)
    }

    @Test
    fun `an evening that comes soon is an alarm's only today`() {
        val evening = NOW.withHour(20)
        assertEquals("2026-12-17T09:00", HebrewDateTimes.parse("מחר בתשע", evening, TimePreference.MORNING).toString())
        assertEquals("2026-12-16T21:00", HebrewDateTimes.parse("בתשע", evening, TimePreference.MORNING).toString())
    }
}

class HebrewWeekdaysTest {
    @Test
    fun `parses day sets`() {
        assertEquals(DayOfWeek.entries.toSet(), HebrewWeekdays.parse("כל יום"))
        assertEquals(HebrewWeekdays.parse("בימי חול"), HebrewWeekdays.parse("כל יום חול"))
        assertEquals(HebrewWeekdays.parse("בימי חול"), HebrewWeekdays.parse("כל ימי החול"))
        assertEquals(HebrewWeekdays.parse("כל יום"), HebrewWeekdays.parse("לכל ימות השבוע"))
        assertEquals(DayOfWeek.entries.toSet() - DayOfWeek.SATURDAY, HebrewWeekdays.parse("כל יום חוץ משבת"))
        assertEquals(HebrewWeekdays.parse("בימי חול"), HebrewWeekdays.parse("כל יום חוץ מיום שישי ושבת"))
        assertEquals(
            setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY),
            HebrewWeekdays.parse("בימי חול"),
        )
        assertEquals(setOf(DayOfWeek.SUNDAY, DayOfWeek.TUESDAY), HebrewWeekdays.parse("כל יום ראשון ושלישי"))
        assertEquals(setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY), HebrewWeekdays.parse("בסופי שבוע"))
        assertEquals(setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY), HebrewWeekdays.parse("כל סופ״ש"))
        assertEquals(setOf(DayOfWeek.SUNDAY), HebrewWeekdays.parse("כל ראשון"))
        assertEquals(setOf(DayOfWeek.SATURDAY), HebrewWeekdays.parse("בשבתות"))
        assertEquals(setOf(DayOfWeek.THURSDAY), HebrewWeekdays.parse("כל שבוע ביום חמישי"))
        assertEquals(DayOfWeek.entries.toSet(), HebrewWeekdays.parse("כל"), "כל ערב בתשע: כל + ערב בתשע")
        assertEquals(
            setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY),
            HebrewWeekdays.parse("מראשון עד שלישי"),
        )
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), HebrewWeekdays.parse("ב׳ וד׳"))
        assertNull(HebrewWeekdays.parse("שלום"))
    }

    @Test
    fun `shabbat eve is friday`() {
        assertEquals(setOf(DayOfWeek.FRIDAY), HebrewWeekdays.parse("בכל ערב שבת"))
        assertEquals(setOf(DayOfWeek.FRIDAY), HebrewWeekdays.parse("בערבי שבת"))
        assertEquals(setOf(DayOfWeek.THURSDAY, DayOfWeek.FRIDAY), HebrewWeekdays.parse("כל חמישי וערב שבת"))
        // One evening is a date; "ערב" without "שבת" is a part of the day, left to the time.
        assertNull(HebrewWeekdays.parse("בערב שבת"))
        assertNull(HebrewWeekdays.parse("כל ערב"))
        // Its night is not a day: "בכל מוצאי שבת בשמונה" would read as eight in the morning.
        assertNull(HebrewWeekdays.parse("כל מוצאי שבת"))
    }

    @Test
    fun `one day without a word that repeats it is a date, not a set`() {
        assertNull(HebrewWeekdays.parse("ביום חמישי"))
        assertNull(HebrewWeekdays.parse("שלישי"))
        assertNull(HebrewWeekdays.parse("בסופ״ש"))
        assertNull(HebrewWeekdays.parse("באמצע השבוע"))
        assertNull(HebrewWeekdays.parse("כל שבוע"))
        assertEquals(setOf(DayOfWeek.SUNDAY, DayOfWeek.TUESDAY), HebrewWeekdays.parse("ביום ראשון ושלישי"))
    }

    @Test
    fun `an answer to which days can be one day`() {
        assertEquals(setOf(DayOfWeek.TUESDAY), HebrewWeekdays.parse("ביום שלישי", oneDay = true))
        assertEquals(setOf(DayOfWeek.FRIDAY), HebrewWeekdays.parse("שישי", oneDay = true))
        assertEquals(setOf(DayOfWeek.SATURDAY), HebrewWeekdays.parse("בשבת", oneDay = true))
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), HebrewWeekdays.parse("שני וחמישי", oneDay = true))
        assertEquals(DayOfWeek.entries.toSet(), HebrewWeekdays.parse("כל יום", oneDay = true))
        assertNull(HebrewWeekdays.parse("בשמונה", oneDay = true))
        assertNull(HebrewWeekdays.parse("כל שבוע", oneDay = true), "which day of the week is still open")
    }

    @Test
    fun `always on one day is every week`() {
        assertEquals(setOf(DayOfWeek.MONDAY), HebrewWeekdays.parse("ביום שני תמיד"))
        assertEquals(setOf(DayOfWeek.THURSDAY), HebrewWeekdays.parse("תמיד ביום חמישי"))
        assertNull(HebrewWeekdays.parse("תמיד"))
    }
}

class SimpleSlotsTest {
    @Test
    fun `parses on and off words`() {
        assertEquals(true, HebrewBooleans.parse("תדליק"))
        assertEquals(true, HebrewBooleans.parse("ותפעילי"))
        assertEquals(false, HebrewBooleans.parse("תכבי"))
        assertEquals(false, HebrewBooleans.parse("לא פעיל"))
        assertEquals(true, HebrewBooleans.parse("תבעיר", extraOn = setOf("תבעיר")))
        assertNull(HebrewBooleans.parse("אולי"))
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "054-1234567|0541234567", "0541234567|0541234567", "+972541234567|+972541234567", "03-1234567|031234567",
            "*2700|*2700", "כוכבית 2700|*2700", "כוכבית שתיים שבע אפס אפס|*2700", "101|101", "1-800-222-333|1800222333",
            "אפס חמש ארבע שש שבע שמונה תשע אפס אחת שתיים|0546789012", "מאה ואחת|101",
            "1201|1201", "1221|1221",
        ],
    )
    fun `parses phone numbers`(text: String, expected: String) {
        assertEquals(expected, PhoneNumbers.parse(text))
    }

    @Test
    fun `reads a number said one digit at a time`() {
        assertEquals("2468", PhoneNumbers.digitByDigit(listOf("2", "4", "6", "8")))
        assertEquals("3301", PhoneNumbers.digitByDigit(listOf("שלוש", "שלוש", "אפס", "ואחת")))
        assertNull(PhoneNumbers.digitByDigit(listOf("4", "6")), "two digits can be a number said whole")
        assertNull(PhoneNumbers.digitByDigit(listOf("שלושים", "ושלוש", "אחת")))
        assertNull(PhoneNumbers.digitByDigit(listOf("12", "3", "4")), "one word, one digit")
    }

    @Test
    fun `rejects what is not a phone number`() {
        for (t in listOf("12", "2026", "1986", "שלום", "054", "05412345678901", "שש")) {
            assertNull(PhoneNumbers.parse(t), t)
        }
    }

    @Test
    fun `parses urls`() {
        assertEquals("www.ynet.co.il", Urls.parse("www.ynet.co.il"))
        assertEquals("https://example.com/a", Urls.parse("https://example.com/a"))
        assertNull(Urls.parse("שלום עולם"))
    }
}

class EnumMatcherTest {
    private val matcher = EnumMatcher(
        listOf(
            ListEntry("wifi", listOf("וויפי", "ווי פיי", "אינטרנט אלחוטי")),
            ListEntry("bluetooth", listOf("בלוטות׳", "בלוטוס")),
            ListEntry("location", listOf("מיקום", "ג׳י פי אס")),
        ),
        HebrewFuzzy(mapOf("טת" to 0.3, "ו" to 0.25)),
    )

    @Test
    fun `matches synonyms, articles, joined words and typos`() {
        assertEquals("wifi", matcher.match(listOf("וויפי"))?.id)
        assertEquals("wifi", matcher.match(listOf("הוויפי"))?.id)
        assertEquals("wifi", matcher.match(listOf("ווי", "פיי"))?.id)
        assertEquals("wifi", matcher.match(listOf("וויי", "פיי"))?.id)
        assertEquals("wifi", matcher.match(listOf("האינטרנט", "האלחוטי"))?.id)
        assertEquals("bluetooth", matcher.match(listOf("בלוטוט"))?.id)
        assertEquals("location", matcher.match(listOf("location"))?.id)
        val exact = matcher.match(listOf("מיקום"))
        assertNotNull(exact)
        assertEquals(0.0, exact!!.penalty)
        assertTrue(matcher.match(listOf("בלוטוט"))!!.penalty > 0.0)
        assertNull(matcher.match(listOf("פנס")))
        assertTrue("מיקומ" in matcher.vocabulary)
    }

    @Test
    fun `phrases of as many words are compared word by word`() {
        val home = EnumMatcher(listOf(ListEntry("home", listOf("הביתה", "לבית שלי"))), HebrewFuzzy())
        assertEquals("home", home.match(listOf("לבית", "שלי"))?.id)
        assertEquals("home", home.match(listOf("לביתשלי"))?.id)
        // Two towns. As one string of eight letters each would be two letters away.
        assertNull(home.match(listOf("לבית", "שמש")))
        assertNull(home.match(listOf("לבית", "שאן")))
    }

    @Test
    fun `a phrase with other spaces has the same letters`() {
        val up = EnumMatcher(listOf(ListEntry("up", listOf("תעלי", "בקול רם"))), HebrewFuzzy(mapOf("ו" to 0.25)))
        assertEquals("up", up.match(listOf("בקולרם"))?.id)
        assertEquals("up", up.match(listOf("תע", "לי"))?.id)
        // "give me" is one letter away from "turn up" when the space is left out.
        assertNull(up.match(listOf("תן", "לי")))
    }

    @Test
    fun `a name that has a one-letter word is no single word`() {
        val books = EnumMatcher(listOf(ListEntry("derech", listOf("דרך השם", "דרך ה׳"))), HebrewFuzzy())
        assertEquals("derech", books.match(listOf("דרך", "ה׳"))?.id)
        assertEquals("derech", books.match(listOf("דרך", "השם"))?.id)
        for (word in listOf("דרכי", "דרכים", "הדרכה")) assertNull(books.match(listOf(word)), word)
    }
}

class HebrewExpressionsTest {
    private val fuzzy = HebrewFuzzy()

    private fun parse(text: String) = HebrewExpressions.parse(text, fuzzy)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            "15 כפול 4", "שלושה ועוד שמונה", "1250 חלקי 5", "שורש של 144", "שורש 144", "השורש הריבועי של 81",
            "7 בריבוע", "2 בחזקת 10", "שלוש וחצי כפול 2", "מאה לחלק לשמונה", "100 לחלק ל-8", "מינוס 5 ועוד 3",
            "15*4", "10-4", "10 - 4", "(3+4)*2", "8 ÷ 2", "√81", "3x4", "עשר פעמים שלוש", "20 מחולק ב-4",
        ],
    )
    fun `reads arithmetic as said`(text: String) {
        val match = parse(text)
        assertNotNull(match, text)
        assertEquals(text, match!!.text)
        assertEquals(0.0, match.penalty)
    }

    @Test
    fun `a percentage is of what it is added to or taken from`() {
        for (text in listOf("240 פחות 15 אחוז", "240 ועוד 18%", "100 פחות עשרה אחוזים ועוד 5")) {
            assertEquals(text, parse(text)?.text, text)
        }
        // These are of calc.percent, and "10 אחוז" is a number of its own.
        for (text in listOf("15 אחוז מ-240", "10 אחוז", "8 כפול 10 אחוז")) assertNull(parse(text), text)
    }

    @Test
    fun `writes a misheard operator as it should be, with a penalty`() {
        val match = parse("עשרים וחמש קפול שתיים")!!
        assertEquals("עשרים וחמש כפול שתיים", match.text)
        assertTrue(match.penalty > 0.0)
    }

    @Test
    fun `closes the parenthesis that a slot span leaves out`() {
        assertEquals("(3+4)*2", parse("3+4)*2")?.text)
        assertEquals("2*(3+4)", parse("2*(3+4")?.text)
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            "עולה", "100 דולר בשקלים", "15", "שלוש", "15 כפול", "כפול 4", "שלוש ארבע", "15 אחוז מ-240", "ועוד 5",
            "שורש", "תחשב 5 ועוד 3",
        ],
    )
    fun `rejects what is not arithmetic`(text: String) {
        assertNull(parse(text), text)
    }

    @Test
    fun `operator words are known to the lattice`() {
        assertTrue(SlotWords.key("כפול") in HebrewExpressions.vocabulary)
        assertTrue(SlotWords.key("בחזקת") in HebrewExpressions.vocabulary)
    }
}

/** U24: Hebrew dates and "a weekday in N weeks". Today is ו׳ בטבת תשפ״ז, a Wednesday. */
class HebrewCalendarDatesTest {
    private val today: LocalDate = NOW.toLocalDate()

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "כ״ו בטבת|2027-01-05", "כו בטבת|2027-01-05", "כו טבת|2027-01-05", "בכ״ו בטבת|2027-01-05",
            "בכו בטבת|2027-01-05", "ב-כ״ו בטבת|2027-01-05", "עד כו טבת|2027-01-05", "לכ״ו בטבת|2027-01-05",
            "ט״ו בשבט|2027-01-23", "טו בשבט|2027-01-23", "ט\"ו בשבט|2027-01-23", "26 בטבת|2027-01-05",
            "עשרים ושישה בטבת|2027-01-05", "הראשון בניסן|2027-04-08", "א׳ בניסן|2027-04-08",
            "ו׳ בטבת|2026-12-16", "ה׳ בטבת|2028-01-04", "כ״ו בטבת תשפ״ז|2027-01-05", "כו טבת תשפז|2027-01-05",
            "כ״ו בטבת ה׳תשפ״ז|2027-01-05", "כ״ו בטבת בשנת תשפ״ח|2028-01-25", "י״ב בחודש ניסן|2027-04-19",
            "יג במר חשוון|2027-11-13", "ט׳ במנחם אב|2027-08-12", "יד באדר|2027-03-23", "יד באדר ב׳|2027-03-23",
            "יד באדר א׳|2027-02-21", "יד באדר א|2027-02-21", "יד באדר ראשון|2027-02-21", "ג תמוז|2027-07-08",
            "בכ בטבת|2026-12-30", "בא׳ בניסן|2027-04-08", "בג׳ בתמוז|2027-07-08", "יב' שבט|2027-01-20",
            "י ב בשבט|2027-01-20", "עד י ב בשבט|2027-01-20", "כ ה באדר|2027-04-03", "כו׳ בטבת|2027-01-05",
            "יח'שבט|2027-01-26", "בא אייר|2027-05-08",
            "כף טבת|2026-12-30", "בכף בטבת|2026-12-30", "יוד גימל בשבט|2027-01-21", "למד ניסן|2027-05-07",
            "כף הא באדר|2027-04-03",
        ],
    )
    fun `reads a Hebrew date`(text: String, expected: String) {
        assertEquals(expected, HebrewDates.parse(text, today).toString())
    }

    @Test
    fun `adar I and II are plain adar in a common year`() {
        // 5788 is a common year: Purim is יד באדר, 2028-03-12.
        val inCommonYear = LocalDate.of(2027, 12, 1)
        for (t in listOf("יד באדר", "יד באדר א׳", "יד באדר ב׳")) {
            assertEquals("2028-03-12", HebrewDates.parse(t, inCommonYear).toString(), t)
        }
    }

    @Test
    fun `a day the month lacks this year moves to the next year that has it`() {
        // Kislev has 29 days in some years: ל׳ בכסלו falls in the next year whose Kislev has 30.
        val date = HebrewDates.parse("ל׳ בכסלו", today)!!
        val jewish = JewishDate(date)
        assertEquals(30, jewish.jewishDayOfMonth)
        val short = (5788..5800).first { JewishDate(it, JewishDate.KISLEV, 1).daysInJewishMonth == 29 }
        assertTrue(jewish.jewishYear <= short)
        assertNull(HebrewDates.parse("ל׳ בכסלו ה׳ ${HebrewYears.letters(short)}", today))
    }

    @Test
    fun `letters without a month or a single unmarked letter are not a date`() {
        for (t in listOf("כו", "טו", "ב טבת", "ה בטבת", "יה בשבט", "לא בטבת", "ב״א בטבת")) {
            assertNull(HebrewDates.parse(t, today), t)
        }
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "יום חמישי עוד שבועיים|2026-12-31", "ביום חמישי בעוד שבועיים|2026-12-31", "חמישי עוד שבוע|2026-12-24",
            "בעוד שבועיים ביום חמישי|2026-12-31", "עוד שבוע ביום ראשון|2026-12-20",
            "ביום שני בעוד שלושה שבועות|2027-01-04", "יום ראשון עוד שבועיים|2026-12-27",
            "ביום שבת העשרים וחמש במרץ|2027-03-25", "יום שלישי כ״ו בטבת|2027-01-05", "ביום שלישי, 5 בינואר|2027-01-05",
        ],
    )
    fun `reads a weekday in some weeks`(text: String, expected: String) {
        assertEquals(expected, HebrewDates.parse(text, today).toString())
    }
}

/** Hebrew years in letters, for the tests: 5789 → "תשפט". */
private object HebrewYears {
    private val LETTERS = listOf(
        400 to 'ת', 300 to 'ש', 200 to 'ר', 100 to 'ק', 90 to 'צ', 80 to 'פ', 70 to 'ע', 60 to 'ס',
        50 to 'נ', 40 to 'מ', 30 to 'ל', 20 to 'כ', 10 to 'י', 9 to 'ט', 8 to 'ח', 7 to 'ז',
        6 to 'ו', 5 to 'ה', 4 to 'ד', 3 to 'ג', 2 to 'ב', 1 to 'א',
    )

    fun letters(year: Int): String {
        var n = year % 1000
        val out = StringBuilder()
        for ((v, c) in LETTERS) {
            while (n >= v) {
                out.append(c)
                n -= v
            }
        }
        return out.toString()
    }
}

/** U49: a time from now counts from now itself, seconds included, and never comes early. */
class RelativeTimeSecondsTest {
    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 21, 10, 15, 50)

    @Test
    fun `a date and time from now keeps the seconds`() {
        assertEquals(LocalDateTime.of(2026, 12, 21, 10, 16, 10), HebrewDateTimes.parse("בעוד עשרים שניות", now))
        assertEquals(LocalDateTime.of(2026, 12, 21, 10, 16, 10), HebrewDateTimes.parse("עוד עשרים שניות", now))
        assertEquals(LocalDateTime.of(2026, 12, 21, 10, 25, 50), HebrewDateTimes.parse("בעוד עשר דקות", now))
        // A part of a second rounds up.
        val later = now.plusNanos(300_000_000)
        assertEquals(LocalDateTime.of(2026, 12, 21, 10, 16, 11), HebrewDateTimes.parse("בעוד עשרים שניות", later))
        // Days keep the minute.
        assertEquals(LocalDateTime.of(2026, 12, 23, 10, 15), HebrewDateTimes.parse("בעוד יומיים", now))
    }

    @Test
    fun `a time of day from now rounds up to the next minute`() {
        assertEquals(java.time.LocalTime.of(10, 36), HebrewTimes.parse("בעוד עשרים דקות", now))
        assertEquals(java.time.LocalTime.of(10, 17), HebrewTimes.parse("בעוד דקה", now))
        // On the minute itself it is exact.
        assertEquals(java.time.LocalTime.of(10, 35), HebrewTimes.parse("בעוד עשרים דקות", now.withSecond(0)))
    }
}
