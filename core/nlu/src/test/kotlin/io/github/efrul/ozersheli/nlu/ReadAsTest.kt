package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.Fixtures.NOW
import io.github.efrul.ozersheli.nlu.Fixtures.devicePack
import io.github.efrul.ozersheli.nlu.Fixtures.global
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** The values of a tool that was guessed, for a request that none of its sentences reads (docs/nlu/learned-layer.md §5). */
class ReadAsTest {
    private val power = Lexicon(
        lists = mapOf(
            "power" to listOf(ListEntry("on", listOf("תדליק", "תדליקי")), ListEntry("off", listOf("תכבה", "תכבי"))),
            "scale" to listOf(ListEntry("up", listOf("תגביר")), ListEntry("down", listOf("תנמיך"))),
            "event" to listOf(ListEntry("shabbat", listOf("שבת")), ListEntry("holiday", listOf("חג"))),
        ),
    )

    private val intents = listOf(
        IntentSpec("alarm.set", sentences = listOf("~wake [אותי] {time}"), slots = mapOf("time" to time())),
        IntentSpec(
            "timer.set",
            sentences = listOf("טיימר {duration}"),
            slots = mapOf("duration" to slot(SlotType.DURATION)),
        ),
        IntentSpec(
            "reminders.create",
            sentences = listOf("~remind [לי] {when} {text}"),
            slots = mapOf("when" to slot(SlotType.DATETIME), "text" to slot(SlotType.TEXT)),
        ),
        IntentSpec(
            "reminders.monthly",
            sentences = listOf("~remind [לי] {day} {at} {text}"),
            slots = mapOf("day" to slot(SlotType.INTEGER), "at" to time(), "text" to slot(SlotType.TEXT)),
        ),
        IntentSpec(
            "reminders.repeat",
            sentences = listOf("~remind [לי] {days} {at} {text}"),
            slots = mapOf("days" to slot(SlotType.WEEKDAYS), "at" to time(), "text" to slot(SlotType.TEXT)),
        ),
        IntentSpec(
            "web.weather",
            sentences = listOf("מזג האוויר [{when}]"),
            slots = mapOf("when" to slot(SlotType.DATE, required = false)),
        ),
        IntentSpec(
            "transit.stop",
            sentences = listOf("קו {line} בתחנה {code}"),
            slots = mapOf("line" to slot(SlotType.INTEGER), "code" to slot(SlotType.INTEGER)),
        ),
        IntentSpec(
            "volume.set",
            sentences = listOf("ווליום {level}"),
            slots = mapOf("level" to slot(SlotType.PERCENT)),
        ),
        IntentSpec(
            "settings.open",
            sentences = listOf("~open הגדרות {setting}"),
            slots = mapOf("setting" to slot(SlotType.ENUM, list = "settings")),
            lexicon = devicePack,
        ),
        IntentSpec(
            "torch.set",
            sentences = listOf("{state} [את] הפנס", "הפנס"),
            slots = mapOf("state" to slot(SlotType.ENUM, required = false, list = "power")),
            lexicon = power,
        ),
        IntentSpec(
            "brightness.set",
            sentences = listOf("{direction} [את] הבהירות", "בהירות {level}"),
            slots = mapOf(
                "level" to slot(SlotType.PERCENT, required = false),
                "direction" to slot(SlotType.ENUM, required = false, list = "scale"),
            ),
            lexicon = power,
        ),
        IntentSpec(
            "hebcal.next",
            sentences = listOf("{event} מתי", "מתי {event}"),
            slots = mapOf("event" to slot(SlotType.ENUM, required = false, list = "event")),
            lexicon = power,
        ),
        IntentSpec("apps.open", sentences = listOf("~open את {app}"), slots = mapOf("app" to slot(SlotType.APP))),
        IntentSpec(
            "automations.run",
            sentences = listOf("~turn_on את {name}"),
            slots = mapOf("name" to SlotSpec(SlotType.TEXT, required = true, known = Known.AUTOMATIONS)),
        ),
        IntentSpec(
            "phone.call",
            sentences = listOf("~call ל{contact}"),
            slots = mapOf("contact" to slot(SlotType.CONTACT)),
        ),
    )

    private val recognizer = RuleRecognizer(intents, global)

    private fun slot(type: SlotType, required: Boolean = true, list: String? = null) = SlotSpec(type, required, list)

    private fun time() = SlotSpec(SlotType.TIME, required = true, prefer = TimePreference.MORNING)

    private fun read(toolId: String, text: String, context: RecognitionContext = RecognitionContext(NOW)) =
        recognizer.readAs(toolId, text, context)!!

    private fun values(toolId: String, text: String, context: RecognitionContext = RecognitionContext(NOW)) =
        read(toolId, text, context).params

