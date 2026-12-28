package io.github.efrul.ozersheli.automations

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.builtins.AlarmWatch
import io.github.efrul.ozersheli.builtins.TriggerAlarm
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
import io.github.efrul.ozersheli.platform.Unattended
import kotlinx.coroutines.currentCoroutineContext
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
import java.time.Duration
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
    private val asked = mutableMapOf<String, Duration>()
    private val torch = Recording("torch.set")
    private val settings = Waiting("settings.open")
    private val laters = PrefsLaterRuns(context.getSharedPreferences("later_test", Context.MODE_PRIVATE))
    private var paused = false
    private var deviceZone = zone
    private var alarmClock: LocalDateTime? = LocalDateTime.of(2026, 12, 17, 6, 30)

    @Before
    fun setUp() {
        db = OzerDatabase.inMemory(context)
        repository = AutomationsRepository(db, clock)
        manager = AutomationManager(
            repository = repository,
            runner = { engine.automations() },
            paused = { paused },
            alarms = alarms,
            notifier = object : AutomationNotifier {
                override fun ran(automation: SavedAutomation, run: AutomationRun) {
                    notified += run
                }

                override fun asks(later: LaterRun, automation: SavedAutomation, within: Duration) {
                    asked[later.id] = within
                }

                override fun waited(id: String) {
                    asked -= id
                }
            },
            clock = clock,
            laters = laters,
            zone = { deviceZone },
        )
        val store = PackStore(File(folder.root, "imported"))
        engine = EngineFactory(context.assets, store)
            .create(
                listOf(
                    torch,
                    settings,
                    Recording("notify.show"),
                    TriggerAlarm {
                        alarmClock
                    },
                ),
                NoLauncher,
                AllCapabilities,
                clock,
                automations = manager,
                later = manager,
            )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `a confirmed automation is saved and armed, runs when its alarm goes off, and is armed again`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תדליק את הפנס")
        assertEquals("כל יום ב-07:00: פנס: תדליק", saved.title)
        // And in the parts its card shows.
        assertEquals("כל יום ב-07:00", saved.whenText)
        assertNull(saved.ifText)
        assertEquals("פנס: תדליק", saved.thenText)
        assertEquals("trigger.time.at", saved.triggerTool)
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
    fun `an automation of the alarm clock moves with it, and waits for the next one`() = runTest {
        val saved = confirm("כשהשעון המעורר מצלצל תדליק את הפנס")
        assertEquals("בכל פעם שהשעון המעורר מצלצל: פנס: תדליק", saved.title)
        assertEquals(Instant.parse("2026-12-17T04:30:00Z"), alarms.armed[saved.id])

        alarmClock = LocalDateTime.of(2026, 12, 17, 5, 45)
        manager.rearmFollowing()
        assertEquals("the calendar is something else", Instant.parse("2026-12-17T04:30:00Z"), alarms.armed[saved.id])
        manager.rearmFollowing(AlarmWatch.ALARM)
        val early = Instant.parse("2026-12-17T03:45:00Z")
        assertEquals(early, alarms.armed[saved.id])

        clock.now = early
        assertEquals(FireOutcome.RAN, manager.fire(saved.id, early)?.outcome)
        assertNull("the phone still tells of the alarm that rings", alarms.armed[saved.id])
        assertTrue(repository.get(saved.id)!!.enabled)
        alarmClock = LocalDateTime.of(2026, 12, 18, 6, 30)
        manager.rearmFollowing(AlarmWatch.ALARM)
        assertEquals(Instant.parse("2026-12-18T04:30:00Z"), alarms.armed[saved.id])
    }

    @Test
    fun `one said to put back what it changed is saved so`() = runTest {
        val saved = confirm("כשאני מחבר אוזניות תדליק את הפנס ותחזיר כשאני מנתק")
        assertEquals("trigger.headphones", saved.triggerTool)
        assertEquals("פנס: תדליק", saved.thenText)
        assertEquals(SavedAutomation.END_RESTORE, saved.onEnd)
        assertEquals(SavedAutomation.END_KEEP, confirm("כשאני מחבר אוזניות תדליק את הפנס").onEnd)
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

    @Test
    fun `after a reboot the stored alarms are set again without the engine, and a time missed meanwhile is skipped`() =
        runTest {
            val daily = confirm("כל יום בשבע בבוקר תדליק את הפנס")
            val evening = confirm("כל ערב בעשר תכבה את הפנס")
            val off = confirm("כל יום בשמונה בערב תדליק את הפנס")
            manager.setEnabled(off.id, false)

            // The phone was off at 22:00, and is back at 23:00.
            clock.now = Instant.parse("2026-12-16T21:00:00Z")
            alarms.armed.clear()
            val noEngine = AutomationManager(
                repository = repository,
                runner = { error("the engine is not built yet") },
                paused = { false },
                alarms = alarms,
                notifier = { _, _ -> },
                clock = clock,
            )
            assertEquals(1, noEngine.restoreAlarms())
            assertEquals(mapOf(daily.id to Instant.parse("2026-12-17T05:00:00Z")), alarms.armed.toMap())
            assertTrue("the evening one was missed an hour ago", noEngine.missed(Duration.ofHours(1)))
            assertFalse(noEngine.missed(Duration.ofHours(2)))

            // With the engine, the evening one is armed for the next evening, and did not run late.
            manager.rearmAll()
            assertFalse(manager.missed(Duration.ZERO))
            assertEquals(Instant.parse("2026-12-17T20:00:00Z"), alarms.armed[evening.id])
            assertNull(alarms.armed[off.id])
            assertTrue(torch.calls.isEmpty())
        }

    @Test
    fun `an alarm the automation is no longer armed for runs nothing`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תדליק את הפנס")
        val tomorrow = Instant.parse("2026-12-17T05:00:00Z")
        clock.now = tomorrow
        assertEquals(FireOutcome.RAN, manager.fire(saved.id, tomorrow)?.outcome)

        // The same alarm once more, as when its work is retried after the process died: it already ran.
        assertNull(manager.fire(saved.id, tomorrow))
        assertEquals(1, torch.calls.size)
        assertEquals(1, repository.runs(saved.id).first().size)
        val dayAfter = Instant.parse("2026-12-18T05:00:00Z")
        assertEquals(dayAfter, alarms.armed[saved.id])

        // In New York 07:00 comes seven hours later. Armed anew there, it runs at 07:00 New York time, and the alarm of
        // 07:00 in Israel, if it still went off, runs nothing.
        deviceZone = ZoneId.of("America/New_York")
        manager.rearmAll()
        val newYork = Instant.parse("2026-12-17T12:00:00Z")
        assertEquals(newYork, alarms.armed[saved.id])
        clock.now = newYork
        assertEquals(FireOutcome.RAN, manager.fire(saved.id, newYork)?.outcome)
        clock.now = dayAfter
        assertNull(manager.fire(saved.id, dayAfter))
        assertEquals(2, torch.calls.size)
        val next = Instant.parse("2026-12-18T12:00:00Z")
        assertEquals(next, alarms.armed[saved.id])
        assertEquals(next.toEpochMilli(), repository.get(saved.id)?.nextAt)
    }

    @Test
    fun `turning an automation off disarms it without waiting for the engine`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תדליק את הפנס")
        val noEngine = AutomationManager(
            repository = repository,
            runner = { error("the engine is not built yet") },
            paused = { false },
            alarms = alarms,
            notifier = { _, _ -> },
            clock = clock,
        )
        assertFalse(noEngine.setEnabled(saved.id, false)!!.enabled)
        assertNull(alarms.armed[saved.id])
        assertNull(repository.get(saved.id)?.nextAt)
    }

    @Test
    fun `an automation that waits for an event is armed for it without an alarm, and runs each time it comes`() =
        runTest {
            val saved = confirm("כשאני מחבר אוזניות תדליק את הפנס")
            assertEquals("בכל פעם שמחברים אוזניות: פנס: תדליק", saved.title)
            assertNull(saved.nextAt)
            assertNull(alarms.armed[saved.id])
            assertEquals("כשמחברים אוזניות", saved.nextText)
            assertTrue(saved.nextData.orEmpty(), saved.nextData.orEmpty().contains("\"watch\":\"headphones\""))
            assertEquals(listOf(saved.id), repository.watchingNow().map { it.id })

            // Not the event it waits for: nothing runs, nothing is recorded.
            val off = mapOf("watch" to "headphones", "state" to "disconnected")
            assertNull(manager.fire(saved.id, event = off))
            assertTrue(repository.runs(saved.id).first().isEmpty())

            val on = mapOf("watch" to "headphones", "state" to "connected")
            assertEquals(FireOutcome.RAN, manager.fire(saved.id, event = on)?.outcome)
            assertEquals(1, torch.calls.size)
            val after = repository.get(saved.id)!!
            assertEquals(1, after.runs)
            assertNull(after.nextAt)
            assertEquals("כשמחברים אוזניות", after.nextText)
            assertEquals("still waits for the next time", listOf(saved.id), repository.watchingNow().map { it.id })

            // Again after the cooldown, and still after a reboot.
            clock.now = clock.now.plusSeconds(120)
            assertEquals(FireOutcome.RAN, manager.fire(saved.id, event = on)?.outcome)
            manager.rearmAll()
            assertEquals(listOf(saved.id), repository.watchingNow().map { it.id })
            assertNull(alarms.armed[saved.id])

            // Turned off, it waits for nothing.
            manager.setEnabled(saved.id, false)
            assertTrue(repository.watchingNow().isEmpty())
            clock.now = clock.now.plusSeconds(120)
            assertNull(manager.fire(saved.id, event = on))
            assertEquals(2, torch.calls.size)
        }

    @Test
    fun `an event is handed to the automations that wait for it, with its values for the steps`() = runTest {
        val headphones = confirm("כשאני מחבר אוזניות תדליק את הפנס")
        val car = confirm("כשאני נכנס לאוטו תדליק את הפנס")
        val daily = confirm("כל יום בשבע בבוקר תדליק את הפנס")
        val queue = RecordingQueue()
        val events = AutomationEvents(repository, queue)

        val connected = mapOf("watch" to "headphones", "state" to "connected")
        assertEquals(listOf(headphones.id), events.dispatch(connected))
        val mazda = mapOf("watch" to "bluetooth", "state" to "connected", "device" to "Mazda", "class" to 0x0420)
        assertEquals(listOf(car.id), events.dispatch(mazda))
        val speaker = mapOf("watch" to "bluetooth", "state" to "connected", "device" to "JBL", "class" to 0x0414)
        assertTrue(events.dispatch(speaker).isEmpty())
        assertEquals(listOf(headphones.id to connected, car.id to mazda), queue.fired)
        assertFalse(daily.id in queue.fired.map { it.first })

        // The queue runs it: the trigger's answer and the event's values reach the run.
        val run = manager.fire(car.id, event = mazda)!!
        assertEquals(FireOutcome.RAN, run.outcome)
        assertEquals("Mazda", run.trigger["device"])
        assertEquals("כשהטלפון מתחבר לרכב בבלוטות'", run.trigger["text"])

        manager.setEnabled(headphones.id, false)
        assertTrue(events.dispatch(connected).isEmpty())
    }

    @Test
    fun `the steps after a long wait run at their time, also after a restart`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תדליק את הפנס ואחרי חמש דקות תכבה אותו")
        val tomorrow = Instant.parse("2026-12-17T05:00:00Z")
        clock.now = tomorrow
        assertEquals(FireOutcome.RAN, manager.fire(saved.id, armedAt = tomorrow)?.outcome)
        assertEquals(1, torch.calls.size)
        val waiting = laters.all().single()
        assertEquals(saved.id, waiting.automationId)
        assertEquals(tomorrow.plusSeconds(300), alarms.armed[waiting.id])

        // A reboot clears the alarms.
        alarms.armed.clear()
        manager.restoreAlarms()
        assertEquals(tomorrow.plusSeconds(300), alarms.armed[waiting.id])

        clock.now = tomorrow.plusSeconds(300)
        assertEquals(FireOutcome.RAN, manager.fire(waiting.id)?.outcome)
        assertEquals(listOf("on", "off"), torch.calls.map { it["state"] })
        assertNull("only once", manager.fire(waiting.id))
        assertEquals(1, repository.get(saved.id)?.runs)
        assertEquals(2, repository.runs(saved.id).first().size)
    }

    @Test
    fun `turning an automation off takes back the steps that wait`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תדליק את הפנס ואחרי חמש דקות תכבה אותו")
        clock.now = Instant.parse("2026-12-17T05:00:00Z")
        manager.fire(saved.id, armedAt = clock.now)
        val waiting = laters.all().single().id
        manager.setEnabled(saved.id, false)
        assertTrue(laters.all().isEmpty())
        assertNull(alarms.armed[waiting])
        assertNull(manager.fire(waiting))
        assertEquals(1, torch.calls.size)
    }

    @Test
    fun `turned off while its steps run, the rest does not wait`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תדליק את הפנס ואחרי חמש דקות תכבה אותו")
        clock.now = Instant.parse("2026-12-17T05:00:00Z")
        torch.during = { manager.setEnabled(saved.id, false) }
        assertEquals(FireOutcome.RAN, manager.fire(saved.id, armedAt = clock.now)?.outcome)
        assertEquals(1, torch.calls.size)
        assertTrue(laters.all().isEmpty())
        assertTrue(alarms.armed.isEmpty())
    }

    @Test
    fun `one that asks first runs only once it is approved`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תדליק את הפנס")
        repository.setOptions(saved.id) { it.copy(askFirst = true) }
        val tomorrow = Instant.parse("2026-12-17T05:00:00Z")
        clock.now = tomorrow
        assertEquals(FireOutcome.ASKED, manager.fire(saved.id, armedAt = tomorrow)?.outcome)
        val question = LaterRun.ask(saved.id)
        assertEquals(mapOf(question to Duration.ofHours(2)), asked.toMap())
        assertTrue(torch.calls.isEmpty())
        assertNull("a question has no alarm, which would run it", alarms.armed[question])

        // After a reboot it is asked again, for what is left of its time.
        asked.clear()
        clock.now = tomorrow.plus(Duration.ofMinutes(30))
        manager.restoreAlarms()
        assertEquals(mapOf(question to Duration.ofMinutes(90)), asked.toMap())
        assertNull(alarms.armed[question])

        assertEquals(FireOutcome.RAN, manager.fire(question)?.outcome)
        assertEquals(1, torch.calls.size)
        assertTrue(asked.isEmpty())
        assertNull("only once", manager.fire(question))
        assertEquals(listOf("ran", "asked"), repository.runs(saved.id).first().map { it.outcome })
        assertEquals(listOf(FireOutcome.RAN), notified.map { it.outcome })
        assertEquals(1, repository.get(saved.id)?.runs)
    }

    @Test
    fun `one that asks first runs nothing after a no, after two hours, or once it is off`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תדליק את הפנס")
        repository.setOptions(saved.id) { it.copy(askFirst = true) }
        val question = LaterRun.ask(saved.id)
        suspend fun ask(day: Int) {
            clock.now = Instant.parse("2026-12-${day}T05:00:00Z")
            assertEquals(FireOutcome.ASKED, manager.fire(saved.id, armedAt = clock.now)?.outcome)
            assertEquals(setOf(question), asked.keys.toSet())
        }
        ask(17)
        manager.cancelLater(question)
        assertNull(manager.fire(question))

        ask(18)
        clock.now = clock.now.plus(Duration.ofHours(3))
        assertNull(manager.fire(question))

        ask(19)
        manager.setEnabled(saved.id, false)
        assertTrue(asked.isEmpty())
        assertNull(manager.fire(question))
        assertTrue(torch.calls.isEmpty())
    }

    @Test
    fun `a request waits too, and undoing it takes back what is left`() = runTest {
        val said = engine.handle(Request("תדליק את הפנס ואחרי שעה תכבה אותו", now = now))
        assertTrue(said.toString(), said is Response.Done)
        val waiting = laters.all().single()
        assertNull(waiting.automationId)
        assertEquals(clock.now.plusSeconds(3600), alarms.armed[waiting.id])
        engine.undo()
        assertTrue(laters.all().isEmpty())
        assertNull(alarms.armed[waiting.id])
    }

    @Test
    fun `run now runs the steps by hand, even when it is off, and records it without changing its state`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תדליק את הפנס")
        val off = manager.setEnabled(saved.id, false)!!
        assertNull(alarms.armed[saved.id])

        val run = manager.runNow(saved.id)
        assertEquals(FireOutcome.MANUAL, run?.outcome)
        assertEquals(1, torch.calls.size)
        assertEquals(listOf("manual"), repository.runs(saved.id).first().map { it.outcome })
        assertEquals(off, repository.get(saved.id))
        assertNull("its alarm stays as it was", alarms.armed[saved.id])
        assertTrue("a run by hand is not notified", notified.isEmpty())
        assertNull(manager.runNow("gone"))

        // From a shortcut on the home screen nothing else shows what the steps said.
        val fromShortcut = manager.runNow(saved.id, notify = true)
        assertEquals(listOf(fromShortcut), notified)
        assertEquals(FireOutcome.MANUAL, fromShortcut?.outcome)

        assertEquals("מצב בוקר", manager.rename(saved.id, "מצב בוקר")?.name)
    }

    @Test
    fun `a screen that a run leaves waiting for a tap is told once, by its own notification`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תפתח את הגדרות הוויפי")
        val both = confirm("כל יום בשמונה בבוקר תדליק את הפנס ותפתח את הגדרות הוויפי")
        val tomorrow = Instant.parse("2026-12-17T05:00:00Z")
        clock.now = tomorrow
        assertEquals(FireOutcome.RAN, manager.fire(saved.id, armedAt = tomorrow)?.outcome)
        assertEquals("nobody looks at the assistant now", listOf("כל יום ב-07:00"), settings.unattended)
        assertTrue("the screen's own notification is enough", notified.isEmpty())
        assertTrue(repository.runs(saved.id).first().single().say.orEmpty().startsWith("הכנתי התראה"))

        manager.runNow(saved.id)
        assertNull("a run by hand opens it at once", settings.unattended.last())

        // With another step that did something, the run is told of too.
        clock.now = Instant.parse("2026-12-17T06:00:00Z")
        manager.fire(both.id, armedAt = clock.now)
        assertEquals(1, notified.size)
    }

    @Test
    fun `a run that only shows a notification is not told of in another one`() = runTest {
        val saved = confirm("כל יום בשבע בבוקר תראה התראה לקחת את התרופה")
        val both = confirm("כל יום בשמונה בבוקר תדליק את הפנס ותראה התראה לקחת את התרופה")
        clock.now = Instant.parse("2026-12-17T05:00:00Z")
        assertEquals(FireOutcome.RAN, manager.fire(saved.id, armedAt = clock.now)?.outcome)
        assertTrue(notified.isEmpty())
        clock.now = Instant.parse("2026-12-17T06:00:00Z")
        manager.fire(both.id, armedAt = clock.now)
        assertEquals("the torch is news", 1, notified.size)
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

    private class RecordingQueue : AutomationQueue {
        val fired = mutableListOf<Pair<String, Map<String, Any?>?>>()

        override suspend fun fire(id: String, armedAt: Instant?, event: Map<String, Any?>?) {
            fired += id to event
        }

        override suspend fun rearmAll() = Unit

        override suspend fun runNow(id: String) = Unit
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

        /** What happens on the phone while the step runs. */
        var during: suspend () -> Unit = {}

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            calls += args
            during()
            return BuiltinResult(data = args)
        }
    }

    /** A builtin whose screen waits for a tap when nobody looks at the assistant; [unattended] is by whose run. */
    private class Waiting(override val id: String) : Builtin {
        val unattended = mutableListOf<String?>()

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            val run = currentCoroutineContext()[Unattended]
            if (!context.dryRun) unattended += run?.title
            return BuiltinResult(data = args, waiting = run != null)
        }
    }

    private object NoLauncher : IntentLauncher {
        override suspend fun launch(intent: ResolvedIntent): LaunchResult = LaunchResult.Launched
    }
}
