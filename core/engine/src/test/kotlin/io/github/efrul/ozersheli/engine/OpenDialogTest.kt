package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RuleRecognizer
import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/** What is still open after an answer, and what the next words are about, with the project's own packs. */
class OpenDialogTest {
    private val ran = mutableListOf<String>()
    private var locked = false

    private fun fake(
        id: String,
        undoable: Boolean = false,
        data: (Map<String, Any?>) -> Map<String, Any?> = { emptyMap() },
    ) = object : Builtin {
        override val id = id

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            val said = args.values.filterNotNull().map { it.toString() }.filter { it.isNotEmpty() }
            if (!context.dryRun) ran += (listOf(id) + said).joinToString(" ")
            return BuiltinResult(
                data = data(args),
                undo = if (undoable) suspend { ran += "undo $id" } else null,
                pause = if (id == "steps.wait") Duration.ofMillis(200) else null,
            )
        }
    }

    private val engine = run {
        val lexicon = LexiconYaml.loadDir(Path.of("../../nlu-data/he"))
        val packs = listOf(
            "core.lists", "core.messages", "core.calls", "core.device", "core.reminders", "core.notes",
            "core.assistant",
            "core.automation", "core.automation.device", "core.calendar",
        )
        val registry = SkillRegistry.build(
            packs.map { InstalledPack(PackLoader.load(Path.of("../../skills", it)).pack!!) },
            globalLexicon = lexicon,
            lexiconParser = LexiconYaml::parse,
        )
        val privacy = object : PrivacyGate {
            override fun isPrivate(id: String) = id == "condition.event" || id == "sms.send"

            override suspend fun isClosed() = locked
        }
        DefaultAssistantEngine(
            RuleRecognizer(registry.intentSpecs(), lexicon, NluConfig()),
            registry,
            listOf(
                fake("lists.create", undoable = true) {
                    mapOf("text" to "פתחתי רשימה.", "ask" to "מה להוסיף?", "list" to it["name"])
                },
                fake("lists.add", undoable = true) { mapOf("list" to it["list"]) },
                fake("contacts.find") { mapOf("found" to true, "name" to it["query"], "phone" to "0501234567") },
                fake("phone.dial") { mapOf("text" to "התקשרתי.") },
                fake("sms.send") { mapOf("text" to "שלחתי.") },
                fake("torch.set", undoable = true),
                fake("device.toggle"),
                fake("condition.event") { mapOf("value" to true, "text" to "באמצע פגישה") },
                fake("steps.wait"),
            ),
            RecordingLauncher(),
            options = EngineOptions(privacy = privacy),
            // [NOW] here too: by the real clock, a confirmation is too old to approve five minutes after that hour.
            clock = Clock.fixed(NOW.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault()),
        )
    }

    private suspend fun say(text: String): Response = engine.handle(Request(text, now = NOW))

    private fun Response.done() = assertInstanceOf(Response.Done::class.java, this).say

    @Test
    fun `a message whose text came after did you mean is still approved`() = runTest {
        assertInstanceOf(Response.NeedsConfirmation::class.java, say("הודעה לאמא"))
        assertInstanceOf(Response.NeedsInput::class.java, say("כן"))
        assertInstanceOf(Response.NeedsConfirmation::class.java, say("אני בדרך"))
        assertEquals(emptyList<String>(), ran)
    }

    @Test
    fun `yes and cancel are not about a confirmation from before another answer`() = runTest {
        val sending = assertInstanceOf(Response.NeedsConfirmation::class.java, say("תשלח הודעה לאמא שאני בדרך"))
        say("תזכיר לי לקנות חלב")
        assertInstanceOf(Response.NeedsInput::class.java, say("כן"))
        say("תדליק את הפנס")
        assertTrue(say("בטל").done().startsWith("ביטלתי: פנס"))
        assertEquals(listOf("torch.set on", "undo torch.set"), ran)
        // Its button still works.
        assertInstanceOf(Response.Done::class.java, engine.confirm(sending.token))
        assertTrue(ran.last().startsWith("sms.send"))
    }

    @Test
    fun `a private condition waits for the phone to be unlocked`() = runTest {
        locked = true
        val held = assertInstanceOf(Response.Failed::class.java, say("אם אני בפגישה תדליק את הפנס"))
        assertEquals(PrivacyGate.LOCKED, held.reason)
        assertEquals(emptyList<String>(), ran)
    }

    @Test
    fun `an action that asks first tells nothing private on a locked phone`() = runTest {
        locked = true
        val args = mapOf("number" to JsonPrimitive("0501234567"), "text" to JsonPrimitive("סוד"))
        val step = PlanStep("s1", "sms.to_number", args)
        val plan = Plan(listOf(step), options = PlanOptions(confirm = ConfirmOption.ALWAYS))
        assertEquals(
            PrivacyGate.LOCKED,
            assertInstanceOf(Response.Failed::class.java, engine.run(plan, "הודעה: סוד")).reason,
        )
    }

    @Test
    fun `and to dad after a call to mom calls dad`() = runTest {
        say("תתקשר לאמא")
        say("ולאבא")
        assertEquals(listOf("אמא", "אבא"), ran.filter { it.startsWith("contacts.find") }.map { it.split(' ')[1] })
        assertTrue(ran.none { "לאבא" in it }, ran.toString())
    }

    @Test
    fun `undoing a new list ends its filling`() = runTest {
        say(NEW_LIST)
        engine.undo()
        say("פנס")
        assertTrue(ran.none { it.startsWith("lists.add") }, ran.toString())
    }

    @Test
    fun `cancel while a list is filled undoes the last item, and enough only ends it`() = runTest {
        say(NEW_LIST)
        say("חלב")
        say("בטל")
        assertEquals("undo lists.add", ran.last())
        say(NEW_LIST)
        say("חלב")
        assertEquals(Response.Done("בסדר."), say("די"))
    }

    /** "בינתיים לא" went into the list. */
    @Test
    fun `no for now ends the filling of a list as no does`() = runTest {
        for (no in listOf("בינתיים לא", "לא, בינתיים", "כרגע לא.", "זהו לעכשיו", "לא עכשיו")) {
            ran.clear()
            say(NEW_LIST)
            say("חלב")
            assertEquals(Response.Done("בסדר."), say(no), no)
            assertEquals(1, ran.count { it.startsWith("lists.add") }, no)
        }
        say(NEW_LIST)
        assertTrue("עוד משהו" !in say("חלב ולחם וזהו בינתיים").done())
        assertTrue(ran.last().startsWith("lists.add"), ran.toString())
        assertTrue("בינתיים" !in ran.last(), ran.toString())
    }

    @Test
    fun `an order that is not clear is asked about, and is no item`() = runTest {
        say(NEW_LIST)
        say("חלב")
        assertInstanceOf(Response.DidYouMean::class.java, say("תמחק את החלב"))
        assertEquals(1, ran.count { it.startsWith("lists.add") })
    }

    @Test
    fun `the steps after a short wait run also when the window that asked is closed`() = runTest {
        val window = launch { say("תדליק את הפנס ואחרי שלוש שניות תכבה אותו") }
        delay(100)
        window.cancel()
        window.join()
        assertEquals(listOf("torch.set on", "torch.set off"), ran.filter { it.startsWith("torch") })
        assertInstanceOf(Response.Done::class.java, engine.undo())
    }

    @Test
    fun `a second command is about what was said before it`() = runTest {
        say("תדליק את הפנס ואחרי שתי שניות תכבה")
        assertEquals(listOf("torch.set on", "torch.set off"), ran.filter { it.startsWith("torch") })
        ran.clear()
        // Not the name alone, which would turn Bluetooth on when it is off.
        say("תכבה וויפי ובלוטוס")
        assertEquals(listOf("device.toggle wifi off", "device.toggle bluetooth off"), ran.toList())
    }

    @Test
    fun `the verb of a message that waits sends it, and no is nobody's name`() = runTest {
        assertInstanceOf(Response.NeedsConfirmation::class.java, say("תשלח הודעה לאמא שאני בדרך"))
        say("תשלח")
        assertTrue(ran.last().startsWith("sms.send"), ran.toString())
        ran.clear()
        assertInstanceOf(Response.NeedsInput::class.java, say("תתקשר"))
        say("לא")
        assertEquals(emptyList<String>(), ran)
    }

    private companion object {
        const val NEW_LIST = "תפתח רשימה חדשה בשם סידורים"
        val NOW: LocalDateTime = LocalDateTime.of(2026, 12, 28, 10, 0)
    }
}