    @Test
    fun `a value is found wherever it is said`() {
        val alarm = read("alarm.set", "מחר אני חייבת לקום בשש וחצי, אל תשכחי")
        assertEquals(LocalTime.of(6, 30), (alarm.params.getValue("time") as SlotValue.Time).time)
        assertEquals(emptyList<String>(), alarm.missing)
        assertEquals(Source.MODEL, alarm.source)
        assertEquals(
            1200L,
            (values("timer.set", "הפסטה צריכה עוד עשרים דקות").getValue("duration") as SlotValue.Duration).seconds,
        )
        assertEquals(
            30.0,
            (values("volume.set", "שהשמע יהיה 30 אחוז בבקשה").getValue("level") as SlotValue.Number).value,
        )
        assertEquals(
            NOW.toLocalDate().plusDays(1),
            (values("web.weather", "ירד גשם מחר?").getValue("when") as SlotValue.Date).date,
        )
        assertEquals("wifi", (values("settings.open", "משהו לא בסדר בוויפי").getValue("setting") as SlotValue.Enum).id)
    }

    @Test
    fun `what is not said is missing, and so is free text that nothing finds`() {
        assertEquals(listOf("time"), read("alarm.set", "תדאגי שאני אקום").missing)
        val reminder = read("reminders.create", "שלא אשכח מחר בשמונה את הרופא")
        val at = (reminder.params.getValue("when") as SlotValue.DateTime).dateTime
        assertEquals(LocalDateTime.of(NOW.toLocalDate().plusDays(1), LocalTime.of(8, 0)), at)
        assertEquals(listOf("text"), reminder.missing)
        assertEquals(listOf("contact"), read("phone.call", "אני צריכה לדבר עם אמא").missing)
        // An optional value may simply not be there.
        assertEquals(emptyList<String>(), read("web.weather", "צריך מטרייה?").missing)
    }

    /** Says that the value is [value], a run of whole words, or without the first letter of the first when [afterLetter]. */
    private class Says(private val value: String, private val afterLetter: Boolean = false) : ToolGuesser {
        var taken: Set<Int> = emptySet()

        override fun guess(text: String): Guess = Guess.NOTHING

        override fun locate(
            toolId: String,
            type: SlotType,
            words: List<String>,
            taken: Set<Int>,
            most: Int,
        ): ValueSpan? {
            this.taken = taken
            val said = value.split(' ')
            val first = words.windowed(said.size).indexOf(said).takeIf { it >= 0 } ?: return null
            return ValueSpan(first until first + said.size, afterLetter)
        }
    }

    @Test
    fun `free text and names are where the layer finds them, in what other values leave`() {
        val context = RecognitionContext(NOW)
        val milk = Says("לקנות חלב")
        val reminder = recognizer.readAs("reminders.create", "אסור לי לשכוח מחר בשמונה, לקנות חלב!", context, milk)!!
        assertEquals("לקנות חלב", (reminder.params.getValue("text") as SlotValue.Text).value)
        assertEquals(
            LocalTime.of(8, 0),
            (reminder.params.getValue("when") as SlotValue.DateTime).dateTime.toLocalTime(),
        )
        assertEquals(emptyList<String>(), reminder.missing)
        assertEquals(setOf(3, 4), milk.taken, "the words of the time are not free")

        val call = recognizer.readAs(
            "phone.call",
            "חייבת לדבר דחוף, אולי לסבתא רחל?",
            context,
            Says("לסבתא רחל", true),
        )!!
        assertEquals("סבתא רחל", (call.params.getValue("contact") as SlotValue.Entity).query)
        val none = recognizer.readAs("phone.call", "חייבת לדבר עם מישהו", context, Says("סבתא"))!!
        assertEquals(listOf("contact"), none.missing)
        // An automation is one of those that the device knows, and is not guessed.
        val run = recognizer.readAs("automations.run", "שיהיה פה מצב לילה", context, Says("מצב לילה"))!!
        assertEquals(listOf("name"), run.missing)
    }

    @Test
    fun `a day and an hour said apart are one time`() {
        val at = values("reminders.create", "מחר צריך להתקשר לרופא בשמונה").getValue("when") as SlotValue.DateTime
        assertEquals(LocalDateTime.of(NOW.toLocalDate().plusDays(1), LocalTime.of(8, 0)), at.dateTime)
    }

    @Test
    fun `values of two kinds share the words between them`() {
        val monthly = values("reminders.monthly", "בעשירי לחודש בשמונה בבוקר שכר דירה")
        assertEquals(10.0, (monthly.getValue("day") as SlotValue.Number).value)
        assertEquals(LocalTime.of(8, 0), (monthly.getValue("at") as SlotValue.Time).time)
        val repeat = values("reminders.repeat", "בימי ראשון ושלישי בשבע יש לי חוג")
        assertEquals(setOf(DayOfWeek.SUNDAY, DayOfWeek.TUESDAY), (repeat.getValue("days") as SlotValue.Weekdays).days)
        assertEquals(LocalTime.of(7, 0), (repeat.getValue("at") as SlotValue.Time).time)
    }

