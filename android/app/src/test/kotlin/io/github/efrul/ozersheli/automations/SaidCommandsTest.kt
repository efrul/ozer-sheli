package io.github.efrul.ozersheli.automations

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.repo.AutomationsRepository
import io.github.efrul.ozersheli.engine.AllCapabilities
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.nlu.Known
import io.github.efrul.ozersheli.packs.PackStore
import io.github.efrul.ozersheli.platform.KnownNamesIndex
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The user's own commands ("כשאני אומר לילה טוב…"): saved by the real engine and packs, and run by saying them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class SaidCommandsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("Asia/Jerusalem")

    // Wednesday 2026-12-16 08:00 in Israel, and a second later each time a command is saved.
    private val clock = TickingClock(Instant.parse("2026-12-16T06:00:00Z"), zone)
    private val now = LocalDateTime.of(2026, 12, 16, 8, 0)

    private lateinit var db: OzerDatabase
    private lateinit var repository: AutomationsRepository
    private lateinit var manager: AutomationManager
    private lateinit var engine: AssistantEngine
    private lateinit var commands: SaidCommands
    private val torch = Recording("torch.set")
    private val deletes = Recording("notes.delete")
    private var paused = false
    private var notified = 0
    private var lexiconRead = 0

    @Before
    fun setUp() {
        db = OzerDatabase.inMemory(context)
        repository = AutomationsRepository(db, clock)
        manager = AutomationManager(
            repository = repository,
            runner = { engine.automations() },
            paused = { paused },
            alarms = NoAlarms,
            notifier = { _, _ -> notified++ },
            clock = clock,
            zone = { zone },
        )
        val factory = EngineFactory(context.assets, PackStore(File(folder.root, "imported")))
        engine = factory.create(listOf(torch, deletes), NoLauncher, AllCapabilities, clock, automations = manager)
        commands = SaidCommands(repository, manager, { engine }) {
            lexiconRead++
            factory.loadRegistry().registry.globalLexicon
        }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `saying a command runs its steps, answers, and is counted`() = runTest {
        val saved = confirm("כשאני אומר לילה טוב תכבה את הפנס")
        assertEquals("כשאומרים \"לילה טוב\"", saved.whenText)
        assertEquals("trigger.said", saved.triggerTool)
        assertNull("it waits for no time", saved.nextAt)

        val answer = say("לילה טוב") as Response.Done
        assertEquals(1, torch.calls.size)
        assertEquals("off", torch.calls.single()["state"])
        assertTrue(answer.toString(), answer.say.isNotBlank())

        val after = repository.get(saved.id)!!
        assertEquals(1, after.runs)
        assertEquals(clock.millis(), after.lastRunAt)
        assertTrue("and waits for the next time", after.enabled)
        assertEquals(saved.nextData, after.nextData)
        assertEquals(saved.nextText, after.nextText)
        assertEquals(listOf("ran"), repository.runs(saved.id).first().map { it.outcome })
        assertEquals("the answer is on screen", 0, notified)

        // As often as it is said: a minute between runs is for what runs by itself.
        assertNotNull(say("לילה טוב"))
        assertEquals(2, torch.calls.size)
    }

    @Test
    fun `it is said with anything that means nothing around it, and one more word is another request`() = runTest {
        confirm("כשאני אומר לילה טוב תכבה את הפנס")
        assertNotNull(say("לילה טוב, בבקשה"))
        assertNotNull(say("אה... לילה טוב!"))
        assertEquals(2, torch.calls.size)
        assertNull(say("לילה טוב אמא"))
        assertNull(say("לילה"))
        assertNull(say("תשלח לאבא לילה טוב"))
        assertEquals(2, torch.calls.size)
    }

    @Test
    fun `every way of saying it runs it, and another reading of what was heard is the last to try`() = runTest {
        confirm("כשאני אומר יוצאים תכבה את הפנס")
        val request = Request("יוצא הים", alternatives = listOf("יוצאים"), now = now)
        assertNotNull(commands.run(request))
        assertEquals(1, torch.calls.size)
    }

    @Test
    fun `what is always asked is not asked again in a command, unless the command is to ask`() = runTest {
        val asks = engine.handle(Request("תמחק את הפתק על הביטוח", now = now))
        assertTrue("said by itself it asks: $asks", asks is Response.NeedsConfirmation)
        val saved = confirm("כשאני אומר גמרנו תמחק את הפתק על הביטוח")
        assertTrue(say("גמרנו") is Response.Done)
        assertEquals(1, deletes.calls.size)

        repository.setOptions(saved.id) { it.copy(askFirst = true) }
        val asked = say("גמרנו") as Response.NeedsConfirmation
        assertEquals("nothing before the answer", 1, deletes.calls.size)
        assertEquals(1, repository.get(saved.id)?.runs)
        engine.confirm(asked.token)
        assertEquals(2, deletes.calls.size)
        assertEquals(2, repository.get(saved.id)?.runs)
    }

    @Test
    fun `a command whose condition does not hold says so and does nothing`() = runTest {
        val saved = confirm("כשאני אומר לילה טוב תכבה את הפנס אם זה שבת")
        val answer = say("לילה טוב") as Response.Done
        assertTrue(answer.say, answer.say.contains("התנאי"))
        assertTrue(torch.calls.isEmpty())
        assertEquals(0, repository.get(saved.id)?.runs)
        assertEquals(listOf("conditions_not_met"), repository.runs(saved.id).first().map { it.outcome })
    }

    @Test
    fun `of two commands with the same words, the one whose condition holds runs`() = runTest {
        val weekday = confirm("כשאני אומר לילה טוב תכבה את הפנס אם זה לא שבת")
        val shabbat = confirm("כשאני אומר לילה טוב תדליק את הפנס אם זה שבת")
        assertNotNull(say("לילה טוב"))
        assertEquals(listOf("off"), torch.calls.map { it["state"] })
        assertEquals(1, repository.get(weekday.id)?.runs)
        assertEquals(0, repository.get(shabbat.id)?.runs)

        // Both could run: the newer one is what the user wants now.
        confirm("כשאני אומר לילה טוב תדליק את הפנס")
        assertNotNull(say("לילה טוב"))
        assertEquals(listOf("off", "on"), torch.calls.map { it["state"] })
    }

    @Test
    fun `pausing the automations does not stop a command, and turning it off does`() = runTest {
        val saved = confirm("כשאני אומר לילה טוב תכבה את הפנס")
        paused = true
        assertNotNull(say("לילה טוב"))
        manager.setEnabled(saved.id, false)
        assertNull(say("לילה טוב"))
        assertEquals(1, torch.calls.size)
        assertEquals("still called by its words", listOf("לילה טוב"), SaidCommands.phrases(repository.get(saved.id)!!))
        manager.setEnabled(saved.id, true)
        assertNotNull(say("לילה טוב"))
    }

    @Test
    fun `a command is known by its words in every request, beside its name`() = runTest {
        confirm("כשאני אומר לילה טוב תכבה את הפנס")
        confirm("כל יום בשבע בבוקר תדליק את הפנס")
        val called = flowOf(repository.all().flatMap(KnownNamesIndex::called))
        val names = KnownNamesIndex(mapOf(Known.AUTOMATIONS to called), emptyMap(), backgroundScope)
        runCurrent()
        val known = names.known().getValue(Known.AUTOMATIONS)
        assertEquals(0.0, known.distance(listOf("לילה", "טוב"))!!, 0.0)
        assertNull(known.distance(listOf("בוקר", "טוב")))
    }

    @Test
    fun `lists and notes are known by their names, also after a letter that takes the article`() = runTest {
        val names = KnownNamesIndex(
            mapOf(
                Known.LISTS to flowOf(KnownNamesIndex.withoutArticle(listOf("הבית", "סידורים"))),
                Known.NOTES to flowOf(KnownNamesIndex.ofNotes(listOf("רעיונות", ""))),
            ),
            emptyMap(),
            backgroundScope,
        )
        runCurrent()
        val lists = names.known().getValue(Known.LISTS)
        assertEquals(0.0, lists.distance(listOf("בית"))!!, 0.0)
        assertEquals(0.0, lists.distance(listOf("הסידורים"))!!, 0.0)
        assertNull(lists.distance(listOf("רעיונות")))
        val notes = names.known().getValue(Known.NOTES)
        assertEquals(0.0, notes.distance(listOf("רעיונות"))!!, 0.0)
        assertEquals(0.0, notes.distance(listOf("האחרון"))!!, 0.0)
    }

    @Test
    fun `with no command nothing is compared, and an automation is no command`() = runTest {
        assertNull(say("לילה טוב"))
        val daily = confirm("כל יום בשבע בבוקר תדליק את הפנס")
        assertNull(say("לילה טוב"))
        assertEquals(0, lexiconRead)
        assertEquals(emptyList<String>(), SaidCommands.phrases(daily))
    }

    private suspend fun say(text: String): Response? = commands.run(Request(text, now = now))

    private suspend fun confirm(text: String): SavedAutomation {
        val before = repository.all().map { it.id }.toSet()
        val asked = engine.handle(Request(text, now = now)) as Response.NeedsConfirmation
        clock.now = clock.now.plusSeconds(1)
        engine.confirm(asked.token)
        return repository.all().single { it.id !in before }
    }

    private class TickingClock(var now: Instant, private val zone: ZoneId) : Clock() {
        override fun getZone(): ZoneId = zone

        override fun withZone(zone: ZoneId): Clock = TickingClock(now, zone)

        override fun instant(): Instant = now
    }

    private object NoAlarms : AutomationAlarms {
        override fun set(id: String, at: Instant) = Unit

        override fun cancel(id: String) = Unit
    }

    private class Recording(override val id: String) : Builtin {
        val calls = mutableListOf<Map<String, Any?>>()

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            if (!context.dryRun) calls += args
            return BuiltinResult(data = args)
        }
    }

    private object NoLauncher : IntentLauncher {
        override suspend fun launch(intent: ResolvedIntent): LaunchResult = LaunchResult.Launched
    }
}
