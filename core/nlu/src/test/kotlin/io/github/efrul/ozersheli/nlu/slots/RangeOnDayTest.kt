package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.Fixtures
import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.RuleRecognizer
import io.github.efrul.ozersheli.nlu.SaidCalendar
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.TimePreference
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Two hours and their day, and the two days of a range, each a value of its own (docs/nlu/stage1-rules.md §4). */
class RangeOnDayTest {
    private val now = LocalDateTime.of(2026, 12, 28, 15, 0) // Monday
    private val day = SlotSpec(SlotType.DATETIME, required = true, prefer = TimePreference.DAYTIME, asSaid = true)
    private val hour = SlotSpec(SlotType.TIME, required = true, prefer = TimePreference.DAYTIME)
    private val title = SlotSpec(SlotType.TEXT, required = true)
    private val recognizer = RuleRecognizer(
        listOf(
            IntentSpec(
                "calendar.add.between",
                sentences = listOf(
                    "(תקבע|תקבעי|תקבעו) {title} [{day}] (מ{from!} עד|בין {from!} ל) {to!}",
                    "(תקבע|תקבעי|תקבעו) {title} מ{from!} עד {to!} {day!}",
                ),
                slots = mapOf("title" to title, "day" to day, "from" to hour, "to" to hour),
            ),
            IntentSpec(
                "calendar.add.days",
                sentences = listOf(
                    "(תרשום|תרשמי|תרשמו) {title} מ{when!} עד {until!}",
                    "(תרשום|תרשמי|תרשמו) {title} [ב]{when!} ו[ב]{until!}",
                ),
                slots = mapOf(
                    "title" to title,
                    "when" to day.copy(required = false),
                    "until" to SlotSpec(SlotType.DATE),
                ),
            ),
            IntentSpec(
                "calendar.add.weekly",
                sentences = listOf("(תרשום|תרשמי|תרשמו) {title} {days}"),
                slots = mapOf("title" to title, "days" to SlotSpec(SlotType.WEEKDAYS, required = true)),
            ),
        ),
        Fixtures.global,
    )

    private fun reading(request: String): Interpretation =
        recognizer.recognize(request, RecognitionContext(now = now)).first()

    /** "title | day | from-to" of [request], and what is missing. */
    private fun hours(request: String): String {
        val reading = reading(request)
        val day = reading.params["day"] as SlotValue.DateTime
        assertTrue(day.dayOnly && reading.missing.isEmpty(), request)
        val (from, to) = listOf("from", "to").map { (reading.params[it] as SlotValue.Time).time }
        return "${(reading.params["title"] as SlotValue.Text).value} | ${day.dateTime.toLocalDate()} | $from-$to"
    }

    /** "title | first day | last day" of [request]. */
    private fun days(request: String): String {
        val reading = reading(request)
        assertEquals("calendar.add.days", reading.toolId, request)
        val day = (reading.params["when"] as SlotValue.DateTime).dateTime.toLocalDate()
        val until = (reading.params["until"] as SlotValue.Date).date
        return "${(reading.params["title"] as SlotValue.Text).value} | $day | $until"
    }

    @Test
    fun `a range of hours is on the day that is said`() {
        assertEquals("פגישה עם דני | 2026-12-29 | 10:00-11:00", hours("תקבעו פגישה עם דני מחר מעשר עד אחת עשרה"))
        assertEquals("ישיבה | 2026-12-29 | 10:00-11:00", hours("תקבע ישיבה מחר בין עשר לאחת עשרה"))
        assertEquals("ישיבה | 2026-12-29 | 10:00-13:00", hours("תקבעי ישיבה מעשר עד אחת מחר"))
        val hebrew = reading("תקבעו שיעור בכ״ו בטבת משמונה עד תשע").params["day"] as SlotValue.DateTime
        assertEquals(SaidCalendar.HEBREW, hebrew.calendar)
    }

