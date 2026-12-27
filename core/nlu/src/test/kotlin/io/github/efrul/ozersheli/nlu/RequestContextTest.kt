package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.RuleRecognizerTest.Companion.render
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek

/**
 * Slots whose reading depends on the rest of the request: a time in a request that says "מחר", a capture after
 * "כל יום", an entity before the end of a sentence (`MatchContext` in match/Matcher.kt).
 */
class RequestContextTest {
    private fun spec(type: SlotType) = SlotSpec(type, true, null, TimePreference.FUTURE)

    @Test
    fun `an alarm said with tomorrow is in the morning even when the evening is soon`() {
        val evening = Fixtures.context.copy(now = Fixtures.NOW.withHour(20))
        val tomorrow = Fixtures.recognizer.recognize("תעיר אותי מחר בתשע", evening).first()
        assertEquals("alarm.set", tomorrow.toolId)
        assertEquals("09:00", render(tomorrow.params.getValue("time")))
        val tonight = Fixtures.recognizer.recognize("תעיר אותי בתשע", evening).first()
        assertEquals("21:00", render(tonight.params.getValue("time")))
        val soon = Fixtures.recognizer.recognize("תעיר אותי בעוד עשרים דקות", evening).first()
        assertEquals("alarm.set", soon.toolId)
        assertEquals("20:20", render(soon.params.getValue("time")))
    }

    @Test
    fun `an entity does not run on past the end of a sentence`() {
        val readings = Fixtures.recognizer.recognize("תתקשר לסבתא. מה?", Fixtures.context)
        assertEquals("phone.call", readings.first().toolId)
        for (reading in readings) {
            val contact = reading.params["contact"] ?: continue
            assertEquals("סבתא", render(contact), "${reading.toolId} ${reading.params}")
        }
    }

    /** The value of [slot] in the best reading of [text] as [tool]. */
    private fun named(text: String, tool: String, slot: String, recognizer: RuleRecognizer = Fixtures.recognizer) =
        read(text, tool, recognizer)?.params?.get(slot)?.let(::render)

    private fun read(text: String, tool: String, recognizer: RuleRecognizer = Fixtures.recognizer) =
        recognizer.recognize(text, Fixtures.context.copy(maxResults = 10)).firstOrNull { it.toolId == tool }

    @Test
    fun `when something is done is no part of a name`() {
        val said = listOf(
            "בשמונה", "בשמונה בבוקר", "שמונה בבוקר", "ב-7:30", "7:30", "שמונה וחצי", "רבע לשמונה", "לשמונה בבוקר",
            "בשעה תשע", "עד תשע", "לפני תשע בערב", "אחרי תשע", "סביבות שתיים", "מחר", "מחר בשמונה", "למחר", "היום",
            "הלילה", "הערב", "אחר הצהריים", "לפנות בוקר", "ביום שישי", "יום שישי בצהריים", "בשבת", "בעוד שעה",
            "ב-20 לחודש", "עכשיו", "כרגע",
        )
        for (time in said) {
            assertEquals("ירושלים", named("תנווט לירושלים $time", "navigate.to", "destination"), time)
            assertEquals("דני כהן", named("תתקשר לדני כהן $time", "phone.call", "contact"), time)
            assertEquals("וייז", named("תפתח את וייז $time", "apps.open", "app"), time)
        }
    }

    @Test
    fun `when that follows a name is one thing left out, and is told`() {
        for (time in listOf("עד תשע", "לפני תשע בערב", "ביום שישי בשמונה בבוקר", "היום אחרי שמונה", "מחר עד תשע")) {
            val trip = read("תנווט לירושלים $time", "navigate.to")!!
            assertEquals(listOf(time), trip.unparsed)
            // Asked about: neither run without it, nor lost.
            assertTrue(trip.score in NluConfig().suggestThreshold..NluConfig().executeThreshold, "$time ${trip.score}")
        }
        // As a time to run at, it is one ("תדליק את הפנס בשבע"), and not the name of an app.
        val open = Fixtures.recognizer.recognizeCompound("תפתח את וייז בשבע בבוקר", Fixtures.context)!!
        assertEquals("trigger.time.at", open.trigger?.toolId)
        assertEquals("וייז", render(open.steps.single().params.getValue("app")))
    }

