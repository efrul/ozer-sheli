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
    private val queries = mutableListOf<Map<String, Any?>>()
    private var answers: (Map<String, Any?>) -> BuiltinResult = { BuiltinResult.fail("app.query: internal") }
    private val reminders = mutableListOf<String>()
    private var saved = BuiltinResult.fail("places.saved: none")
    private val builtins = listOf(
        FakeBuiltin("location.here") {
            BuiltinResult(
                data = mapOf(
                    "lat" to "31.77421",
                    "lon" to "35.21763",
                    "latitude" to 31.774212,
                    "longitude" to 35.217634,
                    "text" to "המיקום: ירושלים.",
                ),
            )
        },
        FakeBuiltin("places.saved") { saved },
        FakeBuiltin("assistant.say") { args ->
            BuiltinResult(data = mapOf("nothing" to true, "text" to args["text"]))
        },
        FakeBuiltin("app.query") { args ->
            queries += args
            answers(args)
        },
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

    /** The same with the app "מניינים" on the phone. */
    private val withApp = ToolInvoker(
        registry = registry,
        builtins = builtins.associateBy { it.id },
        launcher = launcher,
        capabilities = Apps(setOf("com.waze", MINYANIM)),
    )

    private suspend fun ask(tool: String, vararg args: Pair<String, Any?>) =
        withApp.invoke(tool, args.toMap(), BuiltinContext(EngineFixtures.NOW)).also { assertTrue(it.ok, it.toString()) }

    private fun found(count: Long, text: String = "ב'מניינים' מצאתי:", unread: Long = 0) =
        BuiltinResult(data = mapOf("count" to count, "text" to text, "unread" to unread))

    private suspend fun run(tool: String, vararg args: Pair<String, Any?>) =
        invoker.invoke(tool, args.toMap(), BuiltinContext(EngineFixtures.NOW))

    @Test
    fun `a minyan by a saved place is by its position, and an address alone has none`() = runTest {
        next = mapOf("count" to 0L, "text" to "אין מניין שמור קרוב.", "after" to "13:00")
        saved = BuiltinResult(data = mapOf("label" to "הסטודיו", "latitude" to 32.1, "longitude" to 34.9))
        answers = { found(1) }
        val near = ask("minyan.near_place", "place" to "הסטודיו", "prayer" to "mincha")
        assertEquals("32.1", asked["lat"].toString())
        assertEquals("34.9", queries.single()["lon"].toString())
        assertEquals("ב'מניינים' מצאתי:", near.data["text"])

        asked = emptyMap()
        saved = BuiltinResult(data = mapOf("label" to "הסטודיו", "address" to "הדקל 3"))
        val address = ask("minyan.near_place", "place" to "הסטודיו")
        assertTrue(asked.isEmpty())
        assertTrue(address.data["text"].toString().startsWith("של הסטודיו שמורה רק הכתובת."), address.toString())
        assertEquals(1, queries.size)
    }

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

    @Test
    fun `without the app the answer is what it was, and the app is not asked`() = runTest {
        next = mapOf("count" to 0L, "text" to "עוד לא שמורים מניינים.", "none" to "empty")
        run("minyan.next").let {
            assertTrue(it.ok, it.toString())
            assertEquals("עוד לא שמורים מניינים.", it.say)
        }
        assertFalse(run("minyan.at", "where" to "בני ברק").ok)
        assertTrue(queries.isEmpty())
    }

    @Test
    fun `what is saved comes before the app`() = runTest {
        next = mapOf("count" to 1L, "text" to "מנחה הקרובה.")
        assertEquals("מנחה הקרובה.", ask("minyan.next", "prayer" to "mincha").say)
        assertEquals("מנחה הקרובה.", ask("minyan.at", "where" to "אוהל משה").say)
        assertEquals("מנחה הקרובה.", ask("minyan.nearby").say)
        assertTrue(queries.isEmpty())
    }

    @Test
    fun `the app is asked in the fields of its contract, with the hours and the name that were meant`() = runTest {
        next = mapOf("count" to 0L, "text" to "אין.", "after" to "21:00", "wanted" to "אוהל משה")
        answers = { found(2) }
        val said = ask("minyan.next", "prayer" to "arvit", "shul" to "3", "date" to "2026-12-17").say
        assertEquals("ב'מניינים' מצאתי:", said)
        val query = queries.single()
        assertEquals(MINYANIM, query["app"])
        assertEquals("arvit", query["prayer"])
        assertEquals("אוהל משה", query["place"])
        assertEquals("20261217", query["date"].toString())
        assertEquals("21:00", query["time"])
        assertEquals("{text}", query["line"])
        assertEquals(null, query["until"])
    }

    @Test
    fun `words that are no place are asked as a synagogue`() = runTest {
        next = mapOf("count" to 0L, "text" to "אין.", "wanted" to "אוהל משה")
        answers = { if (it["shul"] == null) BuiltinResult.fail("app.query: not_found") else found(1, "נמצא.") }
        assertEquals("נמצא.", ask("minyan.at", "where" to "אוהל משה").say)
        assertEquals(listOf(null, "אוהל משה"), queries.map { it["shul"] })
        queries.clear()
        answers = { found(0) }
        ask("minyan.at", "where" to "בני ברק")
        assertEquals(1, queries.size, "an empty list is a town that the app knows")
    }

    @Test
    fun `an empty answer is not that there is none when some were not read yet`() = runTest {
        next = mapOf("count" to 0L, "text" to "אין.", "wanted" to "בני ברק")
        answers = { found(0, unread = 4) }
        assertTrue("עוד לא נקראו" in ask("minyan.at", "where" to "בני ברק").say!!)
        answers = { found(0) }
        assertEquals("לא מצאתי מניין כזה, גם לא ב'מניינים'.", ask("minyan.at", "where" to "בני ברק").say)
    }

    @Test
    fun `an app that refused is asked once, and one that failed leaves the answer as it was`() = runTest {
        next = mapOf("count" to 0L, "text" to "עוד לא שמורים מניינים.", "wanted" to "בני ברק")
        answers = { BuiltinResult.fail("app.query: denied") }
        val refused = ask("minyan.at", "where" to "בני ברק").say!!
        assertTrue("אין לי אישור" in refused)
        // Its settings cannot approve: they only forget a refusal, and its window asks again.
        assertTrue("לשאול שוב" in refused && "מבטלים את הסירוב" in refused, refused)
        assertEquals(1, queries.size)
        answers = { BuiltinResult.fail("app.query: not_ready") }
        assertTrue("לא נבחר מקום" in ask("minyan.next").say!!)
        answers = { BuiltinResult.fail("app.query: internal") }
        assertEquals("עוד לא שמורים מניינים.", ask("minyan.next").say)
        queries.clear()
        ask("minyan.next", "last" to "true")
        assertTrue(queries.isEmpty(), "the app has no question about the last one")
    }

    /** Heard as "there is no such minyan", what is saved hid that nobody had answered. */
    @Test
    fun `an app that did not answer is told of, whatever it was asked`() = runTest {
        next = mapOf("count" to 0L, "text" to "לא שמורה תפילת ערבית.", "wanted" to "")
        answers = { BuiltinResult.fail("app.query: timeout") }
        val silent = "שאלתי את 'מניינים', והיא לא ענתה. אפשר לנסות שוב."
        assertEquals(silent, ask("minyan.next").say)
        assertEquals(1, queries.size)
        // The words were no place that it knows, and then it did not answer about a synagogue.
        answers = { BuiltinResult.fail(if (it["shul"] == null) "app.query: not_found" else "app.query: timeout") }
        assertEquals(silent, ask("minyan.at", "where" to "זכור לאברהם").say)
    }

    @Test
    fun `near the phone the app comes before the map`() = runTest {
        next = mapOf("count" to 0L, "text" to "אין.", "none" to "near")
        answers = { found(2, "קרוב.") }
        assertEquals("קרוב.", ask("minyan.nearby").say)
        assertEquals("distance", queries.single()["order"])
        assertEquals(listOf(31.774212, 35.217634), queries.single().let { listOf(it["lat"], it["lon"]) }, "numbers")
        assertEquals(0, launcher.launched.size)
        answers = { found(0) }
        assertEquals("אין.", ask("minyan.nearby").say)
        assertTrue(launcher.launched.single().data!!.startsWith("geo:0,0?q="))
    }

    private companion object {
        const val MINYANIM = "io.github.efrul.minyanim"
    }
}