    @Test
    fun `the hours are of the part of the day, and of today the ones to come`() {
        assertEquals("מסיבה | 2026-12-29 | 20:00-22:00", hours("תקבעו מסיבה מחר בערב משמונה עד עשר"))
        assertEquals("ארוחת ערב | 2026-12-29 | 19:00-21:00", hours("תקבעו ארוחת ערב מחר משבע עד תשע"))
        assertEquals("משמרת | 2026-12-28 | 23:00-03:00", hours("תקבעו משמרת הלילה מאחת עשרה עד שלוש"))
        assertEquals("משמרת | 2026-12-29 | 01:00-03:00", hours("תקבעו משמרת הלילה מאחת עד שלוש"))
        assertEquals("ישיבה | 2026-12-28 | 20:00-21:00", hours("תקבעו ישיבה היום משמונה עד תשע"))
        assertEquals("ישיבה | 2026-12-28 | 09:00-10:00", hours("תקבעו ישיבה היום מתשע בבוקר עד עשר"))
    }

    @Test
    fun `a weekday that is today is of next week when its hour has passed`() {
        assertEquals("פגישה | 2026-12-28 | 16:00-17:00", hours("תקבעו פגישה ביום שני מארבע עד חמש"))
        assertEquals("פגישה | 2027-01-04 | 10:00-11:00", hours("תקבעו פגישה ביום שני מעשר עד אחת עשרה"))
    }

    @Test
    fun `without a day it is the next such hour, and the end of an hour is no day`() {
        assertEquals("פגישה | 2026-12-29 | 10:00-11:00", hours("תקבעו פגישה מעשר עד אחת עשרה"))
        assertEquals("פגישה | 2026-12-28 | 16:00-17:00", hours("תקבעו פגישה מארבע עד חמש"))
        assertEquals("פגישה עם דני | 2026-12-30 | 10:00-11:00", hours("תקבעו פגישה מחרתיים עם דני מעשר עד אחת עשרה"))
    }

    @Test
    fun `a range of days ends after its start`() {
        assertEquals("חופשה | 2027-01-03 | 2027-01-07", days("תרשמו חופשה מיום ראשון עד יום חמישי"))
        assertEquals("חופשה | 2026-12-29 | 2026-12-31", days("תרשום חופשה ממחר עד יום חמישי"))
        // Two by its hour is not Monday.
        assertEquals("אימון | 2026-12-28 | 2026-12-30", days("תרשמי אימון בשני וברביעי"))
    }

    @Test
    fun `the word that days come after is no end of a name`() {
        val reading = reading("תרשמו אימון בימי שני ורביעי")
        assertEquals("calendar.add.weekly", reading.toolId)
        assertEquals("אימון", (reading.params["title"] as SlotValue.Text).value)
    }

    @Test
    fun `a day is no hour`() {
        val at = LocalDateTime.of(2026, 12, 28, 15, 0)
        fun day(text: String) = HebrewDateTimes.dayWords(SlotWords.words(text), at)
        assertEquals(LocalDate.of(2026, 12, 29), day("מחר")?.at?.toLocalDate())
        assertEquals(19, day("מחר בערב")?.at?.hour)
        assertEquals(LocalDate.of(2027, 1, 4), day("ביום שני הבא")?.at?.toLocalDate())
        for (text in listOf("עשר", "בעשר", "מחר בעשר", "אחת עשרה")) assertEquals(null, day(text), text)
    }

    @Test
    fun `days as they were said are not those that repeat`() {
        val days = SlotSpec(SlotType.WEEKDAYS, required = true)
        val once = RuleRecognizer(
            listOf(
                IntentSpec(
                    "calendar.add.each",
                    sentences = listOf("(תרשום|תרשמי|תרשמו) {title} {days}"),
                    slots = mapOf("title" to title, "days" to days.copy(asSaid = true)),
                ),
            ),
            Fixtures.global,
        )
        fun read(request: String) =
            once.recognize(request, RecognitionContext(now = now)).firstOrNull()?.params?.get("days") != null
        for (said in listOf("כנס בחמישי ושישי", "אימון ביום שני ורביעי", "אימון שני ורביעי")) {
            assertTrue(read("תרשמי $said"), said)
        }
        for (said in listOf("אימון בימי שני ורביעי", "אימון כל יום שני ורביעי", "ניקיון בסופי שבוע")) {
            assertTrue(!read("תרשמי $said"), said)
        }
    }
}