    @Test
    fun `a name that has a number, a day or a part of the day in it stays whole`() {
        val places = listOf(
            "באר שבע", "קריית שמונה", "קריית ארבע", "רחוב הרצל 8", "רחוב הרצל 15/1", "כביש 6",
            "שדה בוקר", "ראשון לציון", "בית שמש", "כיכר השבת", "רחוב כ״ט בנובמבר", "רחוב ה׳ באייר", "מועדון הלילה",
        )
        for (place in places) {
            assertEquals(place, named("תנווט ל$place", "navigate.to", "destination"))
            assertEquals(place, named("תנווט ל$place מחר בשמונה", "navigate.to", "destination"))
        }
        // The number of a house in words is found, and written as a maps app looks for it.
        assertEquals("רחוב הרצל 8", named("תנווט לרחוב הרצל שמונה", "navigate.to", "destination"))
        assertEquals("רחוב הרצל 8", named("תנווט לרחוב הרצל שמונה מחר בשמונה", "navigate.to", "destination"))
        // A newspaper, and a person.
        assertEquals("ישראל היום", named("תפתח את ישראל היום", "apps.open", "app"))
        assertEquals("ישראל", named("תתקשר לישראל היום", "phone.call", "contact"))
        val newspaper = Fixtures.context.copy(apps = InstalledApps(listOf("העולם הערב")))
        val open = Fixtures.recognizer.recognize("תפתח את העולם הערב", newspaper).first()
        assertEquals("העולם הערב", render(open.params.getValue("app")))
    }

    @Test
    fun `an hour is no place of its own, and no name leads up to one`() {
        val trip = IntentSpec(
            "bus.trip",
            sentences = listOf("אוטובוס מ{origin} ל{destination}"),
            slots = mapOf(
                "origin" to SlotSpec(SlotType.PLACE, required = true),
                "destination" to SlotSpec(SlotType.PLACE, required = true),
            ),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + trip, Fixtures.global)
        for (time in listOf("סביבות שתיים", "עד תשע", "לפני 8", "בין שמונה לתשע", "משמונה עד תשע", "בערב")) {
            val text = "אוטובוס מאריאל לפתח תקווה $time"
            assertEquals("אריאל", named(text, "bus.trip", "origin", recognizer), text)
            assertEquals("פתח תקווה", named(text, "bus.trip", "destination", recognizer), text)
        }
        assertEquals(null, named("תנווט לשתיים", "navigate.to", "destination"))
        assertEquals("32.08, 34.78", named("תנווט ל-32.08, 34.78", "navigate.to", "destination"))
    }

    @Test
    fun `a list may be named for a day, and not for an hour`() {
        for (list in listOf("המטלות של היום", "קניות לשבת", "דברים לעשות היום", "קניות ליום שישי")) {
            assertEquals(list, named("תוסיף חלב לרשימת $list", "lists.add", "list"))
        }
        assertEquals("הקניות", named("תוסיף חלב לרשימת הקניות מחר בבוקר", "lists.add", "list"))
        for (hour in listOf("יום שישי בחמש", "שתיים בצהריים מחר")) {
            assertTrue(named("תוסיף תור לרופא ל$hour", "lists.add", "list") != hour, hour)
        }
    }

    @Test
    fun `a place that ends with a number keeps it before a part of the day`() {
        val bus = IntentSpec(
            "bus.at",
            sentences = listOf("אוטובוס ל{destination} {when}"),
            slots = mapOf(
                "destination" to SlotSpec(SlotType.PLACE, required = true),
                "when" to SlotSpec(SlotType.DATETIME, required = true, prefer = TimePreference.DAYTIME),
            ),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + bus, Fixtures.global)
        for ((text, place, at) in listOf(
            Triple("אוטובוס לבאר שבע בבוקר", "באר שבע", "08:00"),
            Triple("אוטובוס לקריית שמונה בערב", "קריית שמונה", "19:00"),
            Triple("אוטובוס לטרמינל 3 בבוקר", "טרמינל 3", "08:00"),
            Triple("אוטובוס לבאר שבע בשבע בבוקר", "באר שבע", "07:00"),
            Triple("אוטובוס לירושלים שמונה בבוקר", "ירושלים", "08:00"),
            Triple("אוטובוס לירושלים מחר בשמונה בבוקר", "ירושלים", "08:00"),
        )) {
            assertEquals(place, named(text, "bus.at", "destination", recognizer), text)
            assertEquals(at, named(text, "bus.at", "when", recognizer)?.takeLast(5), text)
        }
    }

