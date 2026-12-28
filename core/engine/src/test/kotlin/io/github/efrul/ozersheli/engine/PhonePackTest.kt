package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path

/** The tools of the calls, messages and contacts packs that are made of steps, run as they are. */
class PhonePackTest {
    private val launcher = RecordingLauncher()
    private val clipboard = FakeBuiltin("clipboard.copy") { BuiltinResult(data = mapOf("text" to it["text"])) }
    private val who = FakeBuiltin("contacts.who") { BuiltinResult(data = mapOf("text" to "זה המספר של דני.")) }

    private val dani = mapOf("found" to true, "name" to "דני", "phone" to "050-123-4567", "intl" to "972501234567")
    private val twoOfThem = dani + mapOf(
        "ambiguous" to true,
        "text" to "לאיזה דני?",
        "items" to listOf(mapOf("name" to "דני לוי", "detail" to "נייד", "dial" to "050-123-4567")),
    )

    private suspend fun run(
        tool: String,
        contact: Map<String, Any?> = dani,
        call: Map<String, Any?> = emptyMap(),
        args: Map<String, Any?> = mapOf("contact" to mapOf("query" to "דני")),
    ) = ToolInvoker(
        registry = SkillRegistry.build(
            listOf("core.calls", "core.messages", "app.contacts")
                .map { InstalledPack(PackLoader.load(Path.of("../../skills", it)).pack!!) },
        ),
        builtins = listOf(
            FakeBuiltin("contacts.find") { BuiltinResult(data = contact) },
            FakeBuiltin("calllog.last") { BuiltinResult(data = call) },
            clipboard,
            who,
        ).associateBy { it.id },
        launcher = launcher,
        capabilities = Apps(setOf("com.whatsapp")),
    ).invoke(tool, args, BuiltinContext(EngineFixtures.NOW))

    @Test
    fun `a chat opens with nobody written to, and only when it is clear with whom`() = runTest {
        val opened = run("whatsapp.chat")
        assertTrue(opened.ok, opened.error)
        assertEquals("פתחתי את הצ'אט.", opened.say)
        assertEquals("https://wa.me/972501234567?text=", launcher.launched.single().data)

        assertEquals("לאיזה דני?", run("whatsapp.chat", twoOfThem).say)
        assertEquals(1, launcher.launched.size)
    }

    @Test
    fun `the number of a contact is copied, and not of one of two`() = runTest {
        assertEquals("העתקתי ללוח את המספר.", run("contacts.copy").say)
        assertEquals("050-123-4567", clipboard.calls.single()["text"])

        val asks = run("contacts.copy", twoOfThem)
        assertEquals("לאיזה דני?", asks.say)
        assertEquals(listOf("להעתיק 050-123-4567"), asks.rows.map { it.request })
        assertEquals(1, clipboard.calls.size)
    }

    @Test
    fun `the number that called is copied, and a hidden one is said to be hidden`() = runTest {
        val call = mapOf("found" to true, "number" to "0501234567", "text" to "השיחה האחרונה")
        assertEquals("העתקתי ללוח את המספר שהתקשר.", run("calls.copy_last", call = call, args = emptyMap()).say)
        assertEquals("0501234567", clipboard.calls.single()["text"])

        val hidden = mapOf("found" to true, "number" to null, "text" to "ממספר חסוי.")
        assertEquals("ממספר חסוי.", run("calls.copy_last", call = hidden, args = emptyMap()).say)
        assertEquals(1, clipboard.calls.size)
    }

    @Test
    fun `who called is saved with the name that was said, unless the number is already there`() = runTest {
        val stranger = mapOf("found" to true, "number" to "0501234567", "saved" to false, "text" to "השיחה האחרונה")
        val card = run("contacts.save_caller", call = stranger, args = mapOf("name" to "האינסטלטור"))
        assertEquals("פתחתי כרטיס חדש עם המספר שהתקשר. נשאר לשמור אותו באנשי הקשר.", card.say)
        val intent = launcher.launched.single()
        assertEquals("android.intent.action.INSERT", intent.action)
        assertEquals(
            mapOf("name" to ExtraValue.Str("האינסטלטור"), "phone" to ExtraValue.Str("0501234567")),
            intent.extras,
        )

        val known = run("contacts.save_caller", call = stranger + ("saved" to true), args = emptyMap())
        assertEquals("זה המספר של דני.", known.say)
        val hidden = run(
            "contacts.save_caller",
            call = mapOf("found" to true, "number" to null, "saved" to false, "text" to "ממספר חסוי."),
            args = emptyMap(),
        )
        assertEquals("ממספר חסוי.", hidden.say)
        assertEquals(1, launcher.launched.size)
    }
}
