package io.github.efrul.ozersheli.automations

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.provider.CalendarContract
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.builtins.CalendarSlot
import io.github.efrul.ozersheli.builtins.CalendarTimes
import io.github.efrul.ozersheli.builtins.CalendarWatch
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.CalendarSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/** The events with a time of both calendars ([calendar]), for `trigger.calendar.event`. */
class AppCalendarTimes(
    private val calendar: CalendarSource,
    private val phone: CalendarSource,
    /** Whether the phone's events are shown beside ours, by the calendar's setting. */
    private val phoneShown: suspend () -> Boolean,
) : CalendarTimes {
    override suspend fun on(day: LocalDate): List<CalendarSlot> = calendar.events(day)
        .filter { !it.allDay }
        .map { CalendarSlot(it.title, it.start, it.end, it.location) }

    override suspend fun withPhone(): Boolean = phoneShown()

    override suspend fun permissions(): List<String> =
        if (phoneShown() && !phone.canRead()) listOf(Manifest.permission.READ_CALENDAR) else emptyList()
}

/** Wakes the app when the phone's calendar changes, also while it is closed ([CalendarFollower.changed]). */
interface PhoneCalendarWatch {
    fun set(on: Boolean)
}

/**
 * [PhoneCalendarWatch] on WorkManager: a job that waits for the calendar's content to change. A job waits for one
 * change, so [CalendarChangeWorker] sets the next one. A sync writes many times; the job waits until it is quiet.
 */
class WorkPhoneCalendarWatch(private val context: Context) : PhoneCalendarWatch {
    override fun set(on: Boolean) {
        val work = WorkManager.getInstance(context)
        if (on) work.enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request()) else work.cancelUniqueWork(NAME)
    }

    companion object {
        const val NAME = "automations.calendar"
        private val QUIET = Duration.ofSeconds(5)
        private val AT_MOST = Duration.ofMinutes(1)

        fun request() = OneTimeWorkRequestBuilder<CalendarChangeWorker>()
            .setConstraints(
                Constraints.Builder()
                    .addContentUriTrigger(CalendarContract.CONTENT_URI, true)
                    .setTriggerContentUpdateDelay(QUIET)
                    .setTriggerContentMaxDelay(AT_MOST)
                    .build(),
            )
            .build()
    }
}

/** The phone's calendar changed ([WorkPhoneCalendarWatch]). */
class CalendarChangeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val follower = (applicationContext as? OzerApp)?.graph?.calendarFollower ?: return Result.failure()
        // The next change first: what comes while this one is read is then another one. It waits for this job to end.
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            WorkPhoneCalendarWatch.NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            WorkPhoneCalendarWatch.request(),
        )
        return try {
            follower.changed()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next change compares with what was seen last, so nothing is lost.
            Result.success()
        }
    }
}

/** What the calendar held when it was last looked at: [seen] on the days until [until], of the calendars [source]. */
data class CalendarSnapshot(val until: LocalDate, val source: Boolean, val seen: Set<String>)

interface CalendarSnapshots {
    fun get(): CalendarSnapshot?

    /** Keeps [snapshot], or forgets the last one. */
    fun set(snapshot: CalendarSnapshot?)
}

class PrefsCalendarSnapshots(private val prefs: SharedPreferences) : CalendarSnapshots {
    override fun get(): CalendarSnapshot? {
        val until = prefs.getLong(UNTIL, -1).takeIf { it >= 0 } ?: return null
        val seen = prefs.getStringSet(SEEN, null).orEmpty().toSet()
        return CalendarSnapshot(LocalDate.ofEpochDay(until), prefs.getBoolean(SOURCE, false), seen)
    }

    override fun set(snapshot: CalendarSnapshot?) = prefs.edit {
        if (snapshot == null) {
            clear()
        } else {
            putLong(UNTIL, snapshot.until.toEpochDay())
            putBoolean(SOURCE, snapshot.source)
            putStringSet(SEEN, snapshot.seen)
        }
    }

    private companion object {
        const val UNTIL = "until"
        const val SOURCE = "phone"
        const val SEEN = "seen"
    }
}

/**
 * Follows both calendars while an automation that is on needs it ([followed], docs/platform/automation.md §3): one that
 * waits for an event to start or end is armed again when the calendar changes ([rearm]), and one that waits for the
 * change itself hears what was added, changed or removed ([dispatch]). Nothing is watched otherwise.
 *
 * Android says only that something in the phone's calendar was written, which a sync does also when no event changed.
 * So the events of the next [CalendarWatch.DAYS] days are compared with what was there the time before, which is kept
 * as their ids and hashes, without a title. What the calendars show when following starts is no change.
 */