    @Test
    fun `the number of a name is no hour`() {
        val named = listOf(
            "להתקשר לדוד מבאר שבע", "לנסוע לבאר שבע", "לקנות מתנה לדודה מקריית שמונה", "לאסוף חבילה מקומה 3",
            "לחכות ברציף שתיים", "להחליף סוללה במכשיר מספר 4", "לחכות לקו 5", "לבדוק את המזגן של חדר 7",
            "לסיים את פרק 3",
        )
        for (text in named) {
            val alone = read("תזכיר לי $text", "reminders.create")!!
            assertEquals(text, render(alone.params.getValue("text")))
            assertEquals(null, alone.params["when"], text)
            for ((time, hour) in listOf("בתשע" to "21:00", "מחר בתשע" to "09:00", "בתשע בבוקר" to "09:00")) {
                val timed = read("תזכיר לי $text $time", "reminders.create")!!
                assertEquals(text, render(timed.params.getValue("text")), time)
                assertEquals(hour, render(timed.params.getValue("when")).takeLast(5), "$text $time")
            }
        }
        // The part of the day says that it is an hour, but not where the name is none without its number.
        val hour = read("תזכיר לי לאסוף את הילדים מתחנה 8 בערב", "reminders.create")!!
        assertEquals("לאסוף את הילדים מתחנה", render(hour.params.getValue("text")))
        val morning = read("תזכיר לי לנסוע לבאר שבע בבוקר", "reminders.create")!!
        assertEquals("לנסוע לבאר שבע", render(morning.params.getValue("text")))
        // And a number after any other word is one, as before.
        val milk = read("תזכיר לי לקנות חלב שבע", "reminders.create")!!
        assertEquals("לקנות חלב", render(milk.params.getValue("text")))
    }

    @Test
    fun `a question is no part of a name`() {
        for (question in listOf("מתי", "מתי מגיעים", "כמה זמן", "איזה כביש")) {
            assertEquals("ירושלים", named("תנווט לירושלים $question", "navigate.to", "destination"), question)
            assertEquals("אמא", named("תתקשר לאמא $question", "phone.call", "contact"), question)
        }
        assertEquals("כפר כמה", named("תנווט לכפר כמה", "navigate.to", "destination"))
    }

    /** Rides to a place, as a pack of a transit app has them. */
    private val rides: RuleRecognizer by lazy {
        val place = SlotSpec(SlotType.PLACE, required = true)
        val ride = "[מתי] [יש] (אוטובוס|אוטובוסים|רכבת|רכבות)"
        val at = SlotSpec(SlotType.DATETIME, required = false, prefer = TimePreference.DAYTIME)
        val slots = mapOf("origin" to place, "destination" to place, "when" to at)

        fun trip(tool: String, sentence: String) =
            IntentSpec(tool, sentences = listOf(sentence), slots = slots.filterKeys { "{$it}" in sentence })
        val trips = listOf(
            trip("ride.to", "$ride [הבא|הבאה] ל{destination} [עכשיו]"),
            trip("ride.from", "$ride מ{origin} ל{destination} [{when}]"),
            trip("ride.by", "איך מגיעים ל{destination} (רכבת|אוטובוס)"),
            trip("ride.line", "(איזה|באיזה) קו [אני] [מגיע] ל{destination}"),
        )
        RuleRecognizer(Fixtures.intents + trips, Fixtures.global)
    }

    @Test
    fun `a name without the letter that leads to it is asked about`() {
        val execute = NluConfig().executeThreshold
        assertTrue(read("מתי יש רכבת הבאה לעכו", "ride.to", rides)!!.score >= execute)
        // The template is long enough to score well without its "ל", and "הביתה" may be no name at all.
        for (text in listOf("מתי יש רכבת הבאה הביתה", "מתי יש אוטובוסים מיוחדים עכשיו")) {
            val reading = read(text, "ride.to", rides) ?: continue
            assertTrue("destination" !in reading.params || reading.score < execute, "$text $reading")
        }
        assertEquals("הביתה", named("מתי יש רכבת הבאה הביתה", "ride.to", "destination", rides))
    }

