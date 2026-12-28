package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.Fixtures
import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.RuleRecognizer
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.Zmanim
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Times said by the sun and by holy days (docs/nlu/stage1-rules.md §4, "זמני היום"). */
class ZmanTimesTest {
    private val now = LocalDateTime.of(2026, 12, 16, 14, 0) // Wednesday

    /** The same hours every day; Shabbat comes on Friday and leaves on Saturday, and there is one fast. */
    private val zmanim = Zmanim { id, date, opinion ->
        val hour = when (id) {
            "alot" -> "05:12"
            "misheyakir" -> "05:40"
            "sunrise" -> "06:31"
            "sof_shma" -> if (opinion == "gra") "09:02" else "08:27"
            "sof_tefila" -> if (opinion == "gra") "09:53" else "09:30"
            "chatzot" -> "11:35"
            "mincha_gedola" -> "12:06"
            "mincha_ketana" -> "14:37"
            "plag" -> "15:38"
            "sunset" -> "16:38"
            "tzeit" -> "17:14"
            "tzeit_rt" -> "17:50"
            "chatzot_layla" -> "23:35"
            "candle_lighting" -> "15:58".takeIf { date.dayOfWeek == DayOfWeek.FRIDAY }
            "havdalah" -> "17:15".takeIf { date.dayOfWeek == DayOfWeek.SATURDAY }
            "fast_start" -> "05:14".takeIf { date == LocalDate.of(2026, 12, 20) }
            "fast_end" -> "17:06".takeIf { date == LocalDate.of(2026, 12, 20) }
            else -> null
        }
        hour?.let { date.atTime(it.take(2).toInt(), it.takeLast(2).toInt()) }
    }

    private fun parse(text: String, at: LocalDateTime = now) = ZmanTimes.parse(text, at, zmanim)?.toString()

    @Test
    fun `a zman is the next one, or the one of the day that is said`() {
        assertEquals("2026-12-16T16:38", parse("בשקיעה"))
        assertEquals("2026-12-17T06:31", parse("עם הזריחה"), "today's has passed")
        assertEquals("2026-12-17T05:12", parse("מחר בעלות השחר"))
        assertEquals("2026-12-17T16:38", parse("בשקיעה של מחר"))
        assertEquals("2026-12-20T16:38", parse("בשקיעה ביום ראשון"))
        assertEquals("2026-12-16T17:14", parse("הערב בצאת הכוכבים"))
        assertEquals("2026-12-18T15:58", parse("בהדלקת נרות"))
        assertEquals("2026-12-19T17:15", parse("במוצאי שבת"))
        assertEquals("2026-12-19T17:15", parse("במוצ״ש"))
        assertEquals("2026-12-20T05:14", parse("בתחילת הצום"))
        assertEquals("2026-12-16T23:35", parse("עם חצות הלילה"))
        // The day has no such zman: nothing is made up for it.
        assertNull(parse("מחר בהדלקת נרות"))
    }

    @Test
    fun `before and after it, near and far`() {
        assertEquals("2026-12-16T16:18", parse("עשרים דקות לפני השקיעה"))
        assertEquals("2026-12-17T16:18", parse("מחר עשרים דקות לפני השקיעה"))
        assertEquals("2026-12-17T16:18", parse("עשרים דקות לפני השקיעה של מחר"))
        assertEquals("2026-12-18T14:58", parse("ביום שישי שעה לפני הדלקת נרות"))
        assertEquals("2026-12-18T14:28", parse("שעה וחצי לפני כניסת השבת"))
        assertEquals("2026-12-19T17:45", parse("חצי שעה אחרי צאת השבת"))
        assertEquals("2026-12-18T14:58", parse("שעה לפני שנכנסת שבת"))
        assertEquals("2026-12-18T15:18", parse("בעוד יומיים שעה ועשרים לפני השקיעה"))
        assertEquals("2026-12-18T16:38", parse("עוד יומיים בשקיעה"))
        // Twenty minutes before today's sunset have passed at 16:20.
        assertEquals("2026-12-17T16:18", parse("עשרים דקות לפני השקיעה", now.withHour(16).withMinute(20)))
        // Without a distance: some time before it, and right after it.
        assertEquals("2026-12-16T16:08", parse("לפני השקיעה"))
        assertEquals("2026-12-16T16:28", parse("קצת לפני השקיעה"))
        assertEquals("2026-12-16T16:38", parse("אחרי השקיעה"))
        assertEquals("2026-12-16T16:38", parse("מיד אחרי השקיעה"))
    }

