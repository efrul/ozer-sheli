package io.github.efrul.ozersheli.automations

import android.database.SQLException
import io.github.efrul.ozersheli.builtins.CalendarWatch
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.data.model.Arming
import io.github.efrul.ozersheli.data.model.AutomationOptions
import io.github.efrul.ozersheli.data.model.AutomationRestore
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.AutomationWords
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.model.options
import io.github.efrul.ozersheli.data.repo.AutomationsRepository
import io.github.efrul.ozersheli.engine.Automation
import io.github.efrul.ozersheli.engine.AutomationEnd
import io.github.efrul.ozersheli.engine.AutomationHow
import io.github.efrul.ozersheli.engine.AutomationRun
import io.github.efrul.ozersheli.engine.AutomationRunner
import io.github.efrul.ozersheli.engine.AutomationSink
import io.github.efrul.ozersheli.engine.AutomationText
import io.github.efrul.ozersheli.engine.FireOutcome
import io.github.efrul.ozersheli.engine.LaterSink
import io.github.efrul.ozersheli.engine.LaterSteps
import io.github.efrul.ozersheli.engine.NextFire
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanFormatException
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.Restore
import io.github.efrul.ozersheli.engine.RunReport
import io.github.efrul.ozersheli.engine.StepReport
import io.github.efrul.ozersheli.engine.StepStatus
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.platform.Unattended
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

/** Where saved automations are armed: an exact alarm at [at] for automation [id], which [AutomationReceiver] gets. */
interface AutomationAlarms {
    fun set(id: String, at: Instant)

    fun cancel(id: String)
}

/** Tells the user that an automation's steps ran: what they said, or that one of them failed. */
fun interface AutomationNotifier {
    fun ran(automation: SavedAutomation, run: AutomationRun)

    /** Steps wait for their time ([LaterRun]), and can be cancelled until then. */
    fun waiting(later: LaterRun) = Unit

    /** Asks whether to run steps that wait for an answer ([LaterRun.ask]) of [automation], for [within] at most. */
    fun asks(later: LaterRun, automation: SavedAutomation, within: Duration) = Unit

    /** They wait no more: they run now, or were cancelled. */
    fun waited(id: String) = Unit

    /** Steps of a request, not of an automation, ran after their wait. */
    fun ran(later: LaterRun, run: AutomationRun) = Unit
}

/**
 * Saves, arms and runs automations (docs/platform/automation.md): the assistant's [AutomationSink], and what the alarm
 * and boot receivers call, through [AutomationQueue] for whatever needs the engine. The rules of what runs are the
 * core's ([AutomationRunner]); this keeps the state in Room.
 *
 * - [save] keeps a confirmed automation and arms it.
 * - [arm] asks the automation's trigger when it fires next and sets an exact alarm there. One whose trigger waits for
 *   an event on the phone (the battery, Bluetooth) is armed for the event instead: no alarm, and the trigger's answer
 *   kept, which [AutomationEvents] matches each event against. One that is off, done or gone is not armed.
 * - [fire] runs an automation whose alarm went off, or whose event came, when the core's rules allow (on, not paused,
 *   under its repeat, out of its cooldown), records the run together with what it is armed for next, and tells the user
 *   when steps ran.
 * - [runNow] runs an automation's steps by hand, whatever its trigger, conditions and state, and records the run.
 * - [said] records a command's run (§3.2), which [SaidCommands] runs as the request that said it.
 * - "בסיום" (§3.1): when an automation set to [SavedAutomation.END_RESTORE] runs on a trigger that has an end, what its
 *   steps changed is kept in Room ([AutomationsRepository.keepRestores]) with that end, and when the end comes, [fire]
 *   puts it back and records it. An end at a time ("עד 07:00", "עד צאת השבת") has an alarm of its own, whose id starts
 *   with [END_ALARM]. [end] tells the editor whether a trigger has an end, and [setOnEnd] keeps the choice.
 * - The steps after a long wait (`steps.wait`, ADR-0027) are kept in [laters] with an alarm of their own, whose id starts
 *   with [LaterRun.PREFIX]: [keep] for a request, and [fire] for an automation. Turning an automation off, deleting it
 *   or the end of its trigger takes them away, and so does [cancelLater].
 * - One that asks first ([SavedAutomation.askFirst]) keeps all its steps in [laters] when it fires, and a notification
 *   asks about them: [fire] with the question's id runs them, and [cancelLater] is "לא הפעם". After [ASKED_FOR] the
 *   question goes away.
 * - [restoreAlarms] sets again the alarms that are stored, without the engine, and [rearmAll] arms every automation
 *   anew: alarms do not survive a reboot or a force stop, and a change of clock or time zone moves them. [missed] tells
 *   whether one lost its alarm before it went off.
 *
 * Times are read in [zone], the device's time zone at that moment: "כל יום ב-07:00" is 07:00 where the phone is.
 * Changes of one automation's state are made one at a time, but never while steps run, which may take a while.
 */
