package io.github.efrul.ozersheli.reminders

import android.util.Log
import io.github.efrul.ozersheli.automations.AutomationManager
import io.github.efrul.ozersheli.automations.AutomationQueue
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.stopwatch.Stopwatch
import io.github.efrul.ozersheli.stopwatch.Timers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.Duration

/**
 * Sets again what Android clears without telling the app: the alarms of the reminders, the calendar's events and the
 * automations, the notifications of the stopwatch and the timers, and the timers' alarms. A reboot clears them, and so
 * does a force stop, which some manufacturers do to every app whose window closes or a few minutes after the screen
 * goes off (docs/platform/automation.md §2).
 */
class AlarmRestorer(
    private val reminders: RemindersRepository,
    private val scheduler: ReminderScheduler,
    private val automations: AutomationManager,
    private val queue: AutomationQueue,
    private val stopwatch: Stopwatch,
    private val timers: Timers,
    private val events: suspend () -> Unit,
    private val minyanim: suspend () -> Unit,
    private val widgets: suspend () -> Unit,
    private val wasForceStopped: () -> Boolean,
) {
    /**
     * For each start of the process, whatever started it: before Android 15 nothing tells an app that its alarms are
     * gone, and setting one that is still set changes nothing.
     */
    suspend fun onProcessStart() {
        restore()
        part("what a force stop cleared") {
            val stopped = wasForceStopped()
            // An automation whose time passed without its alarm has nothing left that arms its next time. Right after a
            // force stop that is every one that is late. Otherwise the alarm of one may be what started this process,
            // and arming it anew before its run gets to it would skip the run.
            if (automations.missed(if (stopped) Duration.ZERO else RUN_STARTS_WITHIN)) queue.rearmAll()
            if (stopped) {
                // Android ends the process first, and clears its alarms when a broadcast about it comes around. A
                // process that the system starts again at once can be up before that, and lose the new ones too.
                delay(CLEARED_WITHIN.toMillis())
                restore()
                // A widget that was about to be drawn still shows what was before: a tap on "בוצע" opens a window of the
                // app for a moment, and the phone stops the app when that closes.
                part("the widgets") { widgets() }
            }
        }
    }

    /** Sets again everything that is stored, without the engine. */
    suspend fun restore() {
        part("the reminders") { scheduler.rescheduleAll(reminders) }
        part("the events") { events() }
        part("the minyanim") { minyanim() }
        part("the automations") { automations.restoreAlarms() }
        part("the stopwatch") { stopwatch.restore() }
        part("the timers") { timers.restore() }
    }

    /** A part that fails is only logged: every start of the process comes here, and the app would not open again. */
    private suspend fun part(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not restore $what", e)
        }
    }

    private companion object {
        const val TAG = "AlarmRestorer"

        /** An inexact alarm can be most of an hour late, and WorkManager then has to start the run. */
        val RUN_STARTS_WITHIN: Duration = Duration.ofHours(1)
        val CLEARED_WITHIN: Duration = Duration.ofSeconds(5)
    }
}
