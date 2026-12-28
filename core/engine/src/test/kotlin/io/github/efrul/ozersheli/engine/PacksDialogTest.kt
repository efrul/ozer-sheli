package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.Known
import io.github.efrul.ozersheli.nlu.SlotValue
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalDateTime

/** Short conversations with the project's packs: what is missing is asked, and the answer is read with what it answers. */
class PacksDialogTest {
    private val packs = PacksFixture(
        "core.navigation",
        "core.calls",
        "core.messages",
        "core.apps",
        "core.assistant",
        "core.notes",
        known = mapOf(Known.CONTACTS to listOf("רונית", "רונית לב")),
    )

    private suspend fun asks(text: String, question: String) =
        assertEquals(question, assertInstanceOf(Response.NeedsInput::class.java, packs.say(text)).question, text)

    @Test
    fun `a verb alone asks what is missing`() = runTest {
        asks("תפתחו", "איזו אפליקציה לפתוח?")
        packs.say("את הפתקים")
        assertEquals("screens.open", packs.tool)
        asks("להתקשר", "למי להתקשר?")
        packs.say("לרונית")
        assertEquals("phone.call", packs.tool)
    }

    @Test
    fun `a whole automation after a question is a new request, and no name`() = runTest {
        val packs = PacksFixture(
            "core.navigation",
            "core.device",
            "core.automation",
            "core.automation.device",
            builtins = listOf(FakeBuiltin("trigger.time.at"), FakeBuiltin("ringer.set")),
        )
        val asked = assertInstanceOf(Response.NeedsInput::class.java, packs.say("ניווט ליעד"))
        assertEquals("לאן לנווט?", asked.question)
        val saved = assertInstanceOf(
            Response.NeedsConfirmation::class.java,
            packs.say("כל יום בעשר בלילה תעבירו לשקט"),
        )
        assertEquals(true, saved.saves)
    }

    @Test
    fun `the name of a tool asks what is missing, and the answer is read as after its verb`() = runTest {
        asks("ניווט ליעד", "לאן לנווט?")
        packs.say("לרמת גן")
        assertEquals("ניווט ליעד: רמת גן", packs.read)
        asks("ניווט ליעד", "לאן לנווט?")
        packs.say("הביתה")
        assertEquals("navigate.home", packs.tool)
    }

    /** The voice says that there is something to write, rests, and only then says what. */
    @Test
    fun `an answer that only says to write is asked again`() = runTest {
        val packs = PacksFixture("core.notes", "core.lists", known = mapOf(Known.NOTES to listOf("רעיונות")))
        for (text in listOf("תוסיף לרעיונות", "תוסיף ככה, תכתוב")) {
            assertEquals("מה להוסיף?", (packs.say(text) as? Response.NeedsInput)?.question, text)
        }
        packs.say("לקנות מחברת")
        assertEquals("הוספה לפתק: לקנות מחברת, רעיונות", packs.read)
    }

    private val player = mutableListOf<String>()

    private val music = PacksFixture(
        "core.music",
        "core.device",
        "core.automation",
        builtins = listOf(
            FakeBuiltin("music.find") { BuiltinResult(data = mapOf("ask" to "song")) },
            FakeBuiltin("music.search"),
            FakeBuiltin("music.start") { args ->
                player += "play ${args["name"]}"
                BuiltinResult()
            },
            FakeBuiltin("media.control") { args ->
                player += args["command"]?.toString() ?: "play"
                BuiltinResult()
            },
            FakeBuiltin("steps.wait") { BuiltinResult(pause = Duration.ofMillis(10)) },
        ),
    )

    /** "תנגן שיר לדקה" looked for a song by the name of "לדקה". */
    @Test
    fun `music for so long plays and then stops`() = runTest {
        val said = mapOf(
            "תנגן שיר לדקה" to listOf("play", "pause"),
            "תנגן את עומר אדם לחצי שעה" to listOf("play עומר אדם", "pause"),
            "תנגן שיר לשבת" to listOf("play לשבת"),
        )
        for ((text, does) in said) {
            player.clear()
            music.say(text)
            assertEquals(does, player, text)
        }
    }

