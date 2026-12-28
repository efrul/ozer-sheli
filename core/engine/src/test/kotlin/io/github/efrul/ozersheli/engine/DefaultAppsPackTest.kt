package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path

/**
 * The packs whose app is chosen in "ברירות מחדל" (U28), run as they are: each value of `app` opens its own app, and
 * without one they do what they did before.
 */
class DefaultAppsPackTest {
    private val contacts = FakeBuiltin("contacts.find") {
        BuiltinResult(
            data = mapOf("found" to true, "name" to "אמא", "phone" to "050-123-4567", "intl" to "972501234567"),
        )
    }
    private val sms = FakeBuiltin("sms.send") { args ->
        BuiltinResult(data = mapOf("sent" to true, "text" to "שלחתי ל${args["name"]}: ${args["text"]}"))
    }
    private val own = FakeBuiltin("events.add") { args ->
        BuiltinResult(data = mapOf("text" to "רשמתי ביומן: ${args["title"]}.", "date" to "2026-12-22"))
    }
    private val launcher = RecordingLauncher()

    private val invoker = ToolInvoker(
        registry = SkillRegistry.build(
            listOf("core.messages", "core.navigation", "core.calendar")
                .map { InstalledPack(PackLoader.load(Path.of("../../skills", it)).pack!!) },
        ),
        builtins = listOf(contacts, sms, own).associateBy { it.id },
        launcher = launcher,
        capabilities = Apps(setOf("com.whatsapp", "com.waze", "com.google.android.apps.maps", "app.organicmaps")),
    )

    private suspend fun run(tool: String, vararg args: Pair<String, Any?>) =
        invoker.invoke(tool, args.toMap(), BuiltinContext(EngineFixtures.NOW))

    @Test
    fun `a message goes by SMS, or by WhatsApp when it is chosen`() = runTest {
        val text = "text" to "אני בדרך"
        val bySms = run("sms.compose", "contact" to mapOf("query" to "אמא"), text)
        assertTrue(bySms.ok, bySms.error)
        assertEquals("שלחתי לאמא: אני בדרך", bySms.say)
        assertEquals(1, sms.calls.size)

        val byWhatsApp = run("sms.compose", "contact" to mapOf("query" to "אמא"), text, "app" to "whatsapp")
        assertTrue(byWhatsApp.ok, byWhatsApp.error)
        assertEquals("com.whatsapp", launcher.launched.single().packageName)
        assertEquals("פתחתי וואטסאפ עם ההודעה.", byWhatsApp.say)
        assertEquals(1, sms.calls.size, "no SMS as well")
    }

    @Test
    fun `nothing is sent while it is not clear to whom`() = runTest {
        val two = FakeBuiltin("contacts.find") {
            BuiltinResult(
                data = mapOf(
                    "found" to true,
                    "ambiguous" to true,
                    "name" to "נועם לוי",
                    "phone" to "0521112222",
                    "intl" to "972521112222",
                    "text" to "לאיזה נועם? נועם לוי או נועם כהן?",
                    "items" to listOf(
                        mapOf("name" to "נועם לוי", "detail" to "נייד · 052-111-2222", "dial" to "052-111-2222"),
                        mapOf("name" to "נועם כהן", "detail" to "בית · 03-555-3333", "dial" to "03-555-3333"),
                    ),
                ),
            )
        }
        val here =
            FakeBuiltin("location.here") { BuiltinResult(data = mapOf("text" to "חיפה", "lat" to 1, "lon" to 2)) }
        val asks = ToolInvoker(
            registry = SkillRegistry.build(
                listOf("core.messages", "app.maps")
                    .map { InstalledPack(PackLoader.load(Path.of("../../skills", it)).pack!!) },
            ),
            builtins = listOf(two, sms, here).associateBy { it.id },
            launcher = launcher,
            capabilities = Apps(setOf("com.whatsapp")),
        )
        val noam = "contact" to mapOf("query" to "נועם")
        val text = "text" to "אני מאחר"
        val requests = mapOf(
            "sms.compose" to mapOf(noam, text, "app" to "sms"),
            "whatsapp.send" to mapOf(noam, text),
            "map.send" to mapOf(noam),
        )
        val rows = requests.map { (tool, args) ->
            val answer = asks.invoke(tool, args, BuiltinContext(EngineFixtures.NOW))
            assertTrue(answer.ok, answer.error)
            assertEquals("לאיזה נועם? נועם לוי או נועם כהן?", answer.say, tool)
            assertEquals(2, answer.rows.size, tool)
            answer.rows[0].request
        }
        assertEquals(
            listOf(
                "לשלוח הודעה ל-052-111-2222 אני מאחר",
                "לשלוח וואטסאפ ל-052-111-2222 אני מאחר",
                "לשלוח את המיקום שלי לנועם לוי",
            ),
            rows,
        )
        val byWhatsApp = asks.invoke(
            "sms.compose",
            mapOf(noam, text, "app" to "whatsapp"),
            BuiltinContext(EngineFixtures.NOW),
        )
        assertEquals("לאיזה נועם? נועם לוי או נועם כהן?", byWhatsApp.say)
        assertTrue(sms.calls.isEmpty() && here.calls.isEmpty() && launcher.launched.isEmpty())
    }

