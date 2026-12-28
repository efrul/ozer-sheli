package io.github.efrul.ozersheli.automations

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.Arming
import io.github.efrul.ozersheli.data.model.AutomationOptions
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.repo.AutomationsRepository
import io.github.efrul.ozersheli.engine.AllCapabilities
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.AutomationRun
import io.github.efrul.ozersheli.engine.AutomationText
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.FireOutcome
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.Restore
import io.github.efrul.ozersheli.packs.PackStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * "בסיום: להחזיר למה שהיה" (U42, docs/platform/automation.md §3.1): what the steps changed is kept in Room when the
 * automation runs, and put back when its trigger ends, also after the process was killed in between.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AutomationEndTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val clock = Clock.fixed(Instant.parse("2026-12-16T06:00:00Z"), zone)
    private val now = LocalDateTime.of(2026, 12, 16, 8, 0)

    /** The phone's torch, which outlives the process. */
    private var torchOn = false
    private var torchWorks = true

    private lateinit var app: Process
    private val alarms = Alarms()

    private val connected = mapOf("watch" to "headphones", "state" to "connected")
    private val disconnected = mapOf("watch" to "headphones", "state" to "disconnected")

    @Before
    fun setUp() {
        context.deleteDatabase(OzerDatabase.NAME)
        app = Process()
    }

    @After
    fun tearDown() {
        app.db.close()
        context.deleteDatabase(OzerDatabase.NAME)
    }

    @Test
    fun `the end of the trigger and the steps that can go back are told before saving`() = runTest {
        val saved = app.confirm("כשאני מחבר אוזניות תדליק את הפנס ותפתח את יוטיוב")
        val end = app.manager.end(PlanJson.parse(saved.plan))!!
        assertEquals("כשמנתקים אוזניות", end.text)
        assertEquals(1, end.restorable.size)
        assertEquals(1, end.notRestorable.size)

        val daily = app.confirm("כל יום בשבע בבוקר תדליק את הפנס")
        assertNull("a time has no end", app.manager.end(PlanJson.parse(daily.plan)))
        val unplugged = app.confirm("כשאני מנתק אוזניות תדליק את הפנס")
        assertNull("disconnecting has no end", app.manager.end(PlanJson.parse(unplugged.plan)))
    }

    @Test
    fun `what is asked for a while goes back when the time is over, also after the process was killed`() = runTest {
        val request = Request("תדליק את הפנס ואחרי עשרים דקות תחזיר", now = now)
        val done = app.engine.handle(request) as Response.Done
        assertTrue(done.say, done.say.endsWith("בעוד 20 דקות הכול יחזור למה שהיה."))
        assertTrue(torchOn)
        val (id, at) = alarms.set.entries.single()
        assertEquals(clock.instant().plusSeconds(1200), at)
        app.db.close()
        app = Process()
        app.clock.now = at
        assertEquals(FireOutcome.RAN, app.manager.fire(id)?.outcome)
        assertFalse("the torch is back off", torchOn)

        // "ביטול" puts it back at once, and nothing waits.
        app.engine.handle(request)
        app.engine.undo()
        assertFalse(torchOn)
        assertTrue(alarms.set.toString(), alarms.set.keys.none { it != id })
    }

    @Test
    fun `what the steps changed goes back when the trigger ends, also after the process was killed`() = runTest {
        val saved = app.confirm("כשאני מחבר אוזניות תדליק את הפנס")
        assertEquals(SavedAutomation.END_KEEP, saved.onEnd)
        assertEquals(SavedAutomation.END_RESTORE, app.manager.setOnEnd(saved.id, SavedAutomation.END_RESTORE)?.onEnd)

        assertEquals(FireOutcome.RAN, app.manager.fire(saved.id, event = connected)?.outcome)
        assertTrue(torchOn)
        val kept = app.repository.restores(saved.id)
        assertEquals(listOf("torch.set"), kept.map { it.toolId })
        assertTrue(kept.single().previous, kept.single().previous.contains("\"off\""))

        // The process is killed while the headphones are in; a new one starts over the same database.
        app.db.close()
        app = Process()

        val queue = RecordingQueue()
        assertEquals(listOf(saved.id), AutomationEvents(app.repository, queue).dispatch(disconnected))
        val restored = app.manager.fire(saved.id, event = disconnected)
        assertEquals(FireOutcome.RESTORED, restored?.outcome)
        assertFalse("the torch is back off", torchOn)
        assertTrue(app.repository.restores(saved.id).isEmpty())
        assertTrue(app.repository.restoreEnds().isEmpty())
        assertEquals(listOf("restored", "ran"), app.repository.runs(saved.id).first().map { it.outcome })
        assertTrue("only a failure is told", app.notified.none { it.outcome == FireOutcome.RESTORED })

        // Nothing waits any more: the next disconnection puts nothing back.
        assertNull(app.manager.fire(saved.id, event = disconnected))
        assertTrue(AutomationEvents(app.repository, RecordingQueue()).dispatch(disconnected).isEmpty())
    }

    @Test
    fun `values kept are those before the first run, and keeping drops them`() = runTest {
        val saved = app.confirm("כשאני מחבר אוזניות תדליק את הפנס")
        app.manager.setOnEnd(saved.id, SavedAutomation.END_RESTORE)
        app.manager.fire(saved.id, event = connected)
        // Connected again before the end was heard (it was lost): the torch was already on, but off goes back.
        app.clock.now = app.clock.now.plusSeconds(120)
        app.manager.fire(saved.id, event = connected)
        assertEquals(1, app.repository.restores(saved.id).size)
        assertTrue(app.repository.restores(saved.id).single().previous.contains("\"off\""))

        app.manager.setOnEnd(saved.id, SavedAutomation.END_KEEP)
        assertTrue(app.repository.restoreEnds().isEmpty())
        assertNull(app.manager.fire(saved.id, event = disconnected))
        assertTrue(torchOn)
    }

    @Test
    fun `the editor saves an automation with its choice, armed`() = runTest {
        val plan = PlanJson.parse(app.confirm("כשאני מחבר אוזניות תדליק את הפנס").plan)
        val text = AutomationText(trigger = "כשמחברים אוזניות", conditions = null, steps = "פנס: תדליק")
        val saved = app.manager.save(plan, text, AutomationOptions(SavedAutomation.END_RESTORE))!!
        assertEquals(SavedAutomation.END_RESTORE, saved.onEnd)
        assertEquals("כשמחברים אוזניות", saved.nextText)
        assertEquals(FireOutcome.RAN, app.manager.fire(saved.id, event = connected)?.outcome)
        assertEquals(1, app.repository.restores(saved.id).size)
    }

    @Test
    fun `a run is not told when that was asked, and one that failed always is`() = runTest {
        val saved = app.confirm("כשאני מחבר אוזניות תדליק את הפנס")
        app.repository.setOptions(saved.id) { it.copy(notifyAfterRun = false) }
        assertEquals(FireOutcome.RAN, app.manager.fire(saved.id, event = connected)?.outcome)
        assertTrue(app.notified.isEmpty())
        assertEquals("it is still in the history", 1, app.repository.runs(saved.id).first().size)

        torchWorks = false
        app.clock.now = app.clock.now.plusSeconds(120)
        assertEquals(FireOutcome.FAILED, app.manager.fire(saved.id, event = connected)?.outcome)
        assertEquals(listOf(FireOutcome.FAILED), app.notified.map { it.outcome })
    }

    @Test
    fun `an automation set to keep keeps nothing to put back`() = runTest {
        val saved = app.confirm("כשאני מחבר אוזניות תדליק את הפנס")
        app.manager.fire(saved.id, event = connected)
        assertTrue(app.repository.restores(saved.id).isEmpty())
        assertNull(app.manager.fire(saved.id, event = disconnected))
        assertTrue(torchOn)
    }

    @Test
    fun `all of Shabbat puts back what it changed, and an hour before it does not`() {
        fun end(tool: String) = AutomationManager.byDefault(PlanCall(tool)).onEnd
        assertEquals(SavedAutomation.END_RESTORE, end("trigger.shabbat.during"))
        assertEquals(SavedAutomation.END_KEEP, end("trigger.shabbat.before"))
    }

    @Test
    fun `an automation that lasts until an hour puts back at an alarm of its own`() = runTest {
        val saved = app.confirm("כל יום מתשע בבוקר עד חמש אחר הצהריים תדליק את הפנס")
        assertEquals("it was asked for", SavedAutomation.END_RESTORE, saved.onEnd)
        assertEquals("ב-17:00", app.manager.end(PlanJson.parse(saved.plan))?.text)
        val nine = Instant.parse("2026-12-16T07:00:00Z")
        val five = Instant.parse("2026-12-16T15:00:00Z")
        app.clock.now = nine
        assertEquals(FireOutcome.RAN, app.manager.fire(saved.id, armedAt = nine)?.outcome)
        assertTrue(torchOn)
        val alarm = AutomationManager.END_ALARM + saved.id
        assertEquals(five, alarms.set[alarm])

        // The phone was off when it ended: the alarm is set again, in the past, and comes at once.
        app.db.close()
        alarms.set.clear()
        app = Process()
        app.clock.now = five.plusSeconds(600)
        app.manager.restoreAlarms()
        assertEquals(five, alarms.set[alarm])
        assertEquals(FireOutcome.RESTORED, app.manager.fire(alarm, armedAt = five)?.outcome)
        assertFalse(torchOn)
        assertNull("only once", app.manager.fire(alarm, armedAt = five))
    }

    @Test
    fun `an end that was never heard puts back at the next one what was there before the first run`() = runTest {
        val saved = app.confirm("כל יום מתשע בבוקר עד חמש אחר הצהריים תדליק את הפנס")
        val nine = Instant.parse("2026-12-16T07:00:00Z")
        app.clock.now = nine
        app.manager.fire(saved.id, armedAt = nine)
        val tomorrow = nine.plusSeconds(24 * 3600)
        app.clock.now = tomorrow
        app.manager.fire(saved.id, armedAt = tomorrow)
        val alarm = AutomationManager.END_ALARM + saved.id
        assertEquals(Instant.parse("2026-12-17T15:00:00Z"), alarms.set[alarm])
        assertTrue(app.repository.restores(saved.id).single().previous.contains("\"off\""))
        // Too early for it: it waits on.
        assertNull(app.manager.fire(alarm))
        assertTrue(torchOn)
        app.manager.delete(saved.id)
        assertFalse(alarm in alarms.set)
    }

    @Test
    fun `a time that begins during another one and lasts longer puts back at its own end`() = runTest {
        val saved = app.confirm("כל יום מתשע בבוקר עד חמש אחר הצהריים תדליק את הפנס")
        val nine = Instant.parse("2026-12-16T07:00:00Z")
        app.clock.now = nine
        app.manager.fire(saved.id, armedAt = nine)
        // As a second meeting in the calendar does: from 16:00 to 18:00.
        val four = Instant.parse("2026-12-16T14:00:00Z")
        val answer = """{"end":{"at":"2026-12-16T18:00+02:00","text":"ב-18:00"}}"""
        app.repository.armed(saved.id, Arming(four.toEpochMilli(), "ב-16:00", answer))
        app.clock.now = four
        assertEquals(FireOutcome.RAN, app.manager.fire(saved.id, armedAt = four)?.outcome)
        val alarm = AutomationManager.END_ALARM + saved.id
        val six = Instant.parse("2026-12-16T16:00:00Z")
        assertEquals(six, alarms.set[alarm])
        assertTrue(app.repository.restores(saved.id).single().previous.contains("\"off\""))

        app.clock.now = Instant.parse("2026-12-16T15:00:00Z")
        assertNull("the first one ended, and the second goes on", app.manager.fire(alarm))
        assertTrue(torchOn)
        app.clock.now = six
        assertEquals(FireOutcome.RESTORED, app.manager.fire(alarm)?.outcome)
        assertFalse(torchOn)
    }

    @Test
    fun `back to back, the end of the first and the second go in a row, and either order is right`() = runTest {
        val saved = app.confirm("כל יום מתשע בבוקר עד חמש אחר הצהריים תדליק את הפנס")
        val alarm = AutomationManager.END_ALARM + saved.id
        assertEquals(WorkAutomationQueue.workOf(saved.id), WorkAutomationQueue.workOf(alarm))

        val nine = Instant.parse("2026-12-16T07:00:00Z")
        val five = Instant.parse("2026-12-16T15:00:00Z")
        val six = Instant.parse("2026-12-16T16:00:00Z")
        val seven = Instant.parse("2026-12-16T17:00:00Z")
        suspend fun begin(at: Instant, answer: String) {
            app.repository.armed(saved.id, Arming(at.toEpochMilli(), "עכשיו", answer))
            assertEquals(FireOutcome.RAN, app.manager.fire(saved.id, armedAt = at)?.outcome)
        }
        app.clock.now = nine
        app.manager.fire(saved.id, armedAt = nine)

        // The next one begins, and then comes the end of the one before.
        app.clock.now = five
        begin(five, """{"end":{"at":"2026-12-16T18:00+02:00","text":"ב-18:00"}}""")
        assertNull(app.manager.fire(alarm, armedAt = five))
        assertTrue(torchOn)

        // The other way around.
        app.clock.now = six
        assertEquals(FireOutcome.RESTORED, app.manager.fire(alarm, armedAt = six)?.outcome)
        begin(six, """{"end":{"at":"2026-12-16T19:00+02:00","text":"ב-19:00"}}""")
        assertTrue(torchOn)
        assertEquals(seven, alarms.set[alarm])
        assertTrue(app.repository.restores(saved.id).single().previous.contains("\"off\""))
    }

    @Test
    fun `the end of one leaves what another holds, and the last of them puts it back`() = runTest {
        val headphones = app.confirm("כשאני מחבר אוזניות תדליק את הפנס")
        app.manager.setOnEnd(headphones.id, SavedAutomation.END_RESTORE)
        val daily = app.confirm("כל יום מתשע בבוקר עד חמש אחר הצהריים תדליק את הפנס")
        app.manager.fire(headphones.id, event = connected)
        val nine = Instant.parse("2026-12-16T07:00:00Z")
        app.clock.now = nine
        assertEquals(FireOutcome.RAN, app.manager.fire(daily.id, armedAt = nine)?.outcome)

        assertNull(app.manager.fire(headphones.id, event = disconnected))
        assertTrue("it is on until five", torchOn)
        val five = Instant.parse("2026-12-16T15:00:00Z")
        app.clock.now = five
        assertEquals(
            FireOutcome.RESTORED,
            app.manager.fire(AutomationManager.END_ALARM + daily.id, armedAt = five)?.outcome,
        )
        assertFalse("as it was before the first of them", torchOn)
    }

    @Test
    fun `deleting it before its end puts back at once what it changed`() = runTest {
        val saved = app.confirm("כל יום מתשע בבוקר עד חמש אחר הצהריים תדליק את הפנס")
        val nine = Instant.parse("2026-12-16T07:00:00Z")
        app.clock.now = nine
        app.manager.fire(saved.id, armedAt = nine)
        assertTrue(torchOn)
        app.manager.delete(saved.id)
        assertFalse(torchOn)
        assertNull(app.repository.get(saved.id))
        assertTrue(app.repository.restoreEnds().isEmpty())
        assertFalse(AutomationManager.END_ALARM + saved.id in alarms.set)
    }

    /** One run of the app: the database, the automations and the engine, as a new process builds them. */
    private inner class Process {
        val db = OzerDatabase.create(context)
        val clock = TestClock(this@AutomationEndTest.clock.instant(), zone)
        val repository = AutomationsRepository(db, clock)
        val notified = mutableListOf<AutomationRun>()
        lateinit var engine: AssistantEngine
        val manager = AutomationManager(
            repository = repository,
            runner = { engine.automations() },
            paused = { false },
            alarms = alarms,
            notifier = { _, run -> notified += run },
            clock = clock,
            laters = PrefsLaterRuns(context.getSharedPreferences("later_end_test", Context.MODE_PRIVATE)),
        )

        init {
            val store = PackStore(File(folder.root, "imported"))
            engine = EngineFactory(context.assets, store)
                .create(listOf(Torch()), NoLauncher, AllCapabilities, clock, automations = manager, later = manager)
        }

        /** Says [text], confirms the automation the assistant offers, and returns it as it was saved. */
        suspend fun confirm(text: String): SavedAutomation {
            val before = repository.all().map { it.id }.toSet()
            val asked = engine.handle(Request(text, now = now)) as Response.NeedsConfirmation
            assertEquals(Response.Done("שמרתי את האוטומציה."), engine.confirm(asked.token))
            return repository.all().single { it.id !in before }
        }
    }

    /** `torch.set` on [torchOn], which answers how to put it back, as the app's does. */
    private inner class Torch : Builtin {
        override val id = "torch.set"

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            val before = torchOn
            val on = args["state"]?.toString() != "off"
            if (context.dryRun) return BuiltinResult(data = mapOf("state" to if (on) "on" else "off"))
            if (!torchWorks) return BuiltinResult.fail("torch busy")
            torchOn = on
            return BuiltinResult(
                data = mapOf("state" to if (on) "on" else "off"),
                undo = { torchOn = before },
                restore = Restore(id, mapOf("state" to if (before) "on" else "off")),
            )
        }
    }

    private class TestClock(var now: Instant, private val zone: ZoneId) : Clock() {
        override fun getZone(): ZoneId = zone

        override fun withZone(zone: ZoneId): Clock = TestClock(now, zone)

        override fun instant(): Instant = now
    }

    private class RecordingQueue : AutomationQueue {
        val fired = mutableListOf<Pair<String, Map<String, Any?>?>>()

        override suspend fun fire(id: String, armedAt: Instant?, event: Map<String, Any?>?) {
            fired += id to event
        }

        override suspend fun rearmAll() = Unit

        override suspend fun runNow(id: String) = Unit
    }

    private class Alarms : AutomationAlarms {
        val set = mutableMapOf<String, Instant>()

        override fun set(id: String, at: Instant) {
            set[id] = at
        }

        override fun cancel(id: String) {
            set -= id
        }
    }

    private object NoLauncher : IntentLauncher {
        override suspend fun launch(intent: ResolvedIntent): LaunchResult = LaunchResult.Launched
    }
}
