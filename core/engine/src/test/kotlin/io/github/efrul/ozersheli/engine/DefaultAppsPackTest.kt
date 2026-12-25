package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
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
}
