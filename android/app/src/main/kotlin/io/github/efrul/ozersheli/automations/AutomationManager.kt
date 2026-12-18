package io.github.efrul.ozersheli.automations

import android.database.SQLException
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.repo.AutomationsRepository
import io.github.efrul.ozersheli.engine.Automation
import io.github.efrul.ozersheli.engine.AutomationRun
import io.github.efrul.ozersheli.engine.AutomationRunner
import io.github.efrul.ozersheli.engine.AutomationSink
import io.github.efrul.ozersheli.engine.FireOutcome
import io.github.efrul.ozersheli.engine.NextFire
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanFormatException
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.StepReport
import io.github.efrul.ozersheli.engine.Values
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Where saved automations are armed: an exact alarm at [at] for automation [id], which [AutomationReceiver] gets. */
interface AutomationAlarms {
    fun set(id: String, at: Instant)

    fun cancel(id: String)
}

/** Tells the user that an automation's steps ran: what they said, or that one of them failed. */
fun interface AutomationNotifier {
    fun ran(automation: SavedAutomation, run: AutomationRun)
}

/**
 * Saves, arms and runs automations (docs/platform/automation.md): the assistant's [AutomationSink], and what the alarm
 * and boot receivers call. The rules of what runs are the core's ([AutomationRunner]); this keeps the state in Room.
 *
 * - [save] keeps a confirmed automation and arms it.
 * - [arm] asks the automation's trigger when it fires next and sets an exact alarm there. One that is off, done or
 *   gone, or whose trigger waits for an event (a place, the battery), has no alarm.
 * - [fire] runs an automation whose alarm went off when the core's rules allow (on, not paused, under its repeat, out
 *   of its cooldown), records the run and the state after it, tells the user when steps ran, and arms the next time.
 * - [rearmAll] arms every automation again: alarms do not survive a reboot, and a change of clock or time zone moves
 *   them.
 *
 * Times are read in [zone], the device's time zone at that moment: "כל יום ב-07:00" is 07:00 where the phone is.
 */
class AutomationManager(
    private val repository: AutomationsRepository,
    private val runner: suspend () -> AutomationRunner?,
    private val paused: suspend () -> Boolean,
    private val alarms: AutomationAlarms,
    private val notifier: AutomationNotifier,
    private val clock: Clock,
    private val zone: () -> ZoneId = { clock.zone },
) : AutomationSink {
    override suspend fun save(plan: Plan): Boolean = save(plan, "")

    override suspend fun save(plan: Plan, title: String): Boolean {
        val saved = try {
            repository.add(PlanJson.encode(plan), title)
        } catch (_: SQLException) {
            return false
        }
        arm(saved.id)
        return true
    }

    /**
     * Arms automation [id] for the first time its trigger fires after [after], or disarms it when there is none.
     * Returns the automation as it is now, or null when it is gone.
     */
    suspend fun arm(id: String, after: Instant = clock.instant()): SavedAutomation? {
        val saved = repository.get(id) ?: return null.also { alarms.cancel(id) }
        val runner = runner() ?: return saved
        val next = plan(saved)?.let { runner.next(it.automation(saved), ZonedDateTime.ofInstant(after, zone())) }
        if (next is NextFire.At) {
            alarms.set(id, next.at)
            return repository.armed(id, next.at.toEpochMilli(), next.text, Values.toJson(next.data).toString())
        }
        alarms.cancel(id)
        return repository.armed(id, null, null, null)
    }

    /**
     * Automation [id]'s alarm went off; it was armed for [armedAt]. Returns the run, or null when the automation is gone
     * or its plan does not read.
     */
    suspend fun fire(id: String, armedAt: Instant? = null): AutomationRun? {
        val saved = repository.get(id) ?: return null.also { alarms.cancel(id) }
        val runner = runner() ?: return null
        val plan = plan(saved) ?: return null.also { arm(id) }
        val now = clock.instant()
        val trigger = saved.nextData?.let(::data).orEmpty()
        val fired = runner.fire(plan.automation(saved), ZonedDateTime.ofInstant(now, zone()), trigger, paused())
        val state = fired.automation
        val run = fired.run
        val after = repository.fired(id, state.runs, state.lastRun?.toEpochMilli(), state.enabled, run.entry()) ?: saved
        if (run.outcome == FireOutcome.RAN || run.outcome == FireOutcome.FAILED) notifier.ran(after, run)
        // The next time is after the one this alarm was for, even when the alarm came a moment early.
        arm(id, maxOf(now, armedAt ?: now))
        return run
    }

    /** Arms every automation again, and drops runs older than [RUNS_KEPT_DAYS] from the history. */
    suspend fun rearmAll() {
        repository.deleteRunsOlderThan(RUNS_KEPT_DAYS)
        for (automation in repository.all()) arm(automation.id)
    }

    /** Turns automation [id] on (and arms it) or off (and disarms it). */
    suspend fun setEnabled(id: String, enabled: Boolean): SavedAutomation? {
        repository.setEnabled(id, enabled) ?: return null
        return arm(id)
    }

    /** Deletes automation [id] with its history, and its alarm. */
    suspend fun delete(id: String) {
        alarms.cancel(id)
        repository.delete(id)
    }

    private fun plan(saved: SavedAutomation): Plan? = try {
        PlanJson.parse(saved.plan)
    } catch (_: PlanFormatException) {
        null
    }

    private fun data(text: String): Map<String, Any?>? = try {
        @Suppress("UNCHECKED_CAST")
        Values.fromJson(Json.parseToJsonElement(text)) as? Map<String, Any?>
    } catch (_: SerializationException) {
        null
    }

    companion object {
        /** How long the run history is kept. */
        const val RUNS_KEPT_DAYS = 90L

        private fun Plan.automation(saved: SavedAutomation) =
            Automation(saved.id, this, saved.enabled, saved.runs, saved.lastRunAt?.let(Instant::ofEpochMilli))

        /** The history entry of [this] run: its steps as JSON, each one's id, tool, status, and what it said. */
        internal fun AutomationRun.entry() = AutomationRunEntry(
            automationId = automationId,
            firedAt = firedAt.toEpochMilli(),
            outcome = outcome.key,
            say = say.ifBlank { null },
            error = error,
            steps = steps.takeIf { it.isNotEmpty() }?.let(::stepsJson),
        )

        private fun stepsJson(steps: List<StepReport>): String = JsonArray(
            steps.map { step ->
                buildJsonObject {
                    put("id", step.id)
                    put("call", step.ranToolId ?: step.call)
                    put("status", step.status.name.lowercase())
                    step.say?.let { put("say", it) }
                    step.error?.let { put("error", it) }
                }
            },
        ).toString()
    }
}