class CalendarFollower(
    private val followed: Flow<Boolean>,
    private val ownChanges: Flow<Any>,
    private val shown: Flow<Boolean>,
    private val phoneWatch: PhoneCalendarWatch,
    private val snapshots: CalendarSnapshots,
    private val calendar: CalendarSource,
    /** Whether the phone's events are among [calendar]'s now: when that changes, all of them come or go at once. */
    private val source: suspend () -> Boolean,
    private val today: () -> LocalDate,
    private val dispatch: suspend (Map<String, Any?>) -> Unit,
    private val rearm: suspend () -> Unit,
) {
    private val lock = Mutex()

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            val own = combine(ownChanges, shown.distinctUntilChanged()) { events, phone -> events to phone }
            combine(followed.distinctUntilChanged(), own) { on, changes -> on to changes }
                .debounce(SETTLE_MS)
                .collect { (on, _) ->
                    try {
                        if (on) {
                            phoneWatch.set(true)
                            changed()
                        } else if (snapshots.get() != null) {
                            // Most phones follow nothing, and then WorkManager is not started just to say so.
                            phoneWatch.set(false)
                            snapshots.set(null)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // A calendar that cannot be read now is read at its next change.
                    }
                }
        }
    }

    /** Looks at the calendar again: tells what changed in it since the last time, if anything did. */
    suspend fun changed() = lock.withLock {
        val from = today()
        val source = source()
        val last = snapshots.get()
        val until = from.plusDays(CalendarWatch.DAYS)
        val entries = generateSequence(from) { it.plusDays(1) }.takeWhile { it.isBefore(until) }.toList()
            .flatMap { calendar.events(it) }
        val now = entries.associateBy(::mark)
        if (last != null && last.source == source && last.seen == now.keys) return@withLock
        // Armed first: when that fails, the next look finds the same change and arms again.
        rearm()
        snapshots.set(CalendarSnapshot(until, source, now.keys))
        // The first look, or a calendar that was turned on or off: nothing in it was changed.
        if (last == null || last.source != source) return@withLock
        // Only days that both looks saw: an event of a day that was too far then is not new.
        fun inBoth(mark: String) = begin(mark).let { it >= startOf(from) && it < startOf(last.until) }
        val before = last.seen.filter(::inBoth).groupBy(::event)
        val after = now.filterKeys(::inBoth).entries.groupBy({ event(it.key) }, { it })
        fun tell(state: String, titles: List<String>) = mapOf(
            "watch" to CalendarWatch.CHANGE,
            "state" to state,
            "title" to HebrewText.join(titles.map { it.ifBlank { "אירוע" } }.distinct().take(TITLES)),
        )
        val added = after.filterKeys { it !in before }.values.map { it.first().value.title }
        val changed = after.filter { (id, marks) ->
            before[id]?.let { it.toSet() != marks.map { m -> m.key }.toSet() } ==
                true
        }
            .values.map { it.first().value.title }
        if (added.isNotEmpty()) dispatch(tell(CalendarWatch.ADDED, added))
        if (changed.isNotEmpty()) dispatch(tell(CalendarWatch.CHANGED, changed))
        // What the event was called is not kept.
        if (before.keys.any { it !in after }) dispatch(tell(CalendarWatch.REMOVED, listOf("")))
    }

    companion object {
        /** At most this many titles in one event: a calendar that was just connected has many. */
        const val TITLES = 5
        private const val SETTLE_MS = 500L

        /** Whether [saved]'s trigger answered that it follows [what], the calendar ([CalendarWatch.FOLLOWS]). */
        fun follows(saved: SavedAutomation, what: String = CalendarWatch.CALENDAR): Boolean =
            saved.nextData?.let(AutomationManager::data)?.get(CalendarWatch.FOLLOWS) == what

        /** An occurrence of an event, and what it says: "own:3|1766070000000|-12345". */
        private fun mark(entry: CalendarEntry): String {
            val said = listOf(entry.title.trim(), entry.endMillis, entry.allDay, entry.location?.trim()).hashCode()
            return "${if (entry.own) "own" else "phone"}:${entry.eventId}|${entry.beginMillis}|$said"
        }

        private fun event(mark: String): String = mark.substringBefore('|')

        private fun begin(mark: String): Long = mark.substringAfter('|').substringBefore('|').toLongOrNull() ?: 0

        private fun startOf(day: LocalDate): Long = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
}
