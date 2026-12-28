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
        builtins = listOf("trigger.place", "trigger.headphones", "trigger.zmanim").map(::Event),
        automations = object : AutomationSink {
            override suspend fun save(plan: Plan): Boolean = (saved.size < room).also { if (it) saved += plan }
        },
    )

    /** Says that it waits for its state, which "disconnected" and leaving have no end of. */
    private class Event(override val id: String) : Builtin {
        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            val state = args["state"] ?: args["event"]
            return BuiltinResult(data = mapOf("watch" to id, "text" to "כש-$state"))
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