    @Test
    fun `which bus it is starts no name of a place`() {
        for ((text, which) in listOf(
            "הרכבת הבאה לעכו" to "הבאה",
            "מתי הרכבת האחרונה לעכו" to "האחרונה",
            "האוטובוס הראשון לעכו" to "הראשון",
        )) {
            for (reading in rides.recognize(text, Fixtures.context.copy(maxResults = 10))) {
                val names = listOf("origin", "destination").mapNotNull { reading.params[it]?.let(::render) }
                assertTrue(names.none { it.startsWith(which) }, "$text ${reading.toolId} $names")
            }
        }
        assertEquals("ראשון לציון", named("הרכבת הבאה לראשון לציון", "ride.to", "destination", rides))
        assertEquals("רמות", named("איך מגיעים עם קו 71 לרמות", "navigate.to", "destination"))
        assertEquals("רמות", named("באיזה קו אני מגיע לרמות", "ride.line", "destination", rides))
        // "הרכבת" is what the station is called, and not how to get to a place called "תחנת".
        assertTrue(named("איך מגיעים לתחנת הרכבת", "ride.by", "destination", rides) != "תחנת")
        assertEquals("תחנת הרכבת", named("איך מגיעים לתחנת הרכבת", "navigate.to", "destination"))
    }

    @Test
    fun `a reading that found nothing its sentence must have is not this tool's`() {
        val place = SlotSpec(SlotType.PLACE, required = true)
        val number = spec(SlotType.NUMBER)
        val tools = listOf(
            IntentSpec(
                "bus.to",
                sentences = listOf(
                    "[(~show|~find)] [לי] [את] [(מתי|באיזו שעה)] אוטובוס ל{destination} [{when}]",
                    "[(~show|~find)] [לי] אוטובוס ל{destination} {when}",
                ),
                slots = mapOf("destination" to place, "when" to spec(SlotType.DATETIME).copy(required = false)),
            ),
            IntentSpec(
                "calc.percent",
                sentences = listOf("[כמה] [זה] {percent} אחוז מ{of}"),
                slots = mapOf("percent" to number, "of" to number),
            ),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + tools, Fixtures.global)

        fun tools(text: String) = recognizer.recognize(text, Fixtures.context.copy(maxResults = 10)).map { it.toolId }
        assertTrue("bus.to" in tools("תמצא לי אוטובוס לחיפה"))
        assertTrue("bus.to" in tools("אוטובוסים לחיפה"))
        // What it did find may be said to any tool: "תמצא לי", how it is asked, a name, and an hour or a day.
        for (text in listOf("תמצא לי את רשימת המטלות", "באיזו שעה יוצאת השבת", "תמצא לי פגישות מחר בשמונה")) {
            assertFalse("bus.to" in tools(text), "$text ${tools(text)}")
        }
        // Another value says it.
        assertTrue("calc.percent" in tools("כמה זה 50 מ-90"))
    }

    @Test
    fun `a place that ends with a number keeps it after a letter too`() {
        val station = IntentSpec(
            "ride.station",
            sentences = listOf("מתי הרכבת [ל]{station} [{when}]"),
            slots = mapOf(
                "station" to SlotSpec(SlotType.PLACE, required = true),
                "when" to spec(SlotType.DATETIME).copy(required = false),
            ),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + station, Fixtures.global)
        val trip = read("מתי הרכבת לבאר שבע", "ride.station", recognizer)!!
        assertEquals("באר שבע", render(trip.params.getValue("station")))
        assertEquals(null, trip.params["when"])
    }

    @Test
    fun `a weekday after every day is the day that repeats`() {
        val repeat = IntentSpec(
            "reminders.repeat",
            sentences = listOf("~remind [<me>] {days} [ש]{text}"),
            slots = mapOf("days" to spec(SlotType.WEEKDAYS), "text" to spec(SlotType.TEXT)),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + repeat, Fixtures.global)
        val top = recognizer.recognize("תזכיר לי כל יום חמישי לקנות חלב", Fixtures.context).first()
        assertEquals("reminders.repeat", top.toolId)
        assertEquals(setOf(DayOfWeek.THURSDAY), (top.params.getValue("days") as SlotValue.Weekdays).days)
        assertEquals("לקנות חלב", render(top.params.getValue("text")))
    }

