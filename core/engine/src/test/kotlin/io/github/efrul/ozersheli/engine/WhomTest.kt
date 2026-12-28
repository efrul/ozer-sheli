package io.github.efrul.ozersheli.engine

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** "לה" and "תעיר אותי" in an automation: whom its trigger names, and a waking when it runs. */
class WhomTest {
    private val packs = PacksFixture(
        "core.automation",
        "core.automation.device",
        "core.messages",
        "core.notifications",
        "core.calls",
        "core.time.alarms",
        "core.device",
    )

    /** The calls of the automation that [text] says, its trigger first. */
    private suspend fun calls(text: String): List<PlanCall> =
        packs.engine.draft(text)!!.let { draft -> listOfNotNull(draft.trigger) + draft.steps.map { it.step.call() } }

    private fun PlanStep.call() = PlanCall(call, args)

    private fun PlanCall.whom(param: String) = args.getValue(param).toString()

    @Test
    fun `a word that points at a person is the person of the trigger`() = runTest {
        val (missed, message) = calls("כשאמא מתקשרת ולא עניתי תשלח לה הודעה שאני חוזר בקרוב")
        assertEquals("trigger.call.over", missed.call)
        assertEquals("""{"query":"אמא"}""", message.whom("contact"))
        assertEquals(""""אני חוזר בקרוב"""", message.whom("text"))
        assertEquals(""""דני"""", calls("כשדני שולח הודעה תענה לו שאני נוהג")[1].whom("from"))
        assertEquals("""{"query":"דני"}""", calls("כשדני שולח הודעה תתקשר אליו")[1].whom("contact"))
    }

    @Test
    fun `without a name it is whoever the event is from`() = runTest {
        assertEquals(""""{trigger.from}"""", calls("כשמגיעה הודעה תענה לו שאני נוהג")[1].whom("from"))
        val message = calls("כשמתקשרים אליי תשלח לו הודעה שאני בפגישה")[1]
        assertEquals("""{"query":"{trigger.from}"}""", message.whom("contact"))
    }

    @Test
    fun `whoever it is, is no name to wait for`() = runTest {
        val (call, message) = calls("כשמישהו מתקשר תשלח לו שאני עסוק")
        assertEquals("trigger.call.incoming", call.call)
        assertEquals(emptyMap<String, Any>(), call.args.filterKeys { it == "from" || it == "caller" })
        assertEquals("""{"query":"{trigger.from}"}""", message.whom("contact"))
        val (_, answer) = calls("כשמישהו שולח הודעה תענה לו שאני נוהג")
        assertEquals(""""{trigger.from}"""", answer.whom("from"))
    }

    @Test
    fun `waking is a step of an automation, and by itself asks for an hour`() = runTest {
        assertEquals(
            listOf("trigger.time.at", "alarm.wake"),
            calls("תעיר אותי כל יום בשבע אם זה לא חג").map { it.call },
        )
        assertEquals("alarm.wake", packs.engine.step("תעיר אותי")?.step?.call)
        assertEquals("alarm.set", packs.engine.meaning("תעיר אותי").readings.first().toolId)
        assertTrue(packs.engine.meaning("תעיר אותי בשבע ותדליק את הפנס").readings.none { it.toolId == "alarm.wake" })
        assertTrue(packs.engine.meaning("תדליק את הפנס ותעיר אותי").readings.none { it.toolId == "alarm.wake" })
    }
}
