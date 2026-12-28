package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path

/**
 * What `core.minyan` does after it asked for the next minyan: the way to the synagogue, and a search on the map only when
 * none that was saved is near (ADR-0024).
 */
class MinyanPackTest {
    private var next = mapOf<String, Any?>()
    private var asked = mapOf<String, Any?>()
    private val reminders = mutableListOf<String>()
    private val builtins = listOf(
        FakeBuiltin("location.here") {
            BuiltinResult(data = mapOf("lat" to "31.77421", "lon" to "35.21763", "text" to "המיקום: ירושלים."))
        },
        FakeBuiltin("assistant.say") { BuiltinResult(data = mapOf("nothing" to true)) },
        FakeBuiltin("reminders.create") { args ->
            reminders += args["text"] as String
            BuiltinResult()
        },
        FakeBuiltin("minyanim.times") { BuiltinResult(data = next) },
        FakeBuiltin("minyanim.next") { args ->
            asked = args
            BuiltinResult(data = next)
        },
    )
    private val launcher = RecordingLauncher()
    private val registry = SkillRegistry.build(
        listOf("core.minyan", "core.navigation")
            .map { InstalledPack(PackLoader.load(Path.of("../../skills", it)).pack!!) },
        builtins = EngineFixtures.specs,
    )
    private val invoker = ToolInvoker(
        registry = registry,
        builtins = builtins.associateBy { it.id },
        launcher = launcher,
        capabilities = Apps(setOf("com.waze")),
    )

    private suspend fun run(tool: String, vararg args: Pair<String, Any?>) =
        invoker.invoke(tool, args.toMap(), BuiltinContext(EngineFixtures.NOW))

    @Test
    fun `the way to the next minyan is to its synagogue, and there is none without one`() = runTest {
        next = mapOf("count" to 1L, "text" to "מנחה הקרובה.", "place" to "בית הכנסת אוהל משה")
        run("minyan.navigate", "prayer" to "mincha").let { assertTrue(it.ok, it.toString()) }
        assertEquals("mincha", asked["prayer"])
        assertTrue(launcher.launched.single().data!!.startsWith("https://waze.com/ul?q="))
        launcher.launched.clear()
        next = mapOf("count" to 0L, "text" to "אין.", "none" to "empty")
        run("minyan.navigate").let { assertTrue(it.ok, it.toString()) }
        assertEquals(0, launcher.launched.size)
    }

    @Test
    fun `near the phone the map is opened only when nothing that was saved is near`() = runTest {
        next = mapOf("count" to 1L, "text" to "הכי קרוב: מנחה.")
        run("minyan.nearby").let { assertTrue(it.ok, it.toString()) }
        assertEquals("31.77421" to "35.21763", asked["lat"].toString() to asked["lon"].toString())
        assertEquals(0, launcher.launched.size)
        next = mapOf("count" to 0L, "text" to "אין.", "none" to "near")
        run("minyan.nearby").let { assertTrue(it.ok, it.toString()) }
        assertTrue(launcher.launched.single().data!!.startsWith("geo:0,0?q="))
    }

    @Test
    fun `a reminder before it is kept only when there is one, and otherwise it is said why`() = runTest {
        next = mapOf(
            "count" to 1L,
            "prayerName" to "מנחה",
            "where" to "באוהל משה",
            "time" to "13:15",
            "remindAt" to "2026-12-16T13:00",
            "remindText" to "כיוונתי תזכורת.",
        )
        assertEquals("כיוונתי תזכורת.", run("minyan.remind").say)
        assertEquals(listOf("מנחה באוהל משה ב-13:15"), reminders)
        next = mapOf("count" to 0L, "text" to "עוד לא שמורים מניינים.", "remindText" to "עוד לא שמורים מניינים.")
        assertEquals("עוד לא שמורים מניינים.", run("minyan.remind").say)
        assertEquals(1, reminders.size)
    }

    @Test
    fun `the times are shared as they are said, and nothing is shared without any`() = runTest {
        next = mapOf("count" to 1L, "text" to "זמני התפילות באוהל משה:\nמנחה: כל יום ב-13:15")
        run("minyan.share").let { assertTrue(it.ok, it.toString()) }
        assertEquals("android.intent.action.SEND", launcher.launched.single().action)
        launcher.launched.clear()
        next = mapOf("count" to 0L, "text" to "עוד לא שמורים מניינים.")
        run("minyan.share").let { assertTrue(it.ok, it.toString()) }
        assertEquals(0, launcher.launched.size)
    }

    @Test
    fun `waking before a prayer rings at its own time, and not at all without one`() = runTest {
        next = mapOf(
            "count" to 1L,
            "prayerName" to "שחרית",
            "where" to "באוהל משה",
            "time" to "06:30",
            "remindAt" to "2026-12-17T05:45",
            "wakeText" to "כיוונתי השכמה.",
        )
        run("minyan.wake", "prayer" to "shacharit").let { assertTrue(it.ok, it.toString()) }
        assertEquals("2700", asked["before"].toString())
        assertEquals(listOf("שחרית באוהל משה ב-06:30"), reminders)
        next = mapOf("count" to 0L, "wakeText" to "עוד לא שמורים מניינים.")
        run("minyan.wake").let { assertTrue(it.ok, it.toString()) }
        assertEquals(1, reminders.size)
    }

    @Test
    fun `an action that found nothing to do is not said to be done`() = runTest {
        val engine = DefaultAssistantEngine(
            TableRecognizer(mapOf("קח אותי למניין הקרוב" to listOf(interpretation("minyan.navigate")))),
            registry,
            builtins,
            launcher,
        )
        suspend fun card() = assertInstanceOf(
            Response.Done::class.java,
            engine.handle(Request("קח אותי למניין הקרוב", now = EngineFixtures.NOW)),
        ).card!!
        next = mapOf("count" to 1L, "text" to "המניין הקרוב: מנחה.", "place" to "בית הכנסת אוהל משה")
        assertTrue(card().done)
        next = mapOf("count" to 0L, "text" to "עוד לא שמורים מניינים.")
        assertFalse(card().done)
    }
}