class AutomationManager(
    private val repository: AutomationsRepository,
    private val runner: suspend () -> AutomationRunner?,
    private val paused: suspend () -> Boolean,
    private val alarms: AutomationAlarms,
    private val notifier: AutomationNotifier,
    private val clock: Clock,
    private val laters: LaterRuns = LaterRuns.NONE,
    private val zone: () -> ZoneId = { clock.zone },
) : AutomationSink,
    LaterSink {
    private val lock = Mutex()

    override suspend fun save(plan: Plan): Boolean = save(plan, AutomationWords(""))

    override suspend fun save(plan: Plan, text: AutomationText): Boolean = save(plan, text, AutomationHow())

    override suspend fun save(plan: Plan, text: AutomationText, how: AutomationHow): Boolean = save(
        plan,
        AutomationWords(text.title, text.trigger, text.conditions, text.steps, text.triggerTool),
        how,
    )

    private suspend fun save(plan: Plan, words: AutomationWords, how: AutomationHow = AutomationHow()): Boolean =
        add(plan, words, byDefault(plan.trigger, how.putBack).copy(askFirst = how.askFirst)) != null

    /**
     * Saves a confirmed automation from the editor with how it runs ([options]: "בסיום" and the rest of its page's
     * choices), and arms it. Returns it as saved, or null when the database refused it.
     */
    suspend fun save(plan: Plan, text: AutomationText, options: AutomationOptions): SavedAutomation? =
        add(plan, AutomationWords(text.title, text.trigger, text.conditions, text.steps, text.triggerTool), options)

    /**
     * Changes automation [id] to what the editor made of it, and arms it anew. Returns it as it is now, or null when it
     * is gone or the database refused the change.
     */
    suspend fun change(id: String, plan: Plan, text: AutomationText, options: AutomationOptions): SavedAutomation? {
        val words = AutomationWords(text.title, text.trigger, text.conditions, text.steps, text.triggerTool)
        val changed = try {
            lock.withLock {
                repository.change(id, PlanJson.encode(plan), words)?.also { repository.setOptions(id) { options } }
            }
        } catch (_: SQLException) {
            null
        }
        return changed?.let { arm(id) }
    }

    private suspend fun add(plan: Plan, words: AutomationWords, options: AutomationOptions): SavedAutomation? {
        val saved = try {
            repository.add(PlanJson.encode(plan), words)
        } catch (_: SQLException) {
            return null
        }
        if (options != saved.options) repository.setOptions(saved.id) { options }
        return arm(saved.id)
    }

    /** Puts back [automation], which was deleted, as it was; the history of its runs is gone. */
    suspend fun restore(automation: SavedAutomation): SavedAutomation? {
        repository.restore(automation)
        return arm(automation.id)
    }

    /**
     * Arms automation [id] for the first time its trigger fires after now and after [notBefore], or disarms it when
     * there is none. Returns the automation as it is now, or null when it is gone.
     */
    suspend fun arm(id: String, notBefore: Instant? = null): SavedAutomation? {
        val runner = runner()
        return lock.withLock { armLocked(id, runner, notBefore) }
    }

    /**
     * Automation [id]'s alarm went off; it was armed for [armedAt]. Or the [event] it waits for came on the phone
     * ([DeviceEvents.matches]), whose values join the trigger's answer for the steps' `{trigger.…}` ("device", the name
     * of the device that connected). Returns the run, or null when nothing ran: the automation is gone, its plan does
     * not read, or it is no longer armed for this alarm or this event.
     */
    suspend fun fire(id: String, armedAt: Instant? = null, event: Map<String, Any?>? = null): AutomationRun? {
        if (LaterRun.isLater(id) || LaterRun.isAsk(id)) return goOn(id)
        if (id.startsWith(END_ALARM)) return ended(id.removePrefix(END_ALARM))
        val runner = runner() ?: return null
        val saved = lock.withLock {
            val saved = repository.get(id) ?: return null.also { alarms.cancel(id) }
            if (armedAt != null && saved.nextAt != armedAt.toEpochMilli()) {
                // Not the time it is armed for now: it already ran for this alarm (a retried run), or it was armed
                // again or turned off since. Only its alarm is made right.
                armLocked(id, runner, notBefore = armedAt)
                return null
            }
            // The end of the trigger it ran on, with values to put back: no run, but those values go back.
            if (event != null && endMatches(id, event)) return@withLock null
            // Not waiting for this event any more: turned off, done, or armed for another one since.
            if (event != null && saved.watched()?.let { DeviceEvents.matches(it, event) } != true) return null
            saved
        } ?: return putBack(id, runner)
        val plan = plan(saved) ?: return null.also { arm(id) }
        val now = clock.instant()
        val armed = saved.nextData?.let(::data).orEmpty()
        val trigger = if (event != null) armed + event else armed
        // Nobody may be looking at the assistant now, so a screen that a step opens may have to wait for a tap.
        val fired = withContext(Unattended(saved.name ?: saved.whenText ?: saved.title)) {
            val at = ZonedDateTime.ofInstant(now, zone())
            runner.fire(plan.automation(saved), at, trigger, paused(), ask = saved.askFirst)
        }
        val state = fired.automation
        val run = fired.run
        // The next time is after the one this alarm was for, even when the alarm came a moment early.
        val after = maxOf(clock.instant(), armedAt ?: now)
        val next = runner.next(state, ZonedDateTime.ofInstant(after, zone()))
        val recorded = lock.withLock {
            val lastRun = state.lastRun?.toEpochMilli()
            repository.fired(id, state.runs, lastRun, state.enabled, run.entry(), next?.arming()).also(::setAlarm)
        }
        if (recorded == null) {
            alarms.cancel(id)
        } else {
            if (saved.onEnd == SavedAutomation.END_RESTORE) keepRestores(id, armed, run)
            // Turned off while it ran, and not by its own last run: the rest does not come either.
            val stopped = state.enabled && !recorded.enabled
            val left = run.later?.takeUnless { stopped }
            when {
                left == null -> Unit
                run.outcome == FireOutcome.ASKED -> ask(left, saved)
                else -> keepLater(left, id, saved.name ?: saved.title)
            }
            // Whoever asked not to hear of every run still hears of one that failed.
            val told = run.outcome != FireOutcome.RAN || (saved.notifyAfterRun && !run.onlyNotified())
            if (told && run.outcome in NOTIFIED) notifier.ran(recorded, run)
        }
        return run
    }

    /** Keeps the steps of a request that come after a long wait: what the engine calls ([LaterSink]). */
    override suspend fun keep(later: LaterSteps, label: String): (suspend () -> Unit) {
        val kept = keepLater(later, automationId = null, title = label)
        return { cancelLater(kept.id) }
    }

    private fun keepLater(later: LaterSteps, automationId: String?, title: String): LaterRun {
        val at = clock.instant().plus(later.after)
        val kept = LaterRun(LaterRun.PREFIX + UUID.randomUUID(), automationId, title, at.toEpochMilli(), later)
        laters.add(kept)
        alarms.set(kept.id, at)
        if (later.after >= TOLD_FROM) notifier.waiting(kept)
        return kept
    }

    /** Asks whether to run [steps], all those of [automation]. */
    private fun ask(steps: LaterSteps, automation: SavedAutomation) {
        val until = clock.instant().plus(ASKED_FOR).toEpochMilli()
        val asked =
            LaterRun(LaterRun.ask(automation.id), automation.id, automation.name ?: automation.title, until, steps)
        laters.add(asked)
        notifier.asks(asked, automation, ASKED_FOR)
    }

    /** Takes back the steps that wait with [id]: they will not run. Returns what brings them back. */
    fun cancelLater(id: String): () -> Unit {
        val taken = laters.take(id) ?: return {}
        alarms.cancel(id)
        notifier.waited(id)
        return {
            laters.add(taken)
            // One whose time passed meanwhile comes at once.
            alarms.set(taken.id, Instant.ofEpochMilli(taken.at))
            if (taken.later.after >= TOLD_FROM) notifier.waiting(taken)
        }
    }

    /** Takes back what waits of automation [id]: it was turned off or deleted, or its trigger ended. */
    private fun cancelLaterOf(id: String) = laters.all().filter { it.automationId == id }.forEach { cancelLater(it.id) }

    /**
     * The wait of the steps kept with [id] is over: runs them, unless they were taken back or all automations were
     * paused meanwhile. Those of an automation are recorded in its history as a run of their own. Of steps that waited
     * for an answer it is the yes, unless it came too late.
     */
    private suspend fun goOn(id: String): AutomationRun? {
        val runner = runner() ?: return null
        // Taken first, so that they do not run twice.
        val kept = laters.take(id) ?: return null
        notifier.waited(id)
        val saved = kept.automationId?.let { repository.get(it) ?: return null }
        if (LaterRun.isAsk(id)) {
            if (kept.at < clock.millis()) return null
        } else if (saved != null && paused()) {
            return null
        }
        val run = withContext(Unattended(kept.title)) {
            val now = ZonedDateTime.ofInstant(clock.instant(), zone())
            runner.resume(kept.automationId.orEmpty(), kept.later, now)
        }
        if (saved == null) {
            notifier.ran(kept, run)
        } else {
            repository.recordRun(run.entry())
            if (saved.onEnd == SavedAutomation.END_RESTORE) keepRestores(saved.id, kept.later.trigger.orEmpty(), run)
            val told = run.outcome != FireOutcome.RAN || (saved.notifyAfterRun && !run.onlyNotified())
            if (told) notifier.ran(saved, run)
        }
        // As in [fire]: turned off while these ran.
        val stopped = saved?.enabled == true && repository.get(saved.id)?.enabled != true
        if (!stopped) run.later?.let { keepLater(it, kept.automationId, kept.title) }
        return run
    }

    /**
     * How [plan]'s trigger ends and which of its steps can be put back then, or null when it has no end or there is no
     * engine: what the editor shows under "בסיום".
     */
    suspend fun end(plan: Plan): AutomationEnd? = runner()?.end(plan, ZonedDateTime.ofInstant(clock.instant(), zone()))

    /**
     * Sets what happens when automation [id]'s trigger ends: [SavedAutomation.END_KEEP] or
     * [SavedAutomation.END_RESTORE]. Returns the automation, or null when it is gone.
     */
    suspend fun setOnEnd(id: String, onEnd: String): SavedAutomation? = lock.withLock { repository.setOnEnd(id, onEnd) }

    /**
     * Keeps what [run]'s steps changed, with the end of the trigger they ran on ([armed], its answer), to put back
     * then. Nothing is kept when the trigger has no end, or no step changed a state that can be put back.
     */
    private suspend fun keepRestores(id: String, armed: Map<String, Any?>, run: AutomationRun) {
        if (run.outcome != FireOutcome.RAN && run.outcome != FireOutcome.FAILED) return
        val (_, end) = AutomationRunner.endOf(armed) ?: return
        val values = run.steps.flatMap { step ->
            step.restore.map { Triple(step.id, it.builtin, Values.toJson(it.args).toString()) }
        }
        lock.withLock {
            // An end that passed unheard, with the alarm lost: what it was to put back waits for this end instead. So
            // does that of an end before this one: a meeting that began during another one, and lasts longer.
            val until = timeOf(end)
            val moved = endAt(id)?.takeIf { it <= clock.instant() || (until != null && until > it) }
                ?.let { repository.restores(id) }.orEmpty()
            if (moved.isNotEmpty()) repository.dropRestores(id)
            val before = moved.map { Triple(it.stepId, it.toolId, it.previous) }
            val again = before.map { it.first }.toSet()
            val all = before + values.filter { it.first !in again }
            repository.keepRestores(id, Values.toJson(end).toString(), all)
            endAt(id)?.let { alarms.set(END_ALARM + id, it) }
        }
    }

    /** When the end that automation [id] waits for comes, when it is a time and not an event. Called holding [lock]. */
    private suspend fun endAt(id: String): Instant? =
        repository.restoreEnds().firstOrNull { it.automationId == id }?.let(::endTime)

    private fun endTime(end: AutomationRestore): Instant? = data(end.previous)?.let(::timeOf)

    /** When [end], a trigger's answer for its end, comes, or null when it is an event. */
    private fun timeOf(end: Map<String, Any?>): Instant? = (end["at"] as? String)?.let {
        runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull()
    }

    /** The time that the trigger of automation [id] lasted until has come: puts back what is kept, if it still is. */
    private suspend fun ended(id: String): AutomationRun? {
        val at = lock.withLock { endAt(id) } ?: return null
        if (at > clock.instant()) {
            alarms.set(END_ALARM + id, at)
            return null
        }
        return putBack(id, runner() ?: return null)
    }

    /** Whether [event] is the end that automation [id] waits for to put values back. Called holding [lock]. */
    private suspend fun endMatches(id: String, event: Map<String, Any?>): Boolean = repository.restoreEnds().any {
        it.automationId == id &&
            data(it.previous)?.let { end -> DeviceEvents.matches(end, event) } == true
    }

    /**
     * Puts back the values kept for automation [id], now that its trigger ended, takes them away, and records it in
     * the history; tells the user only when one of them failed. Returns the record, or null when nothing was kept, or
     * another automation holds it now ([AutomationsRepository.takeRestores]).
     */
    private suspend fun putBack(id: String, runner: AutomationRunner): AutomationRun? {
        cancelLaterOf(id)
        val restores = lock.withLock { repository.takeRestores(id) }
        if (restores.isEmpty()) return null
        val calls = restores.map { Restore(it.toolId, data(it.previous).orEmpty()) }
        val run = runner.putBack(id, calls, ZonedDateTime.ofInstant(clock.instant(), zone()))
        repository.recordRun(run.entry())
        if (run.outcome == FireOutcome.RESTORE_FAILED) repository.get(id)?.let { notifier.ran(it, run) }
        return run
    }

    /**
     * Sets again every alarm that is stored and still to come, without the engine: after a reboot or a force stop
     * cleared them, they are back at once, even when the engine takes long to build or does not. A time that passed
     * while the phone was off is not run late; [rearmAll] arms the one after it. Returns how many alarms were set.
     */
    suspend fun restoreAlarms(): Int = lock.withLock {
        val now = clock.millis()
        // Steps that waited while the phone was off go on now: what began is better finished late ("ואחרי שעה להחזיר
        // צלצול"). Setting an alarm that is in the past sends it at once.
        val (asked, waiting) = laters.all().partition { LaterRun.isAsk(it.id) }
        for (later in waiting) alarms.set(later.id, Instant.ofEpochMilli(later.at))
        // A question is asked again, for the time that is left of it: a reboot takes notifications away.
        for (later in asked) {
            val left = later.at - now
            val about = later.automationId?.let { repository.get(it) }
            if (left > 0 &&
                about != null
            ) {
                notifier.asks(later, about, Duration.ofMillis(left))
            } else {
                laters.take(later.id)
            }
        }
        // So does what was to be put back at a time that passed.
        for (end in repository.restoreEnds()) endTime(end)?.let { alarms.set(END_ALARM + end.automationId, it) }
        repository.all().count { saved ->
            val at = saved.nextAt?.takeIf { saved.enabled && it > now } ?: return@count false
            alarms.set(saved.id, Instant.ofEpochMilli(at))
            true
        }
    }

    /**
     * Whether an automation that is on is still armed for a time that passed [ago] or more: its alarm was cleared
     * before it went off, and since a run arms the next time, only [rearmAll] brings it back.
     */
    suspend fun missed(ago: Duration): Boolean {
        val before = clock.millis() - ago.toMillis()
        return repository.all().any { saved -> saved.enabled && saved.nextAt?.let { it <= before } == true }
    }

    /** Arms every automation anew, and drops runs older than [RUNS_KEPT_DAYS] from the history. */
    suspend fun rearmAll() {
        repository.deleteRunsOlderThan(RUNS_KEPT_DAYS)
        val runner = runner()
        for (automation in repository.all()) lock.withLock { armLocked(automation.id, runner, notBefore = null) }
    }

    /**
     * Arms anew the automations whose trigger follows [what] ([CalendarFollower.follows]), the calendar or the phone's
     * next alarm clock ([AlarmClockReceiver]), now that it changed.
     * One whose time has come is left to its alarm, which arms it again after it ran.
     */
    suspend fun rearmFollowing(what: String = CalendarWatch.CALENDAR) {
        val follow = repository.all().filter { it.enabled && CalendarFollower.follows(it, what) }
        if (follow.isEmpty()) return
        val runner = runner()
        for (saved in follow) {
            lock.withLock {
                val at = repository.get(saved.id)?.nextAt
                if (at == null || at > clock.millis()) armLocked(saved.id, runner, notBefore = null)
            }
        }
    }

    /** Turns automation [id] on (and arms it) or off (and disarms it). */
    suspend fun setEnabled(id: String, enabled: Boolean): SavedAutomation? {
        val runner = if (enabled) runner() else null
        if (!enabled) cancelLaterOf(id)
        return lock.withLock {
            repository.setEnabled(id, enabled) ?: return null
            armLocked(id, runner, notBefore = null)
        }
    }

    /**
     * Runs automation [id]'s steps now, by hand ("הרצה עכשיו", [AutomationRunner.runNow]), with its trigger's last
     * answer for the steps' `{trigger.…}`, and records the run in its history; its state and alarm stay as they are.
     * With [notify] what the steps said comes as the notification of a run, for a run from a home screen shortcut,
     * where nothing else shows it. Returns the run, or null when nothing ran: the automation is gone, its plan does
     * not read, or there is no engine.
     */
    suspend fun runNow(id: String, notify: Boolean = false): AutomationRun? {
        val runner = runner() ?: return null
        val saved = repository.get(id) ?: return null
        val plan = plan(saved) ?: return null
        val armed = saved.nextData?.let(::data).orEmpty()
        val run = runner.runNow(plan.automation(saved), ZonedDateTime.ofInstant(clock.instant(), zone()), armed)
        repository.recordRun(run.entry())
        run.later?.let { keepLater(it, id, saved.name ?: saved.title) }
        if (notify) notifier.ran(saved, run)
        return run
    }

    /**
     * Counts and records a run of the command [id] ([SaidCommands]), whose steps ran with [report] in the place of the
     * request that said it. Nobody is notified: the answer is on screen. It goes on waiting for its words.
     */
    suspend fun said(id: String, report: RunReport) = lock.withLock {
        val saved = repository.get(id) ?: return@withLock
        val automation = plan(saved)?.automation(saved) ?: return@withLock
        val (state, run) = AutomationRunner.fired(automation, clock.instant(), emptyMap(), report)
        val armed = Arming(saved.nextAt, saved.nextText, saved.nextData)
        repository.fired(id, state.runs, state.lastRun?.toEpochMilli(), state.enabled, run.entry(), armed)
    }

    /** Names automation [id] ("מצב לילה"); a blank [name] takes its name away. */
    suspend fun rename(id: String, name: String?): SavedAutomation? = repository.rename(id, name)

    /** Deletes automation [id] with its history, and its alarm. What it was to put back at its end goes back now. */
    suspend fun delete(id: String) {
        cancelLaterOf(id)
        // Its end will not come any more: a phone that it made quiet would stay so.
        if (repository.restores(id).isNotEmpty()) runner()?.let { putBack(id, it) }
        lock.withLock {
            alarms.cancel(id)
            alarms.cancel(END_ALARM + id)
            repository.delete(id)
        }
    }

    /** [arm] while holding [lock]. Without a [runner] only an automation that is off is disarmed. */
    private suspend fun armLocked(id: String, runner: AutomationRunner?, notBefore: Instant?): SavedAutomation? {
        val saved = repository.get(id) ?: return null.also { alarms.cancel(id) }
        val next = when {
            !saved.enabled -> null

            runner == null -> return saved

            else -> plan(saved)?.let { plan ->
                val after = notBefore?.let { maxOf(it, clock.instant()) } ?: clock.instant()
                runner.next(plan.automation(saved), ZonedDateTime.ofInstant(after, zone()))
            }
        }
        return repository.armed(id, next?.arming()).also(::setAlarm) ?: null.also { alarms.cancel(id) }
    }

    /** Sets or cancels [saved]'s alarm to what is stored for it. */
    private fun setAlarm(saved: SavedAutomation?) {
        saved ?: return
        val at = saved.nextAt?.takeIf { saved.enabled }
        if (at != null) alarms.set(saved.id, Instant.ofEpochMilli(at)) else alarms.cancel(saved.id)
    }

    companion object {
        /** Before an automation's id, in the id of the alarm that puts back what it changed ("בסיום"). */
        internal const val END_ALARM = "end-"

        /**
         * How an automation on [trigger] runs unless something else was chosen: one said to last until a time ("מ-23:00 עד 07:00") puts back
         * then what it changed, for that is what was asked, and so does one said to put it back ([putBack]).
         */
        internal fun byDefault(trigger: PlanCall?, putBack: Boolean = false): AutomationOptions = AutomationOptions(
            onEnd = if (putBack || lasts(trigger)) SavedAutomation.END_RESTORE else SavedAutomation.END_KEEP,
        )

        /** Whether [trigger] was said to last until a time, or is all of Shabbat. */
        internal fun lasts(trigger: PlanCall?): Boolean =
            trigger != null && ("until" in trigger.args || trigger.call == "trigger.shabbat.during")

        /** A wait from this long is shown while it lasts, with a button that cancels it. */
        private val TOLD_FROM: Duration = Duration.ofMinutes(1)

        /** How long an automation that asks first waits for an answer: what it is about is over by then. */
        internal val ASKED_FOR: Duration = Duration.ofHours(2)

        /** How long the run history is kept. */
        const val RUNS_KEPT_DAYS = 90L

        /**
         * The runs the user is told about: steps that ran, and a condition that could not be checked, which keeps the
         * automation from running until it is fixed (a permission taken away).
         */
        private val NOTIFIED = setOf(FireOutcome.RAN, FireOutcome.FAILED, FireOutcome.CONDITIONS_FAILED)

        /** What [saved] does, or null when its plan does not read. */
        internal fun plan(saved: SavedAutomation): Plan? = try {
            PlanJson.parse(saved.plan)
        } catch (_: PlanFormatException) {
            null
        }

        /**
         * Whether all that a run did is a notification of its own: a screen that waits for a tap, or the text that it was
         * asked to show. Another one, that says it was shown, would only repeat it.
         */
        private fun AutomationRun.onlyNotified(): Boolean = steps.filter { it.status == StepStatus.OK }
            .let { ran -> ran.isNotEmpty() && ran.all { it.waiting || it.call == NOTIFY } }

        /** The step that shows a notification with a text ([io.github.efrul.ozersheli.executors.NotifyShow]). */
        private const val NOTIFY = "notify.show"

        private fun Plan.automation(saved: SavedAutomation) =
            Automation(saved.id, this, saved.enabled, saved.runs, saved.lastRunAt?.let(Instant::ofEpochMilli))

        /** What [this] answer arms: an alarm, an event on the phone, or nothing. */
        private fun NextFire.arming(): Arming? = when (this) {
            is NextFire.At -> Arming(at.toEpochMilli(), text, Values.toJson(data).toString())
            is NextFire.Event -> Arming(null, text, Values.toJson(data).toString())
            is NextFire.Never -> null
        }

        /** The trigger's answer [this] is armed with when it waits for an event on the phone, or null. */
        internal fun SavedAutomation.watched(): Map<String, Any?>? =
            nextData?.takeIf { enabled && nextAt == null }?.let(::data)

        /** A JSON object as Kotlin values, or null when [text] is not one. */
        internal fun data(text: String): Map<String, Any?>? = try {
            @Suppress("UNCHECKED_CAST")
            Values.fromJson(Json.parseToJsonElement(text)) as? Map<String, Any?>
        } catch (_: SerializationException) {
            null
        }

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