    @Test
    fun `an opinion, and Rabbeinu Tam`() {
        assertEquals("2026-12-17T08:17", parse("עשר דקות לפני סוף זמן קריאת שמע"))
        assertEquals("2026-12-17T08:52", parse("עשר דקות לפני סוף זמן קריאת שמע לפי הגר״א"))
        assertEquals("2026-12-17T08:52", parse("מחר עשר דקות לפני סוף זמן ק״ש לפי הגר\"א"))
        assertEquals("2026-12-20T09:00", parse("חצי שעה לפני סוף זמן תפילה לפי המגן אברהם ביום ראשון"))
        assertEquals("2026-12-16T17:50", parse("בצאת הכוכבים לפי רבנו תם"))
        assertEquals("2026-12-16T17:50", parse("בצאת הכוכבים לרבנו תם"))
    }

    @Test
    fun `a holy day by itself, with a distance or after it`() {
        assertEquals("2026-12-18T14:58", parse("שעה לפני שבת"))
        assertEquals("2026-12-19T17:15", parse("אחרי שבת"))
        assertEquals("2026-12-19T19:15", parse("שעתיים אחרי השבת"))
        assertEquals("2026-12-20T17:06", parse("אחרי הצום"))
        // "לקנות חלות לפני שבת" is what to do.
        assertNull(parse("לפני שבת"))
        assertNull(parse("בשבת"))
    }

    @Test
    fun `what says no time by a zman`() {
        val others = listOf(
            "השקיעה", "הדלקת נרות", "לפני הפגישה", "עשרים דקות לפני הפגישה", "מחר", "בשמונה", "לפני השקיעה בים",
            "כל יום לפני השקיעה", "מחר בשמונה לפני השקיעה", "מחר לפני השקיעה של מחר",
        )
        for (text in others) assertNull(parse(text), text)
        assertTrue(ZmanTimes.areIn("תזכיר לי מחר לפני השקיעה להתפלל"))
        for (text in listOf("תזכיר לי מחר בשמונה להתפלל", "תוסיף ליומן ארוחת שבת", "תזכיר לי לפני הפגישה")) {
            assertFalse(ZmanTimes.areIn(text), text)
        }
    }

    private val recognizer = RuleRecognizer(
        listOf(
            IntentSpec(
                "reminders.create",
                sentences = listOf(
                    "~remind [לי|לנו] [ל]{when} [ש]{text}",
                    "~remind [לי|לנו] [ש]{text} {when}",
                    "~remind [לי|לנו] [ש]{text}",
                    "{when} ~remind [לי|לנו] [ש]{text}",
                ),
                slots = mapOf(
                    "text" to SlotSpec(SlotType.TEXT, required = true),
                    "when" to SlotSpec(SlotType.DATETIME, required = true),
                ),
            ),
            IntentSpec(
                "reminders.repeat",
                sentences = listOf("~remind [לי|לנו] {days} [{at}] [ש]{text}"),
                slots = mapOf(
                    "text" to SlotSpec(SlotType.TEXT, required = true),
                    "days" to SlotSpec(SlotType.WEEKDAYS, required = true),
                    "at" to SlotSpec(SlotType.TIME, required = true),
                ),
            ),
            IntentSpec(
                "alarm.set",
                sentences = listOf("~wake [אותי|אותנו] [מחר] [ב]{time}"),
                slots = mapOf(
                    "time" to SlotSpec(SlotType.TIME, required = true, prefer = TimePreference.MORNING),
                    "label" to SlotSpec(SlotType.TEXT),
                ),
            ),
        ),
        Fixtures.global,
    )

    private fun read(request: String, zmanim: Zmanim? = this.zmanim): String {
        val top = recognizer.recognize(request, RecognitionContext(now, zmanim = zmanim)).first()
        val at = when (val value = top.params["when"] ?: top.params["time"]) {
            is SlotValue.DateTime -> value.dateTime.toString()
            is SlotValue.Time -> value.time.toString()
            else -> null
        }
        return listOfNotNull(top.toolId, (top.params["text"] as? SlotValue.Text)?.value, at).joinToString(" | ")
    }

    @Test
    fun `a request says when by a zman, wherever it says it`() {
        val prayer = "reminders.create | להתפלל | 2026-12-17T16:18"
        assertEquals(prayer, read("תזכיר לי מחר עשרים דקות לפני השקיעה להתפלל"))
        assertEquals(prayer, read("תזכיר לי להתפלל מחר עשרים דקות לפני השקיעה"))
        assertEquals(prayer, read("תזכיר לי מחר להתפלל עשרים דקות לפני השקיעה"))
        assertEquals(prayer, read("תזכיר לי עשרים דקות לפני השקיעה של מחר להתפלל"))
        assertEquals(prayer, read("מחר עשרים דקות לפני השקיעה תזכיר לי להתפלל"))
        assertEquals("reminders.create | להתפלל | 2026-12-16T16:38", read("תזכיר לי להתפלל בשקיעה"))
        assertEquals(
            "reminders.create | לשים את הפלטה | 2026-12-18T14:58",
            read("תזכירי לי ביום שישי שעה לפני הדלקת נרות לשים את הפלטה"),
        )
        assertEquals("alarm.set | 06:01", read("תעיר אותי חצי שעה לפני הנץ"))
        assertEquals("alarm.set | 05:12", read("תעיר אותי מחר בעלות השחר"))
    }

