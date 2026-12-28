package io.github.efrul.ozersheli.engine

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** "תודיע לי" and "תגיד לי" with nothing to say but what happened. */
class TellingTest {
    private var connected = true

    private val packs = PacksFixture(
        "core.automation",
        "core.automation.device",
        "core.device",
        "core.messages",
        "core.notifications",
        "core.reminders",
        builtins = listOf(
            tells("trigger.battery.below", "כשהסוללה יורדת ל-20%"),
            tells("trigger.wifi", "כשהטלפון מתחבר לוויפי"),
            tells("trigger.message", "כשמגיעה הודעה מדנה"),
            tells("condition.headphones", "כשאוזניות מחוברות"),
        ),
    )

    private fun tells(name: String, text: String) = object : Builtin {
        override val id = name

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext) = BuiltinResult(
            data =
            mapOf("watch" to "phone", "text" to text) +
                if (context.dryRun) emptyMap() else mapOf("value" to connected),
        )
    }

    private suspend fun steps(text: String): List<String> =
        requireNotNull(packs.engine.draft(text)) { "not an automation: $text" }.steps.map { step ->
            step.step.call + step.step.args["text"]?.let { " $it" }.orEmpty()
        }

    @Test
    fun `it tells what the trigger waited for`() = runTest {
        for (text in listOf(
            "תודיע לי כשהסוללה מתחת לעשרים אחוז",
            "כשהסוללה מתחת לעשרים אחוז תגיד לי",
            "תשלח לי התראה כשהסוללה מתחת לעשרים אחוז",
            "תתריע לי אם הסוללה יורדת מתחת לעשרים אחוז",
        )) {
            assertEquals(listOf("""notify.show "הסוללה יורדת ל-20%""""), steps(text), text)
        }
        val asked = packs.say("תודיע לי כשהסוללה מתחת לעשרים אחוז") as Response.NeedsConfirmation
        assertTrue(asked.summary.contains("הסוללה יורדת ל-20%"), asked.summary)
        assertEquals(listOf("""notify.show "לחבר מטען""""), steps("כשהסוללה חלשה תשלח לי התראה לחבר מטען"))
    }

    @Test
    fun `a message is on the screen already, and is read aloud`() = runTest {
        assertEquals(listOf("notifications.aloud"), steps("כשמגיעה הודעה מדנה תגיד לי"))
    }

    @Test
    fun `to be told if something is so waits for it, and to say whether it is so answers`() = runTest {
        assertEquals(listOf("""notify.show "הטלפון מתחבר לוויפי""""), stepsOfAsked("תודיע לי אם אני מחובר לוויפי"))
        assertEquals(Response.Done("כן, אוזניות מחוברות."), packs.say("תגיד לי אם האוזניות מחוברות"))
        connected = false
        assertEquals(Response.Done("לא."), packs.say("תגיד לי אם האוזניות מחוברות"))
        assertEquals(Response.Done("כן."), packs.say("תגיד לי אם האוזניות לא מחוברות"))
    }

    private suspend fun stepsOfAsked(text: String): List<String> {
        assertTrue(packs.say(text) is Response.NeedsConfirmation, text)
        return steps(text)
    }

    @Test
    fun `by itself, or at an hour, there is nothing to tell`() = runTest {
        for (text in listOf("תודיע לי", "תגיד לי")) {
            assertTrue(packs.engine.meaning(text).readings.none { it.toolId.startsWith("notify.") }, text)
        }
        assertNull(packs.engine.draft("כל יום בשבע תודיע לי"))
    }
}