    @Test
    fun `always after a weekday repeats, and every alone is a set only before a part of the day`() {
        val repeat = IntentSpec(
            "reminders.repeat",
            sentences = listOf("~remind [<me>] {days} [ש]{text}", "{days} {text}"),
            slots = mapOf("days" to spec(SlotType.WEEKDAYS), "text" to spec(SlotType.TEXT)),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + repeat, Fixtures.global)
        val always = recognizer.recognize("תזכיר לי ביום שני תמיד להוציא כביסה", Fixtures.context)
        assertEquals("reminders.repeat", always.first().toolId)
        assertEquals(setOf(DayOfWeek.MONDAY), (always.first().params.getValue("days") as SlotValue.Weekdays).days)
        for (reading in always) {
            val text = reading.params["text"]?.let(::render) ?: continue
            assertFalse(text.startsWith("תמיד"), "${reading.toolId} ${reading.params}")
        }
        assertTrue(recognizer.recognize("כל הכבוד", Fixtures.context).none { it.toolId == "reminders.repeat" })
        val evening = recognizer.recognize("כל ערב לנעול את הדלת", Fixtures.context).first()
        assertEquals("reminders.repeat", evening.toolId)
    }

    @Test
    fun `the eve of a holy day is a day, and no evening`() {
        val repeat = IntentSpec(
            "reminders.repeat",
            sentences = listOf("~remind [<me>] {days} {at} [ש]{text}", "~remind [<me>] {days} [ש]{text}"),
            slots = mapOf(
                "days" to spec(SlotType.WEEKDAYS),
                "at" to SlotSpec(SlotType.TIME, true, null, TimePreference.DAYTIME),
                "text" to spec(SlotType.TEXT),
            ),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + repeat, Fixtures.global)
        fun read(text: String) = recognizer.recognize(text, Fixtures.context).first()
        fun days(reading: Interpretation) = (reading.params["days"] as? SlotValue.Weekdays)?.days

        val shabbat = read("תזכיר לי כל ערב שבת להדליק את הפלטה")
        assertEquals("reminders.repeat", shabbat.toolId)
        assertEquals(setOf(DayOfWeek.FRIDAY), days(shabbat))
        assertEquals("להדליק את הפלטה", render(shabbat.params.getValue("text")))
        assertEquals(listOf("at"), shabbat.missing)

        // Which days these are only the Hebrew calendar knows. It is asked when, and nothing is set for every evening.
        for (eve in listOf("חג", "פסח", "ראש חודש", "יום כיפור", "שבת וחג", "שישי")) {
            val asked = read("תזכיר לי כל ערב $eve להדליק את הפלטה")
            assertEquals("reminders.create", asked.toolId, eve)
            assertEquals(listOf("when"), asked.missing, eve)
            assertEquals("כל ערב $eve להדליק את הפלטה", render(asked.params.getValue("text")), eve)
        }

        val evening = read("תזכיר לי כל ערב לקחת כדור")
        assertEquals(DayOfWeek.entries.toSet(), days(evening))
        assertEquals("19:00", render(evening.params.getValue("at")))
    }

    @Test
    fun `one eve of a holy day is no evening either`() {
        val shabbat = read("תזכיר לי בערב שבת להדליק נרות", "reminders.create")
        assertEquals("2026-12-18T09:00", render(shabbat!!.params.getValue("when")), "Friday, and not Saturday evening")
        assertEquals("להדליק נרות", render(shabbat.params.getValue("text")))
        val holiday = read("תזכיר לי בערב חג להדליק נרות", "reminders.create")
        assertEquals(listOf("when"), holiday!!.missing)
        assertEquals("בערב חג להדליק נרות", render(holiday.params.getValue("text")))
    }

    @Test
    fun `a number does not start in the middle of the number before it`() {
        val number = spec(SlotType.INTEGER)
        val line = IntentSpec("bus.line", sentences = listOf("קו {line}"), slots = mapOf("line" to number))
        val stop = IntentSpec(
            "bus.stop_line",
            sentences = listOf("קו {line} {code}"),
            slots = mapOf("line" to number, "code" to number),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + line + stop, Fixtures.global)
        for (text in listOf("קו שבעים ואחת", "קו 70 ואחת")) {
            val readings = recognizer.recognize(text, Fixtures.context)
            assertEquals("bus.line", readings.first().toolId, text)
            assertTrue(readings.none { it.toolId == "bus.stop_line" && "code" in it.params }, "$text: $readings")
        }
        val both = recognizer.recognize("קו 30 6120", Fixtures.context).first()
        assertEquals("bus.stop_line", both.toolId)
        assertEquals("30", render(both.params.getValue("line")))
        assertEquals("6120", render(both.params.getValue("code")))
    }
}