    /** From the trial of 2026-12-25: these were asked "מתי?" though they had said it. */
    @Test
    fun `a zman is known by the other names that it has`() {
        assertEquals("2026-12-17T11:46", parse("20 דקות לפני זמן מנחה גדולה"))
        assertEquals("2026-12-17T11:46", parse("עשרים דקות לפני מלכה גדולה"), "as speech recognition wrote it")
        assertEquals("2026-12-16T16:28", parse("עשר דקות לפני שקיעה"))
        assertEquals("2026-12-17T08:17", parse("עשר דקות לפני סוף זמן שמע"))
        assertEquals("2026-12-18T15:48", parse("עשר דקות לפני נרות"))
        assertEquals("2026-12-16T17:14", parse("אחרי חשכה"))
        assertEquals("2026-12-16T17:50", parse("בזמן רבנו תם"))
        assertEquals("reminders.create | לקנות נרות | 2026-12-17T20:00", read("תזכיר לי מחר בשמונה בערב לקנות נרות"))
    }

    /** From the trial of 2026-12-25: it was set for 00:00, and what to do was "קריאת שמע 20 דקות לפני". */
    @Test
    fun `the midnight of a prayer is of the zmanim, and any other is of the clock`() {
        val shma = "reminders.create | קריאת שמע | 2026-12-16T23:15"
        assertEquals(shma, read("תזכיר לי קריאת שמע 20 דקות לפני חצות"))
        assertEquals(shma, read("תזכיר לי 20 דקות לפני חצות קריאת שמע"))
        assertEquals(shma, read("תזכיר לי קריאת שמע 20 דקות לפני חצות הלילה"))
        assertEquals("reminders.create | להתפלל ערבית | 2026-12-16T23:05", read("תזכיר לי להתפלל ערבית לפני חצות"))
        assertEquals("reminders.create | להתפלל שחרית | 2026-12-17T11:05", read("תזכיר לי מחר להתפלל שחרית לפני חצות"))
        assertEquals("reminders.create | תיקון חצות | 2026-12-16T23:45", read("תזכיר לי תיקון חצות עשר דקות אחרי חצות"))

        assertEquals("reminders.create | לישון | 2026-12-16T23:40", read("תזכיר לי לישון 20 דקות לפני חצות"))
        assertEquals("reminders.create | לישון | 2026-12-17T00:00", read("תזכיר לי בחצות לישון"))
        // Where the user is, is not known: midnight is that of the clock.
        assertEquals(
            "reminders.create | קריאת שמע | 2026-12-16T23:40",
            read("תזכיר לי קריאת שמע 20 דקות לפני חצות", zmanim = null),
        )
        // Every day has a midnight of its own, and a reminder that repeats has one hour: the rest is an automation's.
        val daily = recognizer.recognize(
            "תזכיר לי כל יום קריאת שמע 20 דקות לפני חצות",
            RecognitionContext(now, zmanim = zmanim),
        ).first { it.toolId == "reminders.repeat" }
        assertNull(daily.params["at"])
        assertEquals("קריאת שמע", (daily.params["text"] as SlotValue.Text).value)
        assertEquals(listOf("20 דקות לפני חצות"), daily.unparsed)
    }

    /** These were set for the hour itself, with "לפני" left at the end of what to do. */
    @Test
    fun `what comes before an hour is not what to do`() {
        assertEquals("reminders.create | לצאת | 2026-12-16T19:50", read("תזכיר לי לצאת עשר דקות לפני שמונה"))
        assertEquals("reminders.create | לכבות את הדוד | 2026-12-16T19:30", read("תזכיר לי לכבות את הדוד לפני שמונה"))
        assertEquals("reminders.create | להתקשר לנועם | 2026-12-16T20:00", read("תזכיר לי להתקשר לנועם אחרי שמונה"))
        assertEquals("alarm.set | 06:30", read("תעיר אותי חצי שעה לפני שבע"))
        // A day has no such distance: it is a part of what to do, and when to remind is asked.
        assertEquals("reminders.create | לקנות חלב לפני שבת", read("תזכיר לי לקנות חלב לפני שבת"))
        assertEquals("reminders.create | לסיים לפני יום חמישי", read("תזכיר לי לסיים לפני יום חמישי"))
        assertEquals(
            "reminders.create | לקנות חלב לפני שבת | 2026-12-17T08:00",
            read("תזכיר לי מחר בשמונה לקנות חלב לפני שבת"),
        )
    }

