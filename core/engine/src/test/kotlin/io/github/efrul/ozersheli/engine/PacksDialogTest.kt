package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.Known
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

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
    fun `two things with an hour each are two reminders`() = runTest {
        val packs = PacksFixture("core.reminders", "core.calls")
        suspend fun read(text: String) = packs.engine.meaning(text).readings.map { it.summary }
        assertEquals(
            listOf("שתי תזכורות: לקנות חלב, להתקשר לאמא, מחר, 08:00, 09:00"),
            read("תזכיר לי מחר לקנות חלב בשמונה ולהתקשר לאמא בתשע"),
        )
        assertEquals(1, read("תזכיר לי מחר לקנות חלב ולהתקשר לאמא בתשע").size)
    }
}