    @Test
    fun `a known contact is not cut in the middle`() = runTest {
        asks("תשלח", "למי לשלוח?")
        asks("לרונית לב", "מה לכתוב?")
        packs.say("בטל")
        asks("תשלח הודעה לרונית לב", "מה לכתוב?")
    }

    @Test
    fun `a message to two known people goes to each of them, after one question`() = runTest {
        val packs = PacksFixture(
            "core.messages",
            "core.calls",
            known = mapOf(Known.CONTACTS to listOf("אמא", "אבא", "סבתא רחל", "דני ולאה")),
        )
        suspend fun asks(text: String) = assertInstanceOf(
            Response.NeedsConfirmation::class.java,
            packs.say(text),
            text,
        ).summary.removeSuffix(". לבצע?")
        assertEquals(
            "הודעה: אמא, אני בדרך, ואז הודעה: אבא, אני בדרך",
            asks("תשלחו לאמא ולאבא הודעה שאני בדרך"),
        )
        assertEquals(
            "הודעה: אמא, הגענו, ואז הודעה: אבא, הגענו, ואז הודעה: סבתא רחל, הגענו",
            asks("תשלחי הודעה לאמא ולאבא ולסבתא רחל שהגענו"),
        )
        // No SMS can be sent here, and one message alone then goes to WhatsApp.
        fun one(summary: String) = summary.removeSuffix(", בוואטסאפ")
        assertEquals("הודעה: אמא, נגיע לסבתא ולאבא", one(asks("תשלחו לאמא הודעה שנגיע לסבתא ולאבא")))
        assertEquals("הודעה: אמא ולגיסה, אני בדרך", one(asks("תשלחו לאמא ולגיסה הודעה שאני בדרך")), "one is not known")
    }

    @Test
    fun `how long from now answers when, and an hour said with what to do is the hour`() = runTest {
        val packs = PacksFixture("core.reminders", "core.time.alarms", "core.automation", "core.calls")
        packs.say("תזכירו לי להתקשר לדני")
        packs.say("בעוד שעה")
        assertEquals("reminders.create", packs.tool)
        assertEquals("תזכורת חדשה: להתקשר לדני, היום ב-15:00", packs.read)
        packs.say("תזכירו לי מחר")
        packs.say("להתקשר לדני בעשר")
        assertEquals("תזכורת חדשה: להתקשר לדני, מחר ב-10:00", packs.read)
    }

    @Test
    fun `two hours of a day are two reminders, also as an answer, and one undo takes both back`() = runTest {
        var undone = 0
        val reminders = FakeBuiltin("reminders.create") { BuiltinResult(undo = { undone++ }) }
        val packs = PacksFixture(
            "core.reminders",
            "core.time.alarms",
            "core.automation",
            "core.assistant",
            builtins = listOf(reminders),
        )
        suspend fun sets(text: String, vararg hours: String) {
            reminders.calls.clear()
            assertInstanceOf(Response.Done::class.java, packs.say(text), text)
            assertEquals(hours.toList(), reminders.calls.map { it["when"].toString() }, text)
            assertEquals(setOf("לקחת כדור"), reminders.calls.map { it["text"] }.toSet(), text)
        }
        sets("תזכיר לי כל יום בשמונה בבוקר ובשמונה בערב לקחת כדור", "08:00", "20:00")
        packs.say("בטל")
        assertEquals(2, undone)

        assertInstanceOf(Response.NeedsInput::class.java, packs.say("תזכיר לי כל יום לקחת כדור"))
        sets("בשמונה בבוקר ובשמונה בערב", "08:00", "20:00")
        sets("תזכיר לי פעמיים ביום לקחת כדור", "08:00", "20:00")
        // Three of them, said in any order, by how many, and as an answer.
        val three = arrayOf("08:00", "14:00", "20:00")
        sets("תזכיר לי לקחת כדור כל יום בשמונה, בשתיים ובשמונה", *three)
        sets("תזכיר לי כל יום בשמונה בבוקר, בשתיים בצהריים ובשמונה בערב לקחת כדור", *three)
        sets("תזכיר לי שלוש פעמים ביום לקחת כדור", *three)
        assertInstanceOf(Response.NeedsInput::class.java, packs.say("תזכיר לי כל יום לקחת כדור"))
        sets("בשמונה, בשתיים ובשמונה", *three)
        // One hour with its minutes answers as before.
        assertInstanceOf(Response.NeedsInput::class.java, packs.say("תזכיר לי כל יום לקחת כדור"))
        sets("בשמונה ועשרים", "08:20")
        // The days with the hour, after "מתי להזכיר?".
        assertInstanceOf(Response.NeedsInput::class.java, packs.say("תזכיר לי לקחת כדור"))
        sets("כל יום בשמונה", "08:00")
        assertEquals("reminders.repeat", packs.tool)
    }

