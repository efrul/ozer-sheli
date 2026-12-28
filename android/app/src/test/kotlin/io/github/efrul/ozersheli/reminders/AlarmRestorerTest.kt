package io.github.efrul.ozersheli.reminders

import android.app.AlarmManager
import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.automations.AutomationAlarms
import io.github.efrul.ozersheli.automations.AutomationManager
import io.github.efrul.ozersheli.automations.AutomationQueue
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.Arming
import io.github.efrul.ozersheli.data.prefs.ReminderRings
import io.github.efrul.ozersheli.data.repo.AutomationsRepository
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.stopwatch.AppTimer
import io.github.efrul.ozersheli.stopwatch.Stopwatch
import io.github.efrul.ozersheli.stopwatch.StopwatchDisplay
import io.github.efrul.ozersheli.stopwatch.StopwatchState
import io.github.efrul.ozersheli.stopwatch.StopwatchStore
import io.github.efrul.ozersheli.stopwatch.TimerAlarms
import io.github.efrul.ozersheli.stopwatch.TimerDisplay
import io.github.efrul.ozersheli.stopwatch.TimerStore
import io.github.efrul.ozersheli.stopwatch.Timers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** What each start of the process sets again, and when the automations have to be armed anew for it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AlarmRestorerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val now = Instant.parse("2026-12-20T08:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    private lateinit var db: OzerDatabase
    private lateinit var reminders: RemindersRepository
    private lateinit var automations: AutomationsRepository

    /** The automations' alarms as they are set, by id. */
    private val alarms = object : AutomationAlarms {
        val set = mutableMapOf<String, Instant>()
        var failing = false

        override fun set(id: String, at: Instant) {
            check(!failing) { "Maximum limit of concurrent alarms 500 reached" }
            set[id] = at
        }

        override fun cancel(id: String) {
            set.remove(id)
        }
    }

    private val queue = object : AutomationQueue {
        var rearmed = 0

        override suspend fun fire(id: String, armedAt: Instant?, event: Map<String, Any?>?) = Unit

        override suspend fun rearmAll() {
            rearmed++
        }

        override suspend fun runNow(id: String) = Unit
    }

    /** How many times the alerts of events were set again. */
    private var eventAlerts = 0
    private var widgetsDrawn = 0

    private val shown = mutableListOf<Long>()
    private val store = object : StopwatchStore {
        override var state = StopwatchState.OFF
    }
    private val display = object : StopwatchDisplay {
        override fun show(state: StopwatchState) {
            shown += state.runningSince ?: -1L
        }

        override fun showStopped(elapsedMillis: Long) = Unit

        override fun hide() = Unit
    }

    private val timers = Timers(
        object : TimerStore {
            override var timers: List<AppTimer> = emptyList()
        },
        clock,
        object : TimerDisplay {
            override fun show(timer: AppTimer) = Unit

            override fun hide(id: String) = Unit
        },
        object : TimerAlarms {
            override fun arm(id: String, at: Long) = Unit

            override fun cancel(id: String) = Unit
        },
    )

    @Before
    fun setUp() {
        db = OzerDatabase.inMemory(context)
        reminders = RemindersRepository(db.reminders(), clock)
        automations = AutomationsRepository(db, clock)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `a start sets everything that is stored, and needs no engine for it`() = runTest {
        reminders.create("כביסה", now + Duration.ofHours(1))
        armed("evening", now + Duration.ofHours(10))
        store.state = StopwatchState(runningSince = 5_000)
        restorer { false }.onProcessStart()
        assertEquals(1, reminderAlarms())
        assertEquals("the alerts of events", 1, eventAlerts)
        assertEquals(mapOf("evening" to now + Duration.ofHours(10)), alarms.set)
        assertEquals(listOf(5_000L), shown)
        assertEquals(0, queue.rearmed)
    }

    /** Only a run arms an automation's next time: one that had no alarm when its time came would never run again. */
    @Test
    fun `an automation that a force stop made late is armed for its next time`() = runTest {
        armed("morning", now - Duration.ofMinutes(5))
        restorer { true }.onProcessStart()
        assertEquals(emptyMap<String, Instant>(), alarms.set)
        assertEquals(1, queue.rearmed)
    }

    @Test
    fun `the automation whose alarm started the process is left to its run`() = runTest {
        armed("now", now)
        restorer { false }.onProcessStart()
        assertEquals(0, queue.rearmed)

        // One that is hours late lost its alarm, also where Android does not say why (before version 11).
        armed("night", now - Duration.ofHours(3))
        restorer { false }.onProcessStart()
        assertEquals(1, queue.rearmed)
    }

    /** Android clears the alarms only when it hears its own broadcast, and the process can be up again before that. */
    @Test
    fun `alarms that the force stop clears a moment late are set once more`() = runTest {
        armed("evening", now + Duration.ofHours(10))
        val restorer = restorer {
            assertEquals("the first time", setOf("evening"), alarms.set.keys)
            alarms.set.clear()
            true
        }
        restorer.onProcessStart()
        assertEquals("and again", setOf("evening"), alarms.set.keys)
    }

    /** A tap on "בוצע" in a widget opens a window for a moment, and closing it stops the app before the redraw. */
    @Test
    fun `the widgets are drawn again after a force stop, and only then`() = runTest {
        restorer { false }.onProcessStart()
        assertEquals(0, widgetsDrawn)
        restorer { true }.onProcessStart()
        assertEquals(1, widgetsDrawn)
    }

    @Test
    fun `a part that fails keeps neither the rest nor the app from starting`() = runTest {
        armed("evening", now + Duration.ofHours(10))
        alarms.failing = true
        store.state = StopwatchState(runningSince = 5_000)
        reminders.create("כביסה", now + Duration.ofHours(1))
        restorer { false }.onProcessStart()
        assertEquals(1, reminderAlarms())
        assertEquals(listOf(5_000L), shown)
    }

    private suspend fun armed(id: String, at: Instant) {
        automations.add(plan = "{}", title = id, id = id)
        automations.armed(id, Arming(at.toEpochMilli(), text = null, data = null))
    }

    private fun TestScope.restorer(wasForceStopped: () -> Boolean): AlarmRestorer {
        val file = File(folder.newFolder(), "rings.preferences_pb")
        val rings = PreferenceDataStoreFactory.create(scope = backgroundScope) { file }
        return AlarmRestorer(
            reminders,
            ReminderScheduler(context, clock, ReminderRings(rings)),
            AutomationManager(
                repository = automations,
                runner = { error("the engine is not built yet") },
                paused = { false },
                alarms = alarms,
                notifier = { _, _ -> },
                clock = clock,
            ),
            queue,
            Stopwatch(store, clock, display),
            timers,
            { eventAlerts++ },
            {},
            { widgetsDrawn++ },
            wasForceStopped,
        )
    }

    private fun reminderAlarms(): Int =
        shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.size
}