    @Test
    fun `a value that may be another is asked for`() {
        assertEquals(listOf("time"), read("alarm.set", "או בשבע או בשמונה, עוד לא החלטתי").missing)
        // The same value said twice is one.
        assertEquals(
            LocalTime.of(7, 0),
            (values("alarm.set", "בשבע, כן, בשבע").getValue("time") as SlotValue.Time).time,
        )
        assertEquals(listOf("line", "code"), read("transit.stop", "מה עם 4 ליד 20014").missing)
        // Words that read as a number and say none.
        assertEquals(listOf("level"), read("volume.set", "עוד אחד").missing)
        assertEquals(emptyMap<String, SlotValue>(), values("web.weather", "מה עם השבוע הקרוב"))
        assertEquals(
            LocalDate.of(2026, 12, 16),
            (values("web.weather", "קר היום?").getValue("when") as SlotValue.Date).date,
        )
    }

    @Test
    fun `the command that a tool does by default is asked for when it is not said`() {
        assertEquals("off", (values("torch.set", "תכבי כבר את האור הזה").getValue("state") as SlotValue.Enum).id)
        assertEquals(listOf("state"), read("torch.set", "תחשיכי את הפנס").missing)
        // "אל תדליק" does not say "תדליק".
        assertEquals(listOf("state"), read("torch.set", "אל תדליק את האור").missing)
        // Another way to say what to do is enough, and a list with no commands in it has a default that does.
        assertEquals(emptyList<String>(), read("brightness.set", "שהמסך יהיה על 40 אחוז").missing)
        assertEquals(listOf("direction"), read("brightness.set", "המסך מסנוור אותי").missing)
        assertEquals(emptyList<String>(), read("hebcal.next", "כמה זמן עד החופש").missing)
    }

    @Test
    fun `a name that the device knows is found, and no other`() {
        val known = RecognitionContext(
            NOW,
            apps = InstalledApps(listOf("סנייק", "וייז")),
            known = mapOf(Known.AUTOMATIONS to InstalledApps(listOf("מצב לילה"))),
        )
        assertEquals(
            "סנייק",
            (values("apps.open", "בא לי לשחק סנייק", known).getValue("app") as SlotValue.Entity).query,
        )
        assertEquals(listOf("app"), read("apps.open", "בא לי לשחק טטריס", known).missing)
        assertEquals(
            "מצב לילה",
            (values("automations.run", "הולכים לישון, מצב לילה", known).getValue("name") as SlotValue.Text).value,
        )
        assertEquals(listOf("name"), read("automations.run", "הולכים לישון", known).missing)
        assertEquals(listOf("name"), read("automations.run", "הולכים לישון, מצב לילה").missing)
    }

    /** What the tool cancels is after the word for it, also when the command was heard wrong; it is not the next one. */
    @Test
    fun `which one a guessed tool is about is what comes after its name`() {
        val cancel = IntentSpec(
            "reminders.cancel",
            sentences = listOf(
                "(תמחק|תבטל) [את] (תזכורת|רימיינדר) [של|על|ש] {text}",
                "(תמחק|תבטל) [את] (תזכורת|רימיינדר) [הזאת|הקרובה]",
                "(תמחק|תבטל) [את] (תזכורת|רימיינדר) [של] {day}",
            ),
            slots = mapOf(
                "text" to SlotSpec(SlotType.TEXT, which = true),
                "day" to slot(SlotType.DATE, required = false),
            ),
        )
        val recognizer = RuleRecognizer(intents + cancel, global)
        fun read(text: String) = recognizer.readAs("reminders.cancel", text, RecognitionContext(NOW))!!
        val heard = read("שטיח של התזכורת להשקות את העציצים")
        assertEquals("להשקות את העציצים", (heard.params.getValue("text") as SlotValue.Text).value)
        assertEquals("העציצים", (read("המרק את התזכורת על העציצים").params.getValue("text") as SlotValue.Text).value)
        assertEquals(setOf("day"), read("המרק את התזכורת של מחר").params.keys)
        // Nothing after it is the next one, as when it is said right, and a request that does not name it is asked.
        assertEquals(
            emptyMap<String, SlotValue>() to emptyList<String>(),
            read("המרק את התזכורת").let {
                it.params to
                    it.missing
            },
        )
        assertEquals(listOf("text"), read("רדי לי מהעציצים").missing)
    }

    @Test
    fun `an unknown tool has no reading`() {
        assertNull(recognizer.readAs("no.such.tool", "מחר בשבע", RecognitionContext(NOW)))
        assertTrue(read("alarm.set", "").params.isEmpty())
    }
}
