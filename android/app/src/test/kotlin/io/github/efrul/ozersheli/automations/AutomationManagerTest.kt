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
import io.github.efrul.ozersheli.engine.AutomationRun
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.FireOutcome
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Response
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

/** Saving, arming and running automations with the real engine and packs, a test clock and recorded alarms. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AutomationManagerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("Asia/Jerusalem")

    // Wednesday 2026-12-16 08:00 in Israel.
    private val clock = TestClock(Instant.parse("2026-12-16T06:00:00Z"), zone)
    private val now = LocalDateTime.of(2026, 12, 16, 8, 0)

    private lateinit var db: OzerDatabase
    private lateinit var repository: AutomationsRepository
    private lateinit var manager: AutomationManager
    private lateinit var engine: AssistantEngine
    private val alarms = RecordingAlarms()
    private val notified = mutableListOf<AutomationRun>()
    private val torch = Recording("torch.set")
    private var paused = false

    @Before
    fun setUp() {
        db = OzerDatabase.inMemory(context)
        repository = AutomationsRepository(db, clock)
        manager = AutomationManager(
            repository = repository,
            runner = { engine.automations() },
            paused = { paused },
            alarms = alarms,
            notifier = { _, run -> notified += run },
            clock = clock,
        )
        val store = PackStore(File(folder.root, "imported"))
        engine = EngineFactory(context.assets, store)
            .create(listOf(torch), NoLauncher, AllCapabilities, clock, automations = manager)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `a confirmed automation is saved and armed, runs when its alarm goes off, and is armed again`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תדליק את הפנס")
        assertEquals("כל יום ב-07:00: פנס: תדליק", saved.title)
        val tomorrow = Instant.parse("2026-12-17T05:00:00Z")
        assertEquals(tomorrow, alarms.armed[saved.id])
        assertEquals(tomorrow.toEpochMilli(), saved.nextAt)
        assertEquals("כל יום ב-07:00", saved.nextText)

        clock.now = tomorrow.plusMillis(300)
        val run = manager.fire(saved.id, armedAt = tomorrow)
        assertEquals(FireOutcome.RAN, run?.outcome)
        assertEquals(1, torch.calls.size)
        assertEquals(listOf(FireOutcome.RAN), notified.map { it.outcome })

        val after = repository.get(saved.id)!!
        assertEquals(1, after.runs)
        assertEquals(clock.millis(), after.lastRunAt)
        assertTrue(after.enabled)
        val dayAfter = Instant.parse("2026-12-18T05:00:00Z")
        assertEquals(dayAfter, alarms.armed[saved.id])
        assertEquals(dayAfter.toEpochMilli(), after.nextAt)
        val history = repository.runs(saved.id).first().single()
        assertEquals("ran", history.outcome)
        assertTrue(history.steps.orEmpty(), history.steps.orEmpty().contains("torch.set"))
    }

    @Test
    fun `while automations are paused a firing is recorded and runs nothing`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תדליק את הפנס")
        paused = true
        val tomorrow = Instant.parse("2026-12-17T05:00:00Z")
        clock.now = tomorrow
        assertEquals(FireOutcome.PAUSED, manager.fire(saved.id, tomorrow)?.outcome)
        assertTrue(torch.calls.isEmpty())
        assertTrue(notified.isEmpty())
        assertEquals(0, repository.get(saved.id)?.runs)
        assertEquals(listOf("paused"), repository.runs(saved.id).first().map { it.outcome })
        assertEquals(Instant.parse("2026-12-18T05:00:00Z"), alarms.armed[saved.id])
    }

    @Test
    fun `a one-time automation turns off after it runs and keeps no alarm`() = runTest {
        val saved = confirm("בשבע בבוקר תדליק את הפנס")
        assertEquals("פעם אחת, ב-07:00: פנס: תדליק", saved.title)
        val tomorrow = Instant.parse("2026-12-17T05:00:00Z")
        clock.now = tomorrow
        assertEquals(FireOutcome.RAN, manager.fire(saved.id, tomorrow)?.outcome)
        val after = repository.get(saved.id)!!
        assertFalse(after.enabled)
        assertNull(after.nextAt)
        assertNull(alarms.armed[saved.id])
    }

    @Test
    fun `every automation is armed again after a reboot, and a deleted one never fires`() = runTest {
        val daily = confirm("כל יום בשבע בבוקר תדליק את הפנס")
        val evening = confirm("כל ערב בעשר תכבה את הפנס")
        alarms.armed.clear()
        manager.rearmAll()
        assertEquals(Instant.parse("2026-12-17T05:00:00Z"), alarms.armed[daily.id])
        assertEquals(Instant.parse("2026-12-16T20:00:00Z"), alarms.armed[evening.id])

        // Turned off, it has no alarm; turned on again, it has.
        manager.setEnabled(daily.id, false)
        assertNull(alarms.armed[daily.id])
        manager.setEnabled(daily.id, true)
        assertEquals(Instant.parse("2026-12-17T05:00:00Z"), alarms.armed[daily.id])

        manager.delete(evening.id)
        assertNull(alarms.armed[evening.id])
        assertNull(manager.fire(evening.id))
        assertTrue(torch.calls.isEmpty())
    }

    /** Says [text], confirms the automation the assistant offers, and returns it as it was saved. */
    private suspend fun confirm(text: String): SavedAutomation {
        val before = repository.all().map { it.id }.toSet()
        val asked = engine.handle(Request(text, now = now)) as Response.NeedsConfirmation
        assertEquals(Response.Done("שמרתי את האוטומציה."), engine.confirm(asked.token))
        return repository.all().single { it.id !in before }
    }

    private class TestClock(var now: Instant, private val zone: ZoneId) : Clock() {
        override fun getZone(): ZoneId = zone

        override fun withZone(zone: ZoneId): Clock = TestClock(now, zone)

        override fun instant(): Instant = now
    }

    private class RecordingAlarms : AutomationAlarms {
        val armed = mutableMapOf<String, Instant>()

        override fun set(id: String, at: Instant) {
            armed[id] = at
        }

        override fun cancel(id: String) {
            armed.remove(id)
        }
    }

    private class Recording(override val id: String) : Builtin {
        val calls = mutableListOf<Map<String, Any?>>()

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            calls += args
            return BuiltinResult(data = args)
        }
    }

    private object NoLauncher : IntentLauncher {
        override suspend fun launch(intent: ResolvedIntent): LaunchResult = LaunchResult.Launched
    }
}
