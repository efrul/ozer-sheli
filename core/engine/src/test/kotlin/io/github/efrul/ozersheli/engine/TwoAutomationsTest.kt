package io.github.efrul.ozersheli.engine

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Two automations in one request (docs/platform/automation.md §3.1). */
class TwoAutomationsTest {
    private val saved = mutableListOf<Plan>()
    private var room = Int.MAX_VALUE

    private val packs = PacksFixture(
        "core.automation",
        "core.automation.device",
        "core.device",
        "core.reminders",
        restorable = listOf("ringer.set", "volume.adjust"),
        builtins = listOf(
            "trigger.place",
            "trigger.headphones",
            "trigger.zmanim",
            "condition.time.between",
        ).map(::Event),
        automations = object : AutomationSink {
            override suspend fun save(plan: Plan): Boolean = (saved.size < room).also { if (it) saved += plan }
        },
    )

    /** Says that it waits for its state, which "disconnected" and leaving have no end of. */
    private class Event(override val id: String) : Builtin {
        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            val state = args["state"] ?: args["event"]
            val end = mapOf("state" to "ended", "text" to "כשזה נגמר").takeIf { state in listOf("arrive", "connected") }
            return BuiltinResult(data = mapOf("watch" to id, "text" to "כש-$state", "end" to end))
        }
    }

    private suspend fun save(text: String): Response {
        saved.clear()
        val asked = packs.say(text)
        assertTrue(asked is Response.NeedsConfirmation, "$text: $asked")
        assertTrue((asked as Response.NeedsConfirmation).summary.startsWith("לשמור שתי אוטומציות?"), asked.summary)
        assertNull(packs.engine.toEdit(asked.token), "two are not edited as one")
        return packs.engine.confirm(asked.token)
    }

    private fun triggers() = saved.map { it.trigger!!.call }

    @Test
    fun `leaving and coming back are saved together, after one question`() = runTest {
        val requests = listOf(
            "תכבה את הוויפי כשאני יוצא מהבית ותדליק אותו כשאני חוזר",
            "כשאני יוצא מהבית תכבה את הוויפי וכשאני חוזר תדליק אותו",
            "כשאני יוצא מהבית תכבה את הוויפי, וכשאני מגיע הביתה תדליק את הוויפי",
        )
        for (text in requests) {
            assertTrue(save(text) is Response.Done, text)
            assertEquals(listOf("trigger.place.leave", "trigger.place.arrive"), triggers(), text)
            assertEquals(listOf(""""home"""", """"home""""), saved.map { it.trigger!!.args["place"].toString() }, text)
            assertEquals(
                listOf(""""off"""", """"on""""),
                saved.map {
                    it.steps.single().args["state"].toString()
                },
                text,
            )
        }
    }

    @Test
    fun `one that starts at either of two is saved for each of them`() = runTest {
        suspend fun either(text: String, param: String, vararg values: String) {
            assertTrue(save(text) is Response.Done, text)
            assertEquals(values.map { "\"$it\"" }, saved.map { it.trigger!!.args[param].toString() }, text)
            assertEquals(1, saved.map { plan -> plan.steps.map { it.call to it.args } }.distinct().size, text)
        }
        either("כשאני מגיע הביתה או לעבודה תדליק את הוויפי", "place", "home", "work")
        either("תעבירו לשקט כשאני בבית או בעבודה", "place", "home", "work")
        // What goes back in one does in each of the two, and the question says so.
        val silent = packs.say("כשאני בעבודה או בבית תעבירו לשקט") as Response.NeedsConfirmation
        assertEquals(2, silent.summary.split("להחזיר למה שהיה").size - 1, silent.summary)
        save("כשאני בעבודה או בבית הכנסת תעבירו לשקט")
        assertEquals(listOf("trigger.place.arrive", "trigger.place.new"), triggers())
        assertEquals(""""בית הכנסת"""", saved.last().trigger!!.args["name"].toString())
        save("כשהאוזניות מתחברות או כשאני מגיע לעבודה תעביר לשקט")
        assertEquals(listOf("trigger.headphones", "trigger.place.arrive"), triggers())
        // Not both in the morning and in the evening, which is never.
        save("כשאני מגיע הביתה בבוקר או בערב תדליק את הפנס")
        assertEquals(listOf(1, 1), saved.map { it.conditions!!.calls().size })
        assertEquals(2, saved.map { it.conditions }.distinct().size)
    }

    @Test
    fun `what does not go back after Shabbat is done as it starts`() = runTest {
        for (text in listOf("כשנכנסת שבת או חג תכבה את הוויפי", "בשבת תכבה את הוויפי")) {
            val asked = packs.say(text) as Response.NeedsConfirmation
            assertTrue(asked.summary.startsWith("לשמור אוטומציה?"), asked.summary)
            assertTrue("candle_lighting: הדלקה וכיבוי" in asked.summary, asked.summary)
        }
    }

    @Test
    fun `an or that is in what is done is no second automation`() = runTest {
        for (text in listOf("כשאני מגיע הביתה תזכיר לי לקנות חלב או לחם", "כשנכנסת שבת או חג תעביר לשקט")) {
            val asked = packs.say(text) as Response.NeedsConfirmation
            assertTrue(asked.summary.startsWith("לשמור אוטומציה?"), asked.summary)
        }
    }

    @Test
    fun `what is said of the second is by the first`() = runTest {
        save("כשאני בעבודה תשתיק את הטלפון וכשאני יוצא תגביר את הווליום")
        assertEquals(listOf("trigger.place.arrive", "trigger.place.leave"), triggers())
        save("כשאני מחברת אוזניות תנגני מוזיקה וכשאני מנתקת תעצרי")
        assertEquals(
            listOf(""""connected"""", """"disconnected""""),
            saved.map { it.trigger!!.args["state"].toString() },
        )
        save("כשנכנסת שבת תשתיק את הטלפון וכשיוצאת שבת תעביר לצלצול")
        assertEquals(
            listOf(""""candle_lighting"""", """"havdalah""""),
            saved.map { it.trigger!!.args["event"].toString() },
        )
    }

    @Test
    fun `when only the first is saved, the answer says so`() = runTest {
        room = 1
        val answer = save("כשאני יוצא מהבית תכבה את הוויפי וכשאני חוזר תדליק אותו")
        assertTrue(answer is Response.Failed && "רק את הראשונה" in answer.say, "$answer")
        assertEquals(1, saved.size)
    }

    @Test
    fun `one automation stays one`() {
        assertEquals(emptyList<Any>(), TwoAutomations.halves("כשאני מגיע הביתה תדליק וויפי ותכבה בלוטוס"))
        assertEquals(emptyList<Any>(), TwoAutomations.halves("תזכיר לי לקנות עוף כשר כשאני בסופר"))
        assertTrue(TwoAutomations.isOnlyBack("כשאני יוצא"))
        assertTrue(!TwoAutomations.isOnlyBack("כשאני יוצא מהעבודה"))
    }
}