    @Test
    fun `navigation opens the chosen app, and Waze without a choice`() = runTest {
        val destination = "destination" to mapOf("query" to "חיפה")
        assertTrue(run("navigate.to", destination).ok)
        assertEquals("com.waze", launcher.launched.last().packageName)
        assertTrue(run("navigate.to", destination, "app" to "gmaps").ok)
        assertEquals("com.google.android.apps.maps", launcher.launched.last().packageName)
        assertTrue(run("navigate.to", destination, "app" to "organic").ok)
        assertEquals("app.organicmaps", launcher.launched.last().packageName)
    }

    @Test
    fun `a new event is written in our own calendar, or opens in the chosen one`() = runTest {
        // Its date was said by the Hebrew calendar, which an app of another calendar has no use for.
        val event = arrayOf("title" to "פגישה", "when" to "2026-12-22T10:00[u-ca=hebrew]")
        val ours = run("calendar.add", *event)
        assertTrue(ours.ok, ours.error)
        assertEquals("רשמתי ביומן: פגישה.", ours.say)
        assertEquals("2026-12-22T10:00[u-ca=hebrew]", own.calls.single()["when"].toString())
        assertTrue(launcher.launched.isEmpty())

        val phone = run("calendar.add", *event, "app" to "phone")
        assertTrue(phone.ok, phone.error)
        assertEquals(null, launcher.launched.last().packageName)
        assertEquals("פתחתי אירוע חדש ביומן. כדי לשמור אותו, לוחצים שמירה.", phone.say)
        assertTrue(run("calendar.add", *event, "app" to "com.samsung.android.calendar").ok)
        assertEquals("com.samsung.android.calendar", launcher.launched.last().packageName)
        assertEquals(1, own.calls.size, "not in ours as well")
    }

    @Test
    fun `an event with an end keeps it in our calendar and in the chosen one`() = runTest {
        val event = arrayOf("title" to "פגישה", "day" to "2026-12-22[u-ca=hebrew]", "from" to "10:00")
        assertTrue(run("calendar.add.between", *event, "to" to "13:00").ok)
        val args = own.calls.single()
        assertEquals("2026-12-22[u-ca=hebrew]", args["when"])
        assertEquals("10:00" to "13:00", args["time"] to args["end"])

        val phone = run("calendar.add.between", *event, "to" to "13:00", "app" to "phone")
        assertTrue(phone.ok, phone.error)
        assertEquals("פתחתי אירוע חדש ביומן. כדי לשמור אותו, לוחצים שמירה.", phone.say)
        fun extra(name: String) = (launcher.launched.last().extras.getValue(name) as ExtraValue.LongV).value
        assertEquals(3 * 60 * 60 * 1000L, extra("endTime") - extra("beginTime"))
        assertTrue(run("calendar.add.between", *event, "to" to "13:00", "app" to "com.samsung.android.calendar").ok)
        assertEquals("com.samsung.android.calendar", launcher.launched.last().packageName)

        // Which day comes after it no template can say, so it does not open at a wrong hour.
        val launched = launcher.launched.size
        assertFalse(run("calendar.add.between", *event, "to" to "01:00", "app" to "phone").ok)
        assertEquals(launched, launcher.launched.size)
        assertEquals(1, own.calls.size)
    }

    @Test
    fun `an event of some days goes on to the last, or is once on each`() = runTest {
        val until = arrayOf("title" to "חופשה", "when" to "2027-01-03", "until" to "2027-01-07")
        assertTrue(run("calendar.add.days", *until).ok)
        assertEquals("2027-01-07", own.calls.last()["until"].toString())
        val phone = run("calendar.add.days", *until, "app" to "phone")
        assertTrue(phone.ok, phone.error)
        assertEquals(ExtraValue.Str("חופשה עד 7 בינואר 2027"), launcher.launched.single().extras["title"])

        val first = arrayOf("title" to "חופשה", "first" to 5, "until" to "2027-01-08", "app" to "phone")
        assertTrue(run("calendar.add.days", *first).ok)
        assertEquals("5", own.calls.last()["day"].toString())
        val days = arrayOf("title" to "אימון", "days" to listOf(2, 4), "time" to "19:00", "app" to "phone")
        assertTrue(run("calendar.add.days", *days).ok)
        assertEquals("none", own.calls.last()["repeat"])
        assertEquals(3, own.calls.size)
        assertEquals(1, launcher.launched.size)
    }
}
