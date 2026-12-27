package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.engine.AutomationRun
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.FireOutcome
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.PlanKind
import io.github.efrul.ozersheli.engine.PlanStep
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime

/**
 * The saved automations by voice: the "pause all automations" switch (`automations.pause`, `automations.resume`), what
 * is saved (`automations.list`), and running one now by its name (`automations.run`, the manual trigger).
 */
class AutomationsBuiltinsTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-20T18:00"))
    private val dryRun = context.copy(dryRun = true)

    private var paused = false
    private val sets = mutableListOf<Boolean>()
    private val pause = AutomationsPause(true, { paused }, {
        paused = it
        sets += it
    })
    private val resume = AutomationsPause(false, { paused }, {
        paused = it
        sets += it
    })

    private fun automation(id: String, title: String, name: String? = null, enabled: Boolean = true) = SavedAutomation(
        id = id,
        title = title,
        plan = "{}",
        enabled = enabled,
        createdAt = 0,
        updatedAt = 0,
        name = name,
    )

    private val morning = automation("a1", "כל יום ב-07:00: פנס: תדליק", name = "בוקר טוב")
    private val night = automation("a2", "כל יום ב-23:00: מצב שקט: תפעיל", name = "לילה", enabled = false)
    private val charger = automation("a3", "כשמחברים מטען: בהירות: תוריד")
    private val saved = mutableListOf(morning, night, charger)

    private val runs = mutableListOf<String>()
    private var outcome = FireOutcome.MANUAL
    private var runNow: suspend (String) -> AutomationRun? = { id ->
        runs += id
        AutomationRun(
            id,
            Instant.EPOCH,
            outcome,
            say = "הדלקתי את הפנס.",
            error = "torch busy".takeIf {
                outcome !=
                    FireOutcome.MANUAL
            },
        )
    }
    private val run = AutomationsRun({ saved.toList() }, { runNow(it) })

    @Test
    fun `pause turns the switch on, says so, and undo turns it back`() = runTest {
        val result = pause.invoke(emptyMap(), context)
        assertTrue(paused)
        assertEquals(true, result.data["paused"])
        assertEquals(true, result.data["changed"])
        assertEquals("השהיתי את כל האוטומציות.", result.data["text"])
        checkNotNull(result.undo).invoke()
        assertEquals(false, paused)

        paused = true
        sets.clear()
        val again = pause.invoke(emptyMap(), context)
        assertEquals(false, again.data["changed"])
        assertEquals("האוטומציות כבר מושהות.", again.data["text"])
        assertNull("nothing changed, so there is nothing to undo", again.undo)
        assertEquals(emptyList<Boolean>(), sets)
    }

    @Test
    fun `resume turns the switch off, and a dry run changes nothing`() = runTest {
        paused = true
        val dry = resume.invoke(emptyMap(), dryRun)
        assertEquals("חידשתי את כל האוטומציות.", dry.data["text"])
        assertTrue("a dry run does not touch the switch", paused)

        val result = resume.invoke(emptyMap(), context)
        assertEquals(false, paused)
        assertEquals(false, result.data["paused"])
        checkNotNull(result.undo).invoke()
        assertTrue(paused)

        paused = false
        assertEquals("האוטומציות לא מושהות.", resume.invoke(emptyMap(), context).data["text"])
    }

    @Test
    fun `list says how many there are, how many are on, and their names`() = runTest {
        val list = AutomationsList({ saved.toList() }, { paused })
        val result = list.invoke(emptyMap(), context)
        assertEquals(3L, result.data["count"])
        assertEquals(2L, result.data["active"])
        assertEquals(false, result.data["paused"])
        assertEquals(listOf("בוקר טוב", "לילה", "כשמחברים מטען: בהירות: תוריד"), result.data["items"])
        assertEquals(
            "יש 3 אוטומציות, 2 מהן פעילות: בוקר טוב; לילה; כשמחברים מטען: בהירות: תוריד.",
            result.data["text"],
        )

        paused = true
        assertEquals(true, list.invoke(emptyMap(), context).data["paused"])
        assertTrue(
            (list.invoke(emptyMap(), context).data["text"] as String).startsWith("יש 3 אוטומציות, וכולן מושהות עכשיו:"),
        )

        saved.clear()
        assertEquals("אין עדיין אוטומציות שמורות.", list.invoke(emptyMap(), context).data["text"])
        assertEquals(0L, list.invoke(emptyMap(), context).data["count"])
    }

    @Test
    fun `delete takes away the one that is called so, and undo puts it back`() = runTest {
        val delete = AutomationsDelete({ saved.toList() }, { id -> saved.removeAll { it.id == id } }, { saved += it })
        assertEquals(false, delete.invoke(mapOf("name" to "בוקר טוב"), dryRun).data["deleted"])
        assertEquals(3, saved.size)

        val done = delete.invoke(mapOf("name" to "האוטומציה של הבוקר"), context)
        assertEquals("מחקתי את האוטומציה \"בוקר טוב\".", done.data["text"])
        assertEquals(listOf(night, charger), saved)
        checkNotNull(done.undo).invoke()
        assertEquals(setOf(morning, night, charger), saved.toSet())

        assertEquals("automations.delete: not_found", delete.invoke(mapOf("name" to "חתונה"), context).error)
        saved += automation("a4", "כל יום ב-08:00: פנס: תדליק", name = "בוקר טוב")
        val many = delete.invoke(mapOf("name" to "בוקר טוב"), context)
        assertEquals(false, many.data["deleted"])
        assertEquals("nothing goes when it is not clear which", 4, saved.size)
    }

    @Test
    fun `the summary counts in Hebrew and shows five at most`() {
        assertEquals("יש אוטומציה אחת, והיא פעילה: בוקר טוב.", AutomationNames.summary(listOf(morning), paused = false))
        assertEquals("יש אוטומציה אחת, והיא כבויה: לילה.", AutomationNames.summary(listOf(night), paused = false))
        assertEquals(
            "יש שתי אוטומציות, אחת מהן פעילה: בוקר טוב; לילה.",
            AutomationNames.summary(listOf(morning, night), paused = false),
        )
        val seven = (1..7).map { automation("x$it", "כלל $it", name = "אוטומציה $it", enabled = false) }
        assertEquals(
            "יש 7 אוטומציות, וכולן כבויות: אוטומציה 1; אוטומציה 2; אוטומציה 3; אוטומציה 4; אוטומציה 5; ועוד 2.",
            AutomationNames.summary(seven, paused = false),
        )
        assertTrue(AutomationNames.summary(seven.take(6), paused = false).endsWith("; ועוד אחת."))
    }

    /** A command of the user's own: an automation that waits for [phrases] to be said. */
    private fun command(id: String, vararg phrases: String, enabled: Boolean = true) =
        automation(id, "כשאומרים \"${phrases.first()}\": פנס: תכבה", enabled = enabled).copy(
            triggerTool = SaidCommands.TOOL,
            plan = PlanJson.encode(
                Plan(
                    steps = listOf(PlanStep("s1", "torch.set", mapOf("state" to JsonPrimitive("off")))),
                    kind = PlanKind.AUTOMATION,
                    trigger = SaidCommands.trigger(phrases.toList()),
                ),
            ),
        )

    @Test
    fun `the user's own commands are listed apart, by the words that run them, and are never paused`() = runTest {
        val list = AutomationsList({ saved.toList() }, { paused })
        val commands = mapOf("commands" to true)
        assertEquals(
            "אין עדיין פקודות. אפשר לומר למשל: \"כשאני אומר לילה טוב תכבו את הפנס\".",
            list.invoke(commands, context).data["text"],
        )

        saved += command("c1", "לילה טוב", "הולכים לישון")
        saved += command("c2", "אנחנו יוצאים", enabled = false)
        paused = true
        val result = list.invoke(commands, context)
        assertEquals(listOf("לילה טוב", "אנחנו יוצאים"), result.data["items"])
        assertEquals(false, result.data["paused"])
        assertEquals("יש שתי פקודות, אחת מהן פעילה: לילה טוב; אנחנו יוצאים.", result.data["text"])
        assertEquals("and are no automations", 3L, list.invoke(emptyMap(), context).data["count"])
    }

    @Test
    fun `a command runs by any of its words, and is called a command`() = runTest {
        saved += command("c1", "לילה טוב", "הולכים לישון")
        for (query in listOf("הפקודה לילה טוב", "הולכים לישון")) {
            val result = run.invoke(mapOf("name" to query), context)
            assertEquals(query, "הרצתי את הפקודה \"לילה טוב\". הדלקתי את הפנס.", result.data["text"])
        }
        assertEquals(listOf("c1", "c1"), runs)
    }

    @Test
    fun `a name is found with or without the article and the word automation`() {
        val all = saved.toList()
        for (query in listOf("בוקר טוב", "האוטומציה בוקר טוב", "אוטומציה בשם הבוקר טוב", "עכשיו את בוקר טוב")) {
            assertEquals(query, AutomationNames.Found.One(morning), AutomationNames.find(query, all))
        }
        // A part of the name, then the automation in words.
        assertEquals(AutomationNames.Found.One(morning), AutomationNames.find("הבוקר", all))
        assertEquals(AutomationNames.Found.One(charger), AutomationNames.find("של המטען", all))
        assertEquals(AutomationNames.Found.None, AutomationNames.find("ערב", all))
        assertEquals(AutomationNames.Found.None, AutomationNames.find("האוטומציה", all))
    }

    @Test
    fun `the same words win over a longer name, and two names that both fit are asked about`() {
        val short = automation("b1", "כל יום ב-06:00: פנס: תדליק", name = "בוקר")
        val other = automation("b2", "כל יום ב-08:00: מוזיקה: תנגן", name = "בוקר שבת")
        assertEquals(AutomationNames.Found.One(short), AutomationNames.find("בוקר", listOf(morning, short, other)))
        assertEquals(
            AutomationNames.Found.Many(listOf("בוקר טוב", "בוקר שבת")),
            AutomationNames.find("בוקר", listOf(morning, other)),
        )
    }

    @Test
    fun `run runs the automation it names now and says what its steps said`() = runTest {
        val result = run.invoke(mapOf("name" to "האוטומציה בוקר טוב"), context)
        assertEquals(listOf("a1"), runs)
        assertEquals(true, result.data["ran"])
        assertEquals("a1", result.data["id"])
        assertEquals("בוקר טוב", result.data["name"])
        assertEquals("הרצתי את האוטומציה \"בוקר טוב\". הדלקתי את הפנס.", result.data["text"])

        // A dry run finds it and runs nothing.
        val dry = run.invoke(mapOf("name" to "בוקר טוב"), dryRun)
        assertEquals(false, dry.data["ran"])
        assertEquals(listOf("a1"), runs)
    }

    @Test
    fun `several automations with the name run none and say which`() = runTest {
        saved += automation("a4", "כל יום ב-08:00: מוזיקה: תנגן", name = "בוקר שבת")
        val result = run.invoke(mapOf("name" to "בוקר"), context)
        assertEquals(false, result.data["ran"])
        assertEquals(
            "יש כמה אוטומציות כאלה: בוקר טוב; בוקר שבת. איזו להפעיל? אפשר לומר את השם המלא.",
            result.data["text"],
        )
        assertEquals(emptyList<String>(), runs)
    }

    @Test
    fun `no such automation, a failed step, or no name fails`() = runTest {
        assertEquals("automations.run: not_found", run.invoke(mapOf("name" to "ערב"), context).error)
        outcome = FireOutcome.MANUAL_FAILED
        assertEquals("automations.run: failed: torch busy", run.invoke(mapOf("name" to "בוקר טוב"), context).error)
        assertEquals("missing name", run.invoke(emptyMap(), context).error)
        // Deleted between finding it and running it.
        runNow = { null }
        assertEquals("automations.run: not_found", run.invoke(mapOf("name" to "בוקר טוב"), context).error)
    }

    @Test
    fun `an automation that runs itself stops at once`() = runTest {
        var inner: String? = null
        runNow = { id ->
            runs += id
            // The steps of "בוקר טוב" say "תפעיל את האוטומציה בוקר טוב".
            inner = run.invoke(mapOf("name" to "בוקר טוב"), context).error
            AutomationRun(id, Instant.EPOCH, FireOutcome.MANUAL)
        }
        val result = run.invoke(mapOf("name" to "בוקר טוב"), context)
        assertEquals("automations.run: nested", inner)
        assertEquals(listOf("a1"), runs)
        assertEquals("הרצתי את האוטומציה \"בוקר טוב\".", result.data["text"])
    }
}
