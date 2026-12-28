package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.ToolInvoker
import io.github.efrul.ozersheli.engine.ToolOutcome
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.LocalDateTime

/** When the reminders come that the packs count from an event of the calendar or from a holiday. */
class ReminderPacksTest {
    private class Fake(override val id: String, private val answer: (Map<String, Any?>) -> Map<String, Any?>) :
        Builtin {
        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext) =
            BuiltinResult(data = answer(args))
    }

    private var found = mapOf<String, Any?>()
    private val created = mutableListOf<Pair<Any?, Any?>>()
    private val builtins = PureBuiltins.all() +
        Fake("calendar.events") { found } +
        Fake("reminders.create") { args ->
            created += args["text"] to args["when"]
            mapOf("date" to args["when"].toString().take(DATE), "time" to args["when"].toString().takeLast(HOUR))
        }
    private val invoker = ToolInvoker(
        SkillRegistry.build(
            listOf("core.reminders", "core.calendar", "core.hebcal")
                .map { InstalledPack(PackLoader.load(Path.of("../../skills", it)).pack!!) },
            builtins = PureBuiltins.catalog,
        ),
        builtins.associateBy { it.id },
        object : IntentLauncher {
            override suspend fun launch(intent: ResolvedIntent) = LaunchResult.NoHandler
        },
    )

    private suspend fun run(tool: String, vararg args: Pair<String, Any?>): ToolOutcome {
        created.clear()
        return invoker.invoke(tool, args.toMap(), BuiltinContext(LocalDateTime.of(2026, 12, 16, 14, 0)))
    }

    private fun event(title: String, time: String?) = mapOf(
        "count" to 1L,
        "reminders" to 0L,
        "date" to "2026-12-24",
        "items" to listOf(mapOf("title" to title, "time" to time)),
    )

    @Test
    fun `hours before an event are counted from its hour, and days from its date`() = runTest {
        found = event("פגישה עם משה", "16:30")
        run("reminders.before_event", "text" to "להתקשר לדוד", "what" to "פגישה", "before" to 3600L, "at" to "09:00")
        assertEquals(listOf("להתקשר לדוד" to "2026-12-24T15:30"), created)
        run("reminders.before_event", "text" to "לקנות מתנה", "what" to "פגישה", "before" to 172_800L, "at" to "09:00")
        assertEquals(listOf("לקנות מתנה" to "2026-12-22T09:00"), created)
    }

    @Test
    fun `a reminder of the event itself says its name`() = runTest {
        found = event("פגישה עם דנה", "10:00")
        assertTrue(run("reminders.event", "what" to "פגישה", "before" to 1800L).ok)
        assertEquals(listOf("פגישה עם דנה" to "2026-12-24T09:30"), created)
        found = event("חתונה", null)
        assertFalse(run("reminders.event", "what" to "חתונה", "before" to 1800L).ok)
        assertEquals(emptyList<Any>(), created)
    }

    @Test
    fun `before a holiday, on its eve and on its day`() = runTest {
        run("reminders.before_holiday", "text" to "מצות", "event" to "pesach", "before" to 604_800L, "at" to "09:00")
        assertEquals(listOf("מצות" to "2027-04-15T09:00"), created)
        run("reminders.on_holiday", "text" to "חמץ", "event" to "pesach", "part" to "eve", "at" to "08:00")
        assertEquals(listOf("חמץ" to "2027-04-21T08:00"), created)
        run("reminders.on_holiday", "text" to "אורחים", "event" to "pesach", "at" to "12:00")
        assertEquals(listOf("אורחים" to "2027-04-22T12:00"), created)
    }

    private companion object {
        const val DATE = 10
        const val HOUR = 5
    }
}