    @Test
    fun `a request that says only when lacks what to do, and not when`() {
        for (text in listOf("שעה לפני הדלקת נרות", "ביום שישי שעה לפני הדלקת נרות")) {
            val asked = recognizer.recognize("תזכיר לי $text", RecognitionContext(now, zmanim = zmanim)).first()
            assertEquals("2026-12-18T14:58", (asked.params["when"] as SlotValue.DateTime).dateTime.toString(), text)
            assertEquals(listOf("text"), asked.missing, text)
            assertNull(asked.params["text"], text)
        }
    }

    @Test
    fun `an hour of the clock comes before a zman, and a repeating tool takes none`() {
        assertEquals(
            "reminders.create | להדליק נר אחרי השקיעה | 2026-12-17T20:00",
            read("תזכיר לי מחר בשמונה בערב להדליק נר אחרי השקיעה"),
        )
        // Today's sunset is not the hour of every day.
        val daily = recognizer.recognize("תזכיר לי כל יום לפני השקיעה להתפלל", RecognitionContext(now, zmanim = zmanim))
        assertNull(daily.first { it.toolId == "reminders.repeat" }.params["at"])
        // Not every day at eight: what the tool does not know is told.
        val morning = recognizer.recognize(
            "תזכיר לי כל יום בשמונה בזריחה להתפלל",
            RecognitionContext(now, zmanim = zmanim),
        )
            .first { it.toolId == "reminders.repeat" }
        assertEquals(listOf("בזריחה"), morning.unparsed)
        assertEquals("להתפלל", (morning.params["text"] as SlotValue.Text).value)
        // "חצות היום" is no midnight, whose text is "היום לאכול".
        assertEquals("reminders.create | לאכול | 2026-12-17T11:35", read("תזכיר לי מחר בחצות היום לאכול"))
        // Where the user is, is not known: the words stay as they were.
        assertEquals("reminders.create | להתפלל לפני השקיעה", read("תזכיר לי להתפלל לפני השקיעה", zmanim = null))
    }

    @Test
    fun `the words of a zman are one phrase, with how long before or after it`() {
        fun phrases(text: String) = text.split(' ').let { words ->
            ZmanTimes.phrases(words).map { words.slice(it).joinToString(" ") }
        }
        assertEquals(listOf("עשרים דקות לפני השקיעה"), phrases("להתפלל כל יום עשרים דקות לפני השקיעה"))
        assertEquals(listOf("קצת אחרי צאת השבת"), phrases("מחר קצת אחרי צאת השבת להבדיל"))
        assertEquals(listOf("בשקיעה"), phrases("להתפלל בשקיעה מנחה"))
        assertEquals(listOf("עם הזריחה", "לפני השקיעה"), phrases("עם הזריחה או לפני השקיעה"))
        assertEquals(emptyList<String>(), phrases("חצי שעה לפני הפגישה"))
    }

    @Test
    fun `zmanim one after the other are apart, and tzeit among them is said in full`() {
        val listed = mapOf(
            "מתי שקיעה צאת וחצות" to "מתי שקיעה, צאת הכוכבים וחצות",
            "מתי הזריחה חצות והשקיעה מחר" to "מתי הזריחה, חצות והשקיעה מחר",
            "שקיעה, צאת" to "שקיעה, צאת הכוכבים",
            "מתי השקיעה והצאת?" to "מתי השקיעה וצאת הכוכבים?",
        )
        for ((said, whole) in listed) assertEquals(whole, ZmanTimes.listed(said))
        for (text in listOf(
            "מתי שקיעה, צאת הכוכבים וחצות",
            "מתי צאת",
            "מתי צריך לצאת לפני השקיעה",
            "מתי צאת הכוכבים רבנו תם",
            "תזכיר לי בשקיעה לצאת",
            "מתי צאת שבת",
        )) {
            assertEquals(text, ZmanTimes.listed(text))
        }
    }

    @Test
    fun `a line of free words takes its hour from a zman too`() {
        fun of(line: String) = SaidWhen.of(line, now, zmanim = zmanim).copy(words = emptyList())
        val tomorrow = now.toLocalDate().plusDays(1)
        val prayer = SaidWhen("להתפלל", tomorrow, time = LocalTime.of(16, 18))
        assertEquals(prayer, of("להתפלל מחר עשרים דקות לפני השקיעה"))
        assertEquals(prayer, of("מחר להתפלל עשרים דקות לפני השקיעה"))
        assertEquals(prayer, of("להתפלל עשרים דקות לפני השקיעה של מחר"))
        assertEquals("לצלם את השקיעה", of("לצלם את השקיעה מחר").title)
        // Every day has a sunset of its own, and a reminder that repeats has one hour.
        val daily = SaidWhen("להתפלל לפני השקיעה", repeat = SaidWhen.Repeat.DAILY)
        assertEquals(daily, of("להתפלל כל יום לפני השקיעה"))
    }
}