    @Test
    fun `a second time that a tool does not take is told, and nothing is set before a yes`() = runTest {
        val reminders = FakeBuiltin("reminders.create")
        val packs = PacksFixture("core.reminders", "core.time.alarms", "core.automation", builtins = listOf(reminders))
        suspend fun tells(text: String, left: String) {
            val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, packs.say(text), text)
            assertTrue("אבל לא את \"$left\"" in asked.summary, asked.summary)
        }
        tells(
            "תזכיר לי כל יום ראשון בשמונה, ביום שני בתשע וביום שלישי בעשר לקחת כדור",
            "ביום שני בתשע\" ואת \"ביום שלישי בעשר",
        )
        tells("תזכיר לי כל יום ראשון בשמונה וביום שני בתשע לקחת כדור", "ביום שני בתשע")
        assertEquals(emptyList<Any>(), reminders.calls)
    }

    /** The answer was only of the flashlight, and "בטל" took back what was done before the request. */
    @Test
    fun `of two things the first is told also when the second fails, and is what is taken back`() = runTest {
        val undone = mutableListOf<String>()
        val reminders = FakeBuiltin("reminders.create") { args ->
            BuiltinResult(undo = { undone += args["text"].toString() })
        }
        val torch = FakeBuiltin("torch.set") { BuiltinResult.fail("no flash") }
        val packs = PacksFixture(
            "core.reminders",
            "core.device",
            "core.automation",
            "core.assistant",
            builtins = listOf(reminders, torch),
        )
        assertInstanceOf(Response.Done::class.java, packs.say("תזכיר לי מחר להתקשר לדני"))
        val failed = assertInstanceOf(
            Response.Failed::class.java,
            packs.say("תזכיר לי מחר לקנות חלב ותדליק את הפנס"),
        )
        val done = checkNotNull(failed.done)
        assertTrue("לקנות חלב" in done && done.endsWith("."), done)
        assertTrue(failed.say.startsWith("$done "), failed.say)
        assertTrue(failed.undoable)
        packs.say("בטל")
        assertEquals(listOf("לקנות חלב"), undone)
        // One thing that fails has nothing before it.
        val alone = assertInstanceOf(Response.Failed::class.java, packs.say("תדליק את הפנס"))
        assertEquals(null, alone.done)
        assertEquals(false, alone.undoable)
    }

    /** "שלוש פעמים ביום" was a reminder of "פעמים ביום" at three. */
    @Test
    fun `how many times is no hour, and what there is no reminder for is told`() = runTest {
        val reminders = FakeBuiltin("reminders.create")
        val packs = PacksFixture("core.reminders", "core.time.alarms", "core.automation", builtins = listOf(reminders))
        for (text in listOf("תזכיר לי ארבע פעמים ביום לקחת כדור", "תזכירי לי להתעמל שלוש פעמים בשבוע")) {
            packs.say(text)
            assertEquals("reminders.other_repeat", packs.tool, text)
        }
        assertInstanceOf(Response.Done::class.java, packs.say("תזכיר לי בשלוש לקחת כדור"))
        assertEquals("2026-12-16T15:00", reminders.calls.single()["when"].toString())
        // The day of the month before a part of the day is a day.
        packs.say("תזכיר לי לשלם ארנונה כל חודש ב-5 בערב")
        assertEquals("reminders.monthly", packs.tool)
    }

    @Test
    fun `two things with an hour each are two reminders`() = runTest {
        val packs = PacksFixture("core.reminders", "core.calls")
        suspend fun read(text: String) = packs.engine.meaning(text).readings.map { it.summary }
        assertEquals(
            listOf("שתי תזכורות: לקנות חלב, להתקשר לאמא, מחר, 08:00, 09:00"),
            read("תזכיר לי מחר לקנות חלב בשמונה ולהתקשר לאמא בתשע"),
        )
        assertEquals(1, read("תזכיר לי מחר לקנות חלב ולהתקשר לאמא בתשע").size)
    }

    @Test
    fun `hours before an event are before its own hour, and days before it are at nine`() = runTest {
        var hour: String? = "14:00"
        val reminders = FakeBuiltin("reminders.create")
        val events = FakeBuiltin("calendar.events") {
            val found = mapOf("time" to hour, "date" to "2026-12-31")
            BuiltinResult(data = mapOf("count" to 1L, "date" to "2026-12-31", "items" to listOf(found)))
        }
        val add = FakeBuiltin("date.add") { args ->
            val said = args["date"].toString().let { if ('T' in it) it else "${it}T00:00" }
            val at = LocalDateTime.parse(said).plusSeconds(args["duration"].toString().toLong())
            BuiltinResult(data = mapOf("date" to at.toLocalDate().toString(), "datetime" to at.toString()))
        }
        val packs = PacksFixture("core.reminders", "core.calendar", builtins = listOf(reminders, events, add))
        suspend fun sets(text: String, vararg times: String) {
            reminders.calls.clear()
            packs.say(text)
            assertEquals(times.toList(), reminders.calls.map { it["when"].toString() }, text)
        }
        sets("תזכיר לי שעתיים לפני הטיסה לצאת", "2026-12-31T12:00")
        sets("תזכיר לי יומיים לפני הטיסה לארוז", "2026-12-29T09:00")
        // One of the whole day has no hour to count from.
        hour = null
        sets("תזכיר לי שעתיים לפני הטיסה לצאת")
        sets("תזכיר לי יומיים לפני הטיסה לארוז", "2026-12-29T09:00")
    }

    @Test
    fun `before an event is cancelled the question says which, and none is asked about when there is none`() = runTest {
        var there = true
        val change = FakeBuiltin("events.change") {
            val event = mapOf("title" to "ישיבת צוות", "when" to "מחר ב-10:00")
            if (there) BuiltinResult(data = event) else BuiltinResult.fail("no such event")
        }
        val packs = PacksFixture("core.calendar", builtins = listOf(change))
        val asked = packs.say("תבטלו את הפגישה מחר")
        assertInstanceOf(Response.NeedsConfirmation::class.java, asked, "$asked")
        assertEquals("ביטול אירוע ביומן: ישיבת צוות, מחר ב-10:00. לבצע?", (asked as Response.NeedsConfirmation).summary)
        there = false
        assertInstanceOf(Response.Failed::class.java, packs.say("תבטלו את הפגישה מחר"))
    }

    @Test
    fun `an automation is not only in the morning and also only in the evening`() = runTest {
        val home = FakeBuiltin("trigger.place") { BuiltinResult(data = mapOf("text" to "בכל פעם שמגיעים הביתה")) }
        val packs = PacksFixture(
            "core.automation",
            "core.automation.device",
            "core.device",
            builtins = listOf(home),
            automations = { true },
        )
        val asked = packs.say("כשאני מגיע הביתה בבוקר ובערב תדליק את הפנס")
        assertInstanceOf(Response.NeedsConfirmation::class.java, asked, "$asked")
        assertTrue("אבל לא את \"בבוקר ובערב\"" in (asked as Response.NeedsConfirmation).summary, asked.summary)
    }

    @Test
    fun `an hour after a thing that said a day is of that day, and near its hour`() = runTest {
        val packs = PacksFixture("core.reminders", "core.calendar", "core.time.alarms", "core.device", "core.calls")
        fun second(text: String, at: String) {
            val step = checkNotNull(packs.parts(text)) { text }.steps.last()
            assertEquals("reminders.create", step.toolId, text)
            assertEquals(at, (step.params.getValue("when") as SlotValue.DateTime).dateTime.toString(), text)
        }
        // It is Wednesday, 14:00: tonight at nine, and tomorrow at nine.
        second("תקבעו פגישה עם דני מחר בעשר ותזכירו לי בתשע לצאת", "2026-12-17T09:00")
        second("תקבעו פגישה עם דני מחר בשמונה בערב ותזכירו לי בשבע לצאת", "2026-12-17T19:00")
        second("תקבעו פגישה עם דני ביום ראשון בעשר, תדליקו את הפנס ותזכירו לי בתשע לצאת", "2026-12-20T09:00")
        second("תשימו שעון למחר בשבע ותזכירו לי בשמונה לקחת כדור", "2026-12-17T08:00")
        second("תזכיר לי מחר לקנות חלב ותזכיר לי בחמש להתקשר לדני", "2026-12-17T17:00")
        second("תזכיר לי מחר בעשר בלילה לכבות את הדוד ותזכיר לי באחת בלילה לישון", "2026-12-18T01:00")
        // A day or a time of its own, a day that is today, and a question about a day change nothing.
        second("תקבעו פגישה עם דני ביום ראשון בעשר ותזכירו לי מחר בתשע להתקשר אליו", "2026-12-17T09:00")
        second("תקבעו פגישה עם דני מחר בעשר ותזכירו לי בעוד שעה להתקשר אליו", "2026-12-16T15:00")
        second("תקבעו פגישה עם דני היום בשמונה בערב ותזכירו לי בשבע לצאת", "2026-12-16T19:00")
        second("מה יש לי מחר ותזכיר לי בתשע לצאת", "2026-12-16T21:00")
    }

    @Test
    fun `two hours with no day are each its next time, as in one reminder`() = runTest {
        val reminders = FakeBuiltin("reminders.create")
        val packs = PacksFixture("core.reminders", "core.calls", builtins = listOf(reminders))
        suspend fun sets(text: String, vararg times: String) {
            reminders.calls.clear()
            packs.say(text)
            assertEquals(times.toList(), reminders.calls.map { it["when"].toString() }, text)
        }
        sets("תזכיר לי לקנות חלב בשמונה ולהתקשר לאמא בתשע", "2026-12-16T20:00", "2026-12-16T21:00")
        sets("תזכיר לי לקחת כדור בשמונה ובתשע", "2026-12-16T20:00", "2026-12-16T21:00")
        sets("תזכיר לי מחר לקנות חלב בשמונה ולהתקשר לאמא בתשע", "2026-12-17T08:00", "2026-12-17T09:00")
    }

    @Test
    fun `what ends by itself is put back once, and nothing older is undone`() = runTest {
        var undone = 0
        val reminders = FakeBuiltin("reminders.create") { BuiltinResult(undo = { undone++ }) }
        val hold = FakeBuiltin("change.hold")
        val ringer = FakeBuiltin("ringer.set")
        val packs = PacksFixture(
            "core.reminders",
            "core.assistant",
            "core.automation",
            "core.device",
            restorable = listOf("ringer.set"),
            builtins = listOf(reminders, hold, ringer),
        )
        for (text in listOf("תשתיק את הטלפון לשעה ותחזיר", "תשתיק את הטלפון עד שש ותחזיר")) {
            assertInstanceOf(Response.Done::class.java, packs.say("תזכיר לי מחר לקנות חלב"))
            assertInstanceOf(Response.Done::class.java, packs.say(text), text)
        }
        assertEquals(2, hold.calls.size)
        // The step would undo the reminder that came before the request.
        assertInstanceOf(Response.Failed::class.java, packs.say("תזכיר לי מחר להתקשר לדני ותבטל"))
        assertEquals(0, undone)
    }
}
