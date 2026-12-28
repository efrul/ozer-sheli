package io.github.efrul.ozersheli.data.repo

import androidx.room.withTransaction
import io.github.efrul.ozersheli.data.db.AutomationDao
import io.github.efrul.ozersheli.data.db.HistoryDao
import io.github.efrul.ozersheli.data.db.ListDao
import io.github.efrul.ozersheli.data.db.NoteDao
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.db.ReminderDao
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.Arming
import io.github.efrul.ozersheli.data.model.AutomationOptions
import io.github.efrul.ozersheli.data.model.AutomationRestore
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.AutomationWords
import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.NoteLabel
import io.github.efrul.ozersheli.data.model.NoteWithItems
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.data.model.options
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import java.util.UUID

class NotesRepository(private val dao: NoteDao, private val clock: Clock) {
    /** The notes of the notes screen, the pinned ones first, without those that were put away or thrown out. */
    val notes: Flow<List<Note>> = dao.observeAll()

    /** Notes that were put away: they are not among [notes], and a search still finds them. */
    val archived: Flow<List<Note>> = dao.observeArchived()

    /**
     * The ids of [notes] and [archived] together: of all that are not in the trash. [notes] and [archived] change one
     * after the other, and a note that is put away is for a moment in neither; here it is never missing.
     */
    val ids: Flow<List<Long>> = dao.observeIds()

    /** Notes in the trash, where nothing finds them. [purge] deletes them for good after [TRASH_DAYS] days. */
    val trashed: Flow<List<Note>> = dao.observeTrashed()

    suspend fun get(id: Long): Note? = dao.get(id)

    fun observe(id: Long): Flow<Note?> = dao.observe(id)

    /** Creates a note. With [rows] (none, too) it is a checklist. */
    suspend fun create(
        title: String,
        body: String,
        color: String? = null,
        pinned: Boolean = false,
        rows: List<NoteItem>? = null,
        labels: List<String> = emptyList(),
    ): Note {
        val now = clock.millis()
        val note = Note(
            title = title.trim(),
            body = body.trim(),
            color = color,
            pinned = pinned,
            createdAt = now,
            updatedAt = now,
            checklist = rows != null,
        )
        return note.copy(id = dao.insert(note, rows.orEmpty().inOrder(noteId = 0), labels))
    }

    /** A new note that says what [id] does, in its color and with its rows and labels; it is not pinned, nor reminds. */
    suspend fun copy(id: Long): Note? {
        val note = dao.get(id) ?: return null
        val rows = if (note.checklist) dao.items(id).sortedBy { it.position }.map { it.copy(id = 0) } else null
        return create(note.title, note.body, note.color, rows = rows, labels = dao.labels(id))
    }

    /**
     * Sets what the editor edits (title, body, color, pin, and the rows of a checklist in their order, these alone) and
     * nothing else: the reminder may have been deleted since the editor read the note, and writing its old id back would
     * break the foreign key. [rows] are null for a note that is not a checklist, and a new row has no positive id yet. Returns the
     * note as stored, or null if it does not exist.
     */
    suspend fun write(
        id: Long,
        title: String,
        body: String,
        color: String?,
        pinned: Boolean,
        rows: List<NoteItem>? = null,
    ): Note? {
        dao.write(id, title, body, color, pinned, rows?.inOrder(noteId = id), was = null, clock.millis())
        return dao.get(id)
    }

    /**
     * [write] for an editor that read the rows as they [was] and keeps on writing: what was done to other rows elsewhere
     * meanwhile (a check in a widget, an item that was added by voice) stays. Returns the ids of [rows] in the note, null
     * for one that is not in it any more; or null if the note does not exist.
     */
    suspend fun edit(
        id: Long,
        title: String,
        body: String,
        color: String?,
        pinned: Boolean,
        rows: List<NoteItem>?,
        was: List<NoteItem>?,
    ): List<Long?>? =
        dao.write(id, title, body, color, pinned, rows?.inOrder(noteId = id), was.orEmpty(), clock.millis())

    /** A note with its rows, as they are together. */
    suspend fun getWithItems(id: Long): NoteWithItems? = dao.getWithItems(id)

    fun observeWithItems(id: Long): Flow<NoteWithItems?> = dao.observeWithItems(id)

    private fun List<NoteItem>.inOrder(noteId: Long) = mapIndexed { i, row ->
        val made = if (row.createdAt > 0) row.createdAt else clock.millis()
        row.copy(id = row.id.coerceAtLeast(0), noteId = noteId, position = i, createdAt = made)
    }

    /**
     * Adds a line at the end of a note, or a row to a checklist; returns the updated note, or null if it does not exist.
     */
    suspend fun append(id: Long, text: String): Note? {
        val note = dao.get(id) ?: return null
        if (note.checklist) {
            val (words, quantity) = ItemQuantity.split(text)
            val rows = dao.items(id).sortedBy { it.position } + NoteItem(noteId = id, text = words, quantity = quantity)
            return write(id, note.title, note.body, note.color, note.pinned, rows)
        }
        val body = if (note.body.isBlank()) text.trim() else note.body.trimEnd() + "\n" + text.trim()
        return update(note.copy(body = body))
    }

    /** Checks a row of a checklist or takes its mark away, as in a list: the note does not move among the others. */
    suspend fun setDone(rowId: Long, done: Boolean) = dao.setItemDone(rowId, done)

    private suspend fun update(note: Note): Note {
        val updated = note.copy(updatedAt = clock.millis())
        dao.update(updated)
        return updated
    }

    /** Deletes a note for good, with its rows and labels. What the user deletes goes to the trash first ([throwOut]). */
    suspend fun delete(id: Long) = dao.delete(id)

    /** The notes [ids] as they are now, for [putBack] after a change to them. */
    suspend fun get(ids: Collection<Long>): List<Note> = dao.get(ids.toList())

    /**
     * Takes back what was done to several notes: each is again as it was, but for what was written in it since, and for
     * a reminder that was set on it since.
     */
    suspend fun putBack(notes: List<Note>) = notes.forEach { note ->
        val written = dao.get(note.id)?.takeIf { it.updatedAt > note.updatedAt } ?: note
        restore(
            note.copy(
                title = written.title,
                body = written.body,
                checklist = written.checklist,
                updatedAt = written.updatedAt,
                reminderId = note.reminderId ?: written.reminderId,
            ),
        )
    }

    suspend fun setPinned(ids: Collection<Long>, pinned: Boolean) = dao.setPinned(ids.toList(), pinned)

    suspend fun setColor(ids: Collection<Long>, color: String?) = dao.setColor(ids.toList(), color)

    /** Puts notes away in the archive. A note that was pinned is not any more. */
    suspend fun archive(ids: Collection<Long>) = dao.archive(ids.toList(), clock.millis())

    suspend fun unarchive(ids: Collection<Long>) = dao.unarchive(ids.toList())

    /** Throws notes in the trash. The app does it through `NoteTrash`, which takes care of their reminders. */
    suspend fun throwOut(ids: Collection<Long>) = dao.setDeletedAt(ids.toList(), clock.millis())

    /** Takes notes out of the trash, back to where they were: the notes screen or the archive. */
    suspend fun takeOut(ids: Collection<Long>) = dao.setDeletedAt(ids.toList(), null)

    /** Deletes for good all that is in the trash. */
    suspend fun emptyTrash() = dao.deleteTrashed(before = Long.MAX_VALUE)

    /** Deletes for good what has been in the trash for [TRASH_DAYS] days. */
    suspend fun purge() = dao.deleteTrashed(before = clock.instant().minus(Duration.ofDays(TRASH_DAYS)).toEpochMilli())

    /** Every note's checklist rows by note id, each note's in its order (docs/design/screens.md §4). */
    val items: Flow<Map<Long, List<NoteItem>>> = dao.observeAllItems().map { rows -> rows.groupBy { it.noteId } }

    /** Every note's labels by note id. */
    val labels: Flow<Map<Long, List<String>>> = dao.observeAllLabels().map { rows ->
        rows.groupBy({ it.noteId }, { it.label })
    }

    suspend fun items(noteId: Long): List<NoteItem> = dao.items(noteId)

    suspend fun labels(noteId: Long): List<String> = dao.labels(noteId)

    /** Sets a note's labels to [labels]: trimmed, each once, blank ones left out. */
    suspend fun setLabels(noteId: Long, labels: Collection<String>) {
        val clean = labels.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        dao.deleteLabels(noteId)
        dao.insertLabels(clean.map { NoteLabel(noteId, it) })
        dao.get(noteId)?.let { update(it) }
    }

    /** Puts [label] on the notes [ids], or takes it off them. */
    suspend fun label(ids: Collection<Long>, label: String, on: Boolean) {
        val clean = label.trim().ifEmpty { return }
        if (on) dao.insertLabels(ids.map { NoteLabel(it, clean) }) else dao.deleteLabel(ids.toList(), clean)
    }

    /** Calls the label [from] by another name on every note that has it. */
    suspend fun renameLabel(from: String, to: String) {
        val clean = to.trim()
        if (clean.isNotEmpty() && clean != from) dao.renameLabel(from, clean)
    }

    /** Takes a label off every note; the notes stay. */
    suspend fun deleteLabel(label: String) = dao.deleteLabel(label)

    /** Sets or clears the reminder on a note. */
    suspend fun setReminder(noteId: Long, reminderId: Long?): Note? {
        val note = dao.get(noteId) ?: return null
        return update(note.copy(reminderId = reminderId))
    }

    /** The notes that reminder [reminderId] is set on. */
    suspend fun remindedBy(reminderId: Long): List<Long> =
        dao.all().filter { it.reminderId == reminderId }.map { it.id }

    /** The note written last: the one created last, and of those the one with the highest id. A list is not one. */
    suspend fun latest(): Note? = dao.all().filter { it.archivedAt == null && !it.checklist }
        .maxWithOrNull(compareBy<Note>({ it.createdAt }, { it.id }))

    /** Puts a note back as it was, one that was deleted too (undo). */
    suspend fun restore(note: Note) {
        if (dao.get(note.id) == null) dao.insert(withLiveReminder(note)) else dao.update(withLiveReminder(note))
    }

    /** [note], without its reminder if that was deleted meanwhile: its id would break the foreign key. */
    private suspend fun withLiveReminder(note: Note): Note {
        val reminderId = note.reminderId ?: return note
        return if (dao.reminderExists(reminderId)) note else note.copy(reminderId = null)
    }

    /**
     * Notes that hold [query] in their title, text or rows: as it was said, then without niqqud and punctuation, then
     * every word of it that says something ([HebrewText.contentWords]), in any order: "הקוד של האזעקה" finds "קוד אזעקה:
     * 4521". Those that were put away come last. Without a query, every note that was not put away, the latest first.
     */
    suspend fun search(query: String): List<Note> {
        val q = query.trim()
        val all = dao.all()
        if (q.isEmpty()) return all.filter { it.archivedAt == null }
        val rows = dao.allItems().groupBy({ it.noteId }, { it.text })
        val texts = all.associateWith { note ->
            (listOf(note.title, note.body) + rows[note.id].orEmpty()).joinToString("\n")
        }
        val direct = all.filter { texts.getValue(it).contains(q, ignoreCase = true) }
        if (direct.isNotEmpty()) return direct.sortedWith(compareBy({ it.archivedAt != null }, { !it.pinned }))
        val key = HebrewText.normalize(q)
        val whole = all.filter { HebrewText.normalize(texts.getValue(it)).contains(key) }
        if (whole.isNotEmpty()) return whole
        val words = HebrewText.contentWords(q)
        if (words.isEmpty()) return emptyList()
        return all.filter { note ->
            val said = HebrewText.contentWords(texts.getValue(note))
            words.all { word -> said.any { HebrewText.saysWord(it, word) } }
        }
    }

    /**
     * The note whose title best matches [query] ("הפתק של המתכון" → "מתכון"): that very title, or words of it. A list is
     * behind a note that is not one.
     */
    suspend fun findByTitle(query: String): Note? {
        val key = HebrewText.stripArticle(HebrewText.normalize(query).removePrefix("פתק ").removePrefix("הפתק "))
        if (key.isEmpty()) return null
        val all = dao.all().sortedBy { it.checklist }
        return all.firstOrNull { HebrewText.stripArticle(HebrewText.normalize(it.title)) == key }
            ?: all.firstOrNull { !it.checklist && HebrewText.normalize(it.title).contains(key) }
            ?: all.firstOrNull { !it.checklist && HebrewText.normalize(it.body).contains(key) }
            ?: all.firstOrNull { HebrewText.normalize(it.title).contains(key) }
    }

    companion object {
        /** How long a note stays in the trash. */
        const val TRASH_DAYS = 30L
    }
}

/**
 * The Hebrew calendar for yearly Hebrew reminders: [of] is the Hebrew day and month of a date, and [next] the first date
 * on or after `from` that is that day and month by the rule (`HebrewDateRule`). The app gives `HebrewYearly` of
 * core:builtins, which android/data does not depend on.
 */
interface HebrewYearlyCalendar {
    fun of(date: LocalDate): Pair<Int, Int>

    fun next(day: Int, month: Int, rule: String?, from: LocalDate): LocalDate

    /** The first [day] of a Hebrew month on or after [from]; the last day of a month too short for it. */
    fun inMonth(day: Int, from: LocalDate): LocalDate
}

class RemindersRepository(
    private val dao: ReminderDao,
    private val clock: Clock,
    private val hebrew: HebrewYearlyCalendar? = null,
) {
    /** Pending reminders, soonest first. */
    val pending: Flow<List<Reminder>> = dao.observePending()
    val done: Flow<List<Reminder>> = dao.observeDone()

    suspend fun get(id: Long): Reminder? = dao.get(id)

    suspend fun pendingNow(): List<Reminder> = dao.pending()

    suspend fun between(from: Instant, to: Instant): List<Reminder> =
        dao.pendingBetween(from.toEpochMilli(), to.toEpochMilli())

    /**
     * Adds a reminder due at [at]. A monthly one repeats on [dayOfMonth] (of the Hebrew month, for
     * [ReminderRepeat.HEBREW_MONTHLY]), or on the day of [at] when that is null;
     * [at] is its first time either way.
     */
    suspend fun create(
        text: String,
        at: Instant,
        repeat: ReminderRepeat = ReminderRepeat.NONE,
        dayOfMonth: Int? = null,
        priority: Int = Reminder.PRIORITY_NORMAL,
        hebrewRule: String? = null,
        alertStyle: AlertStyle? = null,
    ): Reminder {
        val hebrewDate = hebrewDateOf(repeat, at)
        val reminder = Reminder(
            text = text.trim(),
            triggerAt = at.toEpochMilli(),
            repeat = repeat,
            createdAt = clock.millis(),
            dayOfMonth = if (repeat == ReminderRepeat.MONTHLY) dayOfMonth ?: localDate(at).dayOfMonth else null,
            priority = priority,
            hebrewDay = hebrewDate?.first ?: hebrewDayOf(repeat, at, dayOfMonth),
            hebrewMonth = hebrewDate?.second,
            hebrewRule = hebrewRule.takeIf { hebrewDate != null },
            alertStyle = alertStyle,
        )
        return reminder.copy(id = dao.insert(reminder))
    }

    /** The Hebrew day and month a yearly Hebrew reminder repeats on: those of [at]. Null for any other. */
    private fun hebrewDateOf(repeat: ReminderRepeat, at: Instant): Pair<Int, Int>? =
        if (repeat == ReminderRepeat.HEBREW_YEARLY) hebrew?.of(localDate(at)) else null

    /** The day of the Hebrew month that a [ReminderRepeat.HEBREW_MONTHLY] reminder repeats on. Null for any other. */
    private fun hebrewDayOf(repeat: ReminderRepeat, at: Instant, day: Int?): Int? =
        if (repeat == ReminderRepeat.HEBREW_MONTHLY) day ?: hebrew?.of(localDate(at))?.first else null

    suspend fun update(reminder: Reminder) = dao.update(reminder)

    /**
     * Sets a reminder's text, time and repeat, as the editor does, and makes it pending again. [alertStyle] is how it
     * comes from now on, null as the settings say. A monthly reminder then
     * repeats on the day of [at], unless [at] is on the date it was already due, which keeps its day: the editor shows
     * "ב-31" as February 28th, and saving another change must not make it the 28th. A yearly Hebrew reminder keeps
     * its Hebrew day and month the same way. Returns null if [id] does not exist.
     */
    suspend fun edit(
        id: Long,
        text: String,
        at: Instant,
        repeat: ReminderRepeat,
        priority: Int? = null,
        hebrewRule: String? = null,
        alertStyle: AlertStyle? = null,
    ): Reminder? {
        val current = dao.get(id) ?: return null
        val sameDate = localDate(at) == localDate(Instant.ofEpochMilli(current.triggerAt))
        val day = when {
            repeat != ReminderRepeat.MONTHLY -> null
            sameDate && current.repeat == ReminderRepeat.MONTHLY -> current.dayOfMonth
            else -> localDate(at).dayOfMonth
        }
        // Like the monthly day: an occurrence its rule moved (Adar II of a leap year, the 29th of a short Kislev) keeps
        // the Hebrew date it was set with when it is saved on the same date.
        val keepsHebrewDate = sameDate && current.repeat == ReminderRepeat.HEBREW_YEARLY &&
            repeat == ReminderRepeat.HEBREW_YEARLY && current.hebrewDay != null && current.hebrewMonth != null
        val hebrewDate = if (keepsHebrewDate) current.hebrewDay!! to current.hebrewMonth!! else hebrewDateOf(repeat, at)
        val updated = current.copy(
            text = text.trim(),
            triggerAt = at.toEpochMilli(),
            repeat = repeat,
            done = false,
            doneAt = null,
            dayOfMonth = day,
            priority = priority ?: current.priority,
            hebrewDay = hebrewDate?.first
                ?: hebrewDayOf(repeat, at, current.hebrewDay.takeIf { sameDate && current.repeat == repeat }),
            hebrewMonth = hebrewDate?.second,
            hebrewRule = hebrewRule.takeIf { repeat == ReminderRepeat.HEBREW_YEARLY },
            alertStyle = alertStyle,
        )
        dao.update(updated)
        return updated
    }

    /**
     * Marks a reminder done. A repeating reminder moves to its next occurrence instead.
     * Returns the stored reminder (still pending when it repeats), or null if it does not exist.
     */
    suspend fun complete(id: Long): Reminder? {
        val reminder = dao.get(id) ?: return null
        val updated = if (reminder.repeat == ReminderRepeat.NONE) {
            reminder.copy(done = true, doneAt = clock.millis())
        } else {
            reminder.copy(triggerAt = nextOccurrence(reminder, clock.instant()).toEpochMilli())
        }
        dao.update(updated)
        return updated
    }

    suspend fun reopen(id: Long): Reminder? {
        val reminder = dao.get(id) ?: return null
        val updated = reminder.copy(done = false, doneAt = null)
        dao.update(updated)
        return updated
    }

    /**
     * Reminds about [id] again at [at] (snooze, "tomorrow"). A one-time reminder moves to [at]. A repeating one gets a
     * one-time copy at [at] and keeps its own times, so snoozing a daily 08:00 reminder does not make it 08:10 from
     * then on; if the repeating one is due by [at], that time is skipped, since the copy stands for it. With [instead]
     * its next time is skipped also when [at] is before it: "תזיזו את התזכורת לשבע", of eight.
     *
     * Returns the reminders that changed, the one due at [at] first, so the caller can arm their alarms; empty if [id]
     * does not exist.
     */
    suspend fun remindAgain(id: Long, at: Instant, instead: Boolean = false): List<Reminder> {
        val reminder = dao.get(id) ?: return emptyList()
        if (reminder.repeat == ReminderRepeat.NONE) {
            val moved = reminder.copy(triggerAt = at.toEpochMilli(), done = false, doneAt = null)
            dao.update(moved)
            return listOf(moved)
        }
        val copy = Reminder(
            text = reminder.text,
            triggerAt = at.toEpochMilli(),
            createdAt = clock.millis(),
            alertStyle = reminder.alertStyle,
        )
        val changed = mutableListOf(copy.copy(id = dao.insert(copy)))
        if (instead || reminder.triggerAt <= at.toEpochMilli()) {
            val after = maxOf(at, Instant.ofEpochMilli(reminder.triggerAt))
            val series = reminder.copy(triggerAt = nextOccurrence(reminder, after).toEpochMilli())
            dao.update(series)
            changed += series
        }
        return changed
    }

    /** [remindAgain] in [minutes] from now. */
    suspend fun snooze(id: Long, minutes: Long): List<Reminder> =
        remindAgain(id, clock.instant().plusSeconds(minutes * 60))

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun restore(reminder: Reminder) {
        if (dao.get(reminder.id) == null) dao.insert(reminder) else dao.update(reminder)
    }

    /**
     * The pending reminders that come from [from] until (not including) [until], the soonest first, with each time that a
     * repeating one comes: "מה יש לי ביום שלישי" has the medicine of every day too.
     */
    suspend fun occurrences(from: Instant, until: Instant): List<Pair<Instant, Reminder>> = dao.pending()
        .flatMap { reminder ->
            val first = Instant.ofEpochMilli(reminder.triggerAt)
            val start = if (first < from) nextOccurrence(reminder, from.minusMillis(1)) else first
            generateSequence(start.takeIf { it >= from }) { at -> nextOccurrence(reminder, at).takeIf { it > at } }
                .takeWhile { it < until }
                .map { it to reminder }
                .toList()
        }
        .sortedBy { (at, _) -> at }

    /** The first occurrence of a repeating [reminder] strictly after [after]. */
    fun nextOccurrence(reminder: Reminder, after: Instant): Instant {
        var t = ZonedDateTime.ofInstant(Instant.ofEpochMilli(reminder.triggerAt), clock.zone)
        val limit = ZonedDateTime.ofInstant(after, clock.zone)
        do {
            t = when (reminder.repeat) {
                ReminderRepeat.NONE -> return Instant.ofEpochMilli(reminder.triggerAt)

                ReminderRepeat.DAILY -> t.plusDays(1)

                ReminderRepeat.WEEKLY -> t.plusWeeks(1)

                ReminderRepeat.MONTHLY -> {
                    // On its day, or the month's last day when the month is shorter: 31 → Feb 28 → Mar 31.
                    val month = YearMonth.from(t).plusMonths(1)
                    t.with(month.atDay(minOf(reminder.dayOfMonth ?: t.dayOfMonth, month.lengthOfMonth())))
                }

                ReminderRepeat.MONTH_END -> {
                    val next = t.plusDays(1)
                    next.withDayOfMonth(next.toLocalDate().lengthOfMonth())
                }

                ReminderRepeat.HEBREW_MONTHLY, ReminderRepeat.HEBREW_MONTH_END -> {
                    val day = if (reminder.repeat == ReminderRepeat.HEBREW_MONTHLY) reminder.hebrewDay else null
                    hebrew?.let { t.with(it.inMonth(day ?: LAST_HEBREW_DAY, t.toLocalDate().plusDays(1))) }
                        ?: t.plusMonths(1)
                }

                ReminderRepeat.HEBREW_YEARLY -> {
                    // On its Hebrew date the next year it comes, at the same time of day. Without the calendar (a
                    // test that gave none), on the same Gregorian date.
                    val day = reminder.hebrewDay
                    val month = reminder.hebrewMonth
                    val calendar = hebrew
                    if (calendar == null || day == null || month == null) {
                        t.plusYears(1)
                    } else {
                        t.with(calendar.next(day, month, reminder.hebrewRule, t.toLocalDate().plusDays(1)))
                    }
                }

                ReminderRepeat.WEEKDAYS -> {
                    var n = t.plusDays(1)
                    // Israeli work week: Sunday to Thursday.
                    while (n.dayOfWeek == DayOfWeek.FRIDAY || n.dayOfWeek == DayOfWeek.SATURDAY) n = n.plusDays(1)
                    n
                }
            }
        } while (!t.isAfter(limit))
        return t.toInstant()
    }

    private fun localDate(at: Instant): LocalDate = at.atZone(clock.zone).toLocalDate()

    private companion object {
        /** The longest Hebrew month: its day is the last one of any ([HebrewYearlyCalendar.inMonth]). */
        const val LAST_HEBREW_DAY = 30
    }
}

/**
 * The lists, which are the notes that are checklists: every one of them, wherever it was made, but for those that were
 * put away in the archive or thrown in the trash. What a list has as a note (its color, its labels, its reminder, its
 * place in the archive) is in [NotesRepository], and `NoteTrash` throws one out.
 */
class ListsRepository(private val db: OzerDatabase, private val clock: Clock) {
    private val dao: ListDao = db.lists()
    private val notes: NoteDao = db.notes()

    val summaries: Flow<List<ListSummary>> = dao.observeSummaries()

    /** Every list with its items, pinned lists first. */
    val all: Flow<List<TaskListWithItems>> = dao.observeAllWithItems()

    /** Emits on every change to list items; used to refresh widgets. */
    val itemChanges: Flow<Int> = dao.observeItems().map { it.hashCode() }.distinctUntilChanged()

    /** The list [id], also one that was put away in the archive: whoever holds it by its id wants that one. */
    fun observe(id: Long): Flow<TaskListWithItems?> = dao.observeWithItems(id)

    suspend fun get(id: Long): TaskListWithItems? = dao.getWithItems(id)

    /** Every list with its items by its id, those of the archive too, as they are now. */
    suspend fun byId(): Map<Long, TaskListWithItems> = dao.allWithItems().associateBy { it.list.id }

    suspend fun allLists(): List<TaskList> = dao.allLists()

    suspend fun createList(name: String): TaskList {
        val now = clock.millis()
        val list = Note(title = name.trim(), body = "", createdAt = now, updatedAt = now, checklist = true)
        return TaskList(notes.insert(list), list.title, createdAt = now)
    }

    suspend fun renameList(id: Long, name: String) = dao.rename(id, name.trim(), clock.millis())

    suspend fun setPinned(id: Long, pinned: Boolean) = notes.setPinned(listOf(id), pinned)

    /** Deletes a list for good, with its items. What the user deletes goes to the trash (`NoteTrash`). */
    suspend fun deleteList(id: Long) = notes.delete(id)

    /**
     * Finds a list by a spoken name: "רשימת הקניות", "הקניות" and "קניות" all find "קניות". Of two with the same name,
     * the one that something was written in last. Returns null when nothing matches.
     */
    suspend fun findList(name: String): TaskList? {
        val key = HebrewText.listKey(name)
        if (key.isEmpty()) return null
        val lists = named()
        return lists.firstOrNull { (_, its) -> its == key }?.first
            ?: lists.firstOrNull { (_, its) -> its.startsWith(key) || key.startsWith(its) }?.first
    }

    /** The list of that very name, and not one that starts like it: "סידורים לחג" is a new list beside "סידורים". */
    suspend fun findExactly(name: String): TaskList? {
        val key = HebrewText.listKey(name)
        return named().firstOrNull { (_, its) -> its == key }?.first
    }

    /** The lists that have a name, with its key, in the order they answer to it: the pinned ones and the latest first. */
    private suspend fun named(): List<Pair<TaskList, String>> =
        dao.allLists().sortedWith(compareByDescending(TaskList::pinned).thenByDescending(TaskList::updatedAt))
            .map { it to HebrewText.listKey(it.name) }.filter { (_, key) -> key.isNotEmpty() }

    /** The list of the name [name] as it was typed, a new one when there is none of that very name ([findExactly]). */
    suspend fun named(name: String): TaskList = findExactly(name) ?: createList(name)

    suspend fun findOrCreate(name: String): Pair<TaskList, Boolean> {
        findList(name)?.let { return it to false }
        val clean = HebrewText.listDisplayName(name)
        return createList(clean) to true
    }

    /**
     * Adds items at the end of the list, skipping blank ones; returns what was added. A quantity said at the start or the
     * end of an item ("2 חלב", "קילו עגבניות") is kept apart from its text ([ItemQuantity]).
     */
    suspend fun addItems(listId: Long, texts: List<String>): List<ListItem> = db.withTransaction {
        val start = dao.maxPosition(listId) + 1
        val now = clock.millis()
        val items = texts.map { it.trim() }.filter { it.isNotEmpty() }.mapIndexed { i, raw ->
            val (text, quantity) = ItemQuantity.split(raw)
            ListItem(noteId = listId, text = text, quantity = quantity, position = start + i, createdAt = now)
        }
        val ids = dao.insertItems(items)
        if (items.isNotEmpty()) written(listOf(listId))
        items.zip(ids) { item, id -> item.copy(id = id) }
    }

    suspend fun setDone(itemId: Long, done: Boolean) = dao.setDone(itemId, done)

    suspend fun setDone(items: List<ListItem>, done: Boolean) = dao.setAllDone(items.map { it.id }, done)

    /** Moves [items] to the end of the list [to], in the order they are in. */
    suspend fun moveItems(items: List<ListItem>, to: Long) = db.withTransaction {
        val start = dao.maxPosition(to) + 1
        items.forEachIndexed { i, item -> dao.updateItem(item.copy(noteId = to, position = start + i)) }
        written(items.map { it.noteId } + to)
    }

    /** Puts items as they were before a change of theirs: checked or not, their text, their list and their place. */
    suspend fun putBack(items: List<ListItem>) =
        db.withTransaction { withLiveList(items).forEach { dao.updateItem(it) } }

    /**
     * Those of [items] whose list is there: an item of one that was deleted for good since has nowhere to go back to. One
     * in the trash or the archive is there.
     */
    private suspend fun withLiveList(items: List<ListItem>): List<ListItem> {
        val lists = notes.get(items.map { it.noteId }.distinct()).filter { it.checklist }.mapTo(HashSet()) { it.id }
        return items.filter { it.noteId in lists }
    }

    /** Something was written in [lists]: they are among the notes by it. A check is not that. */
    private suspend fun written(lists: Collection<Long>) = dao.changed(lists.toSet(), clock.millis())

    suspend fun toggle(itemId: Long): ListItem? {
        val item = dao.getItem(itemId) ?: return null
        dao.setDone(itemId, !item.done)
        return item.copy(done = !item.done)
    }

    suspend fun updateItem(item: ListItem) = db.withTransaction {
        dao.updateItem(item)
        written(listOf(item.noteId))
    }

    /** One more of an item, or one less when not [up] ([ItemQuantity.step]), from what it has now. */
    suspend fun stepQuantity(itemId: Long, up: Boolean) = db.withTransaction {
        val item = dao.getItem(itemId) ?: return@withTransaction
        updateItem(item.copy(quantity = ItemQuantity.step(item.text, item.quantity, up)))
    }

    suspend fun removeItems(items: List<ListItem>) = db.withTransaction {
        dao.deleteItems(items)
        written(items.map { it.noteId })
    }

    /**
     * Puts the items of [listId] whose ids are in [ids] in that order (a drag in the list, the design review, D9), in the
     * places that they have: the others, like those that are checked, keep theirs. Unknown ids are ignored.
     */
    suspend fun reorder(listId: Long, ids: List<Long>) = db.withTransaction {
        val all = dao.items(listId).sortedWith(compareBy(ListItem::position, ListItem::id))
        val byId = all.associateBy { it.id }
        val moved = ids.distinct().mapNotNull { byId[it] }
        val inTurn = moved.iterator()
        val dragged = moved.mapTo(HashSet()) { it.id }
        all.map { if (it.id in dragged) inTurn.next() else it }.forEachIndexed { place, item ->
            if (item.position != place) dao.updateItem(item.copy(position = place))
        }
        written(listOf(listId))
    }

    /**
     * The items of [listId] that [text] names, without its quantity ("2 חלב"): the same text, else items that hold it
     * ("חלב" → "חלב 3%"), else items whose every word is in it ("לקנות ביצים" → "ביצים", U67), the longest first.
     */
    suspend fun findItems(listId: Long, text: String): List<ListItem> {
        val key = HebrewText.normalize(ItemQuantity.split(text).text)
        if (key.isEmpty()) return emptyList()
        val items = dao.items(listId)
        val exact = items.filter { HebrewText.normalize(it.text) == key }
        if (exact.isNotEmpty()) return exact
        val holding = items.filter { HebrewText.normalize(it.text).contains(key) }
        if (holding.isNotEmpty()) return holding
        val said = HebrewText.contentWords(key)
        return items.filter { item ->
            val words = HebrewText.contentWords(HebrewText.normalize(item.text))
            words.isNotEmpty() && words.all { word -> said.any { HebrewText.saysWord(it, word) } }
        }.sortedByDescending { it.text.length }
    }

    suspend fun clearDone(listId: Long): List<ListItem> = db.withTransaction {
        val done = dao.items(listId).filter { it.done }
        dao.clearDone(listId)
        if (done.isNotEmpty()) written(listOf(listId))
        done
    }

    /** Puts back items that were removed, unless their list is gone since. */
    suspend fun restoreItems(items: List<ListItem>) {
        db.withTransaction { dao.insertItems(withLiveList(items)) }
    }
}

class HistoryRepository(private val dao: HistoryDao, private val clock: Clock) {
    fun recent(limit: Int = 50): Flow<List<HistoryEntry>> = dao.observeRecent(limit)

    suspend fun last(): HistoryEntry? = dao.last()

    suspend fun record(
        text: String,
        source: String,
        outcome: String,
        toolId: String? = null,
        say: String? = null,
        understood: String? = null,
        score: Double? = null,
    ) {
        dao.insert(
            HistoryEntry(
                text = text,
                source = source,
                outcome = outcome,
                toolId = toolId,
                say = say,
                createdAt = clock.millis(),
                understood = understood,
                score = score,
            ),
        )
    }

    /** Every entry, oldest first, for the export ("ייצוא היומן"). */
    suspend fun all(): List<HistoryEntry> = dao.all()

    /** Deletes request [id] and returns it, for "ביטול" ([restore]); null when it was gone already. */
    suspend fun delete(id: Long): HistoryEntry? = dao.get(id)?.also { dao.delete(id) }

    /** Brings back a request that [delete] returned, as it was and in its place. */
    suspend fun restore(entry: HistoryEntry) {
        dao.insert(entry)
    }

    suspend fun deleteOlderThan(days: Long): Int = dao.deleteOlderThan(clock.millis() - days * 86_400_000)

    suspend fun clear() = dao.clear()
}

/**
 * Saved automations and their run history (docs/platform/automation.md). The app arms them and runs them; this keeps
 * what they are, their state and what happened each time their trigger fired.
 */
class AutomationsRepository(private val db: OzerDatabase, private val clock: Clock) {
    private val dao: AutomationDao = db.automations()

    /** Every automation, the newest first. */
    val automations: Flow<List<SavedAutomation>> = dao.observeAll()

    fun observe(id: String): Flow<SavedAutomation?> = dao.observe(id)

    /** Every automation, the oldest first: the order they are armed in. */
    suspend fun all(): List<SavedAutomation> = dao.all()

    suspend fun get(id: String): SavedAutomation? = dao.get(id)

    /**
     * The automations that are on and wait for an event on the phone ([Arming] without a time), the oldest first: what
     * the app listens for.
     */
    val watching: Flow<List<SavedAutomation>> = dao.observeWatching()

    /** [watching] as it is now. */
    suspend fun watchingNow(): List<SavedAutomation> = dao.watching()

    /**
     * Keeps what automation [id]'s steps changed, to put back when its trigger ends: [values] as (step id, builtin,
     * arguments as JSON), the order they were changed in, and [end], the trigger's answer for its end, as JSON.
     * The value already kept for a step is not replaced: it is what was there before the first of the runs, which is
     * what goes back. The steps after a wait add theirs. Returns false when nothing was kept.
     */
    suspend fun keepRestores(id: String, end: String, values: List<Triple<String, String, String>>): Boolean =
        db.withTransaction {
            if (dao.get(id) == null) return@withTransaction false
            val kept = dao.restores(id)
            val added = values.filter { (step) -> kept.none { it.stepId == step } }
            if (added.isEmpty()) return@withTransaction false
            val now = clock.millis()
            val endRow = AutomationRestore(
                automationId = id,
                stepId = "",
                toolId = AutomationRestore.END,
                previous = end,
                savedAt = now,
            )
            val rows = listOfNotNull(endRow.takeIf { kept.isEmpty() }) +
                added.map { (step, builtin, args) ->
                    AutomationRestore(
                        automationId = id,
                        stepId = step,
                        toolId = builtin,
                        previous = args,
                        savedAt = now,
                    )
                }
            dao.insertRestores(rows)
            true
        }

    /** The values kept for automation [id] ([keepRestores]), the order they were changed in, without its end. */
    suspend fun restores(id: String): List<AutomationRestore> =
        dao.restores(id).filter { it.toolId != AutomationRestore.END }

    /** Takes away what was kept for automation [id]: it was put back, or is no longer to be. */
    suspend fun dropRestores(id: String) = dao.deleteRestores(id)

    /**
     * Takes away what was kept for automation [id], now that it ended, and returns what is to be put back. What another
     * automation changed after it, and has not ended yet, stays as that one set it: the phone does not ring in the
     * middle of the second of two quiet times. The value of before goes on to that one, to put back at its own end.
     */
    suspend fun takeRestores(id: String): List<AutomationRestore> = db.withTransaction {
        val own = restores(id)
        dao.deleteRestores(id)
        val others = dao.allRestores()
        own.groupBy(::changed).flatMap { (what, rows) ->
            val next = others.firstOrNull { it.id > rows.last().id && changed(it) == what }
                ?: return@flatMap rows
            // What was there before the next one is not what this one set: it was changed by hand between them.
            val set = arguments(rows.last())[FROM]
            val before = arguments(next)
            if (set == null || set in (before - FROM).values) {
                val previous = arguments(rows.first()) - FROM + before.filterKeys { it == FROM }
                dao.updateRestore(next.copy(previous = JsonObject(previous).toString()))
            }
            emptyList()
        }
    }

    private fun arguments(row: AutomationRestore): Map<String, JsonElement> =
        Json.parseToJsonElement(row.previous).jsonObject

    /** What [row] puts back, whatever the value: the volumes of music and of calls are two things. */
    private fun changed(row: AutomationRestore) = row.toolId to arguments(row)["stream"]

    /** The ends that automations wait for to put values back ([AutomationRestore.END] rows), the oldest first. */
    suspend fun restoreEnds(): List<AutomationRestore> = dao.restoreEnds()

    /** [restoreEnds], as it changes. */
    val restoreEndsFlow: Flow<List<AutomationRestore>> = dao.observeRestoreEnds()

    /**
     * Sets what happens to automation [id]'s changes when its trigger ends: [SavedAutomation.END_KEEP] or
     * [SavedAutomation.END_RESTORE]. Keeping drops what was kept to put back.
     */
    suspend fun setOnEnd(id: String, onEnd: String): SavedAutomation? = setOptions(id) { it.copy(onEnd = onEnd) }

    /**
     * Changes how automation [id] runs, beside what it does. [SavedAutomation.END_KEEP] drops what was kept to put back
     * when its trigger ends. Returns the automation as it is now, or null when it is gone.
     */
    suspend fun setOptions(id: String, change: (AutomationOptions) -> AutomationOptions): SavedAutomation? =
        db.withTransaction {
            val automation = dao.get(id) ?: return@withTransaction null
            val options = change(automation.options)
            require(options.onEnd == SavedAutomation.END_KEEP || options.onEnd == SavedAutomation.END_RESTORE) {
                "onEnd is '${options.onEnd}'"
            }
            if (options.onEnd == SavedAutomation.END_KEEP) dao.deleteRestores(id)
            if (automation.options == options) return@withTransaction automation
            automation.copy(
                onEnd = options.onEnd,
                notifyAfterRun = options.notifyAfterRun,
                askFirst = options.askFirst,
                updatedAt = clock.millis(),
            ).also { dao.update(it) }
        }

    /** Saves a confirmed automation: its [plan] as ozer-plan/1 JSON and what it does in [words]. */
    suspend fun add(plan: String, words: AutomationWords, id: String = UUID.randomUUID().toString()): SavedAutomation {
        val now = clock.millis()
        val automation = SavedAutomation(
            id = id,
            title = words.title,
            plan = plan,
            createdAt = now,
            updatedAt = now,
            whenText = words.whenText,
            ifText = words.ifText,
            thenText = words.thenText,
            triggerTool = words.triggerTool,
        )
        dao.insert(automation)
        return automation
    }

    /** Saves a confirmed automation: its [plan] as ozer-plan/1 JSON and what it does in words ([title]). */
    suspend fun add(plan: String, title: String, id: String = UUID.randomUUID().toString()): SavedAutomation =
        add(plan, AutomationWords(title), id)

    /**
     * Changes what automation [id] does: its [plan] as ozer-plan/1 JSON, in [words]. Its runs are counted anew, since a
     * plan that runs once has not run yet; its history, its name and whether it is on stay. The caller arms it. Returns
     * the automation, or null when it is gone.
     */
    suspend fun change(id: String, plan: String, words: AutomationWords): SavedAutomation? = db.withTransaction {
        val automation = dao.get(id) ?: return@withTransaction null
        automation.copy(
            title = words.title,
            plan = plan,
            runs = 0,
            updatedAt = clock.millis(),
            whenText = words.whenText,
            ifText = words.ifText,
            thenText = words.thenText,
            triggerTool = words.triggerTool,
        ).also { dao.update(it) }
    }

    /**
     * Records what [id] is armed for: [next], or no alarm (null). An automation that is off keeps no alarm whatever
     * [next] says. Returns the automation as it is now, or null when it is gone.
     */
    suspend fun armed(id: String, next: Arming?): SavedAutomation? = db.withTransaction {
        val automation = dao.get(id) ?: return@withTransaction null
        val armed = automation.armedFor(next)
        if (armed != automation) dao.update(armed)
        armed
    }

    /** Turns [id] on or off; the caller arms or disarms it. */
    suspend fun setEnabled(id: String, enabled: Boolean): SavedAutomation? = db.withTransaction {
        val automation = dao.get(id) ?: return@withTransaction null
        automation.copy(enabled = enabled, updatedAt = clock.millis()).also { dao.update(it) }
    }

    /**
     * Records that [id]'s trigger fired, in one transaction: its state after it ([runs], [lastRunAt], and [enabled],
     * which turns off after the last run `repeat` allows), the [run], and what it is armed for [next]. A run never
     * turns on an automation that was turned off while it ran. Returns the automation as it is now, or null when it is
     * gone (and then records nothing).
     */
    suspend fun fired(
        id: String,
        runs: Int,
        lastRunAt: Long?,
        enabled: Boolean,
        run: AutomationRunEntry,
        next: Arming?,
    ): SavedAutomation? = db.withTransaction {
        val automation = dao.get(id) ?: return@withTransaction null
        val state = automation.copy(runs = runs, lastRunAt = lastRunAt, enabled = automation.enabled && enabled)
        val after = (if (state != automation) state.copy(updatedAt = clock.millis()) else state).armedFor(next)
        if (after != automation) dao.update(after)
        dao.insertRun(run.copy(automationId = id))
        after
    }

    /** Names [id] ("מצב לילה"); a blank [name] takes its name away. Returns the automation, or null when it is gone. */
    suspend fun rename(id: String, name: String?): SavedAutomation? = db.withTransaction {
        val automation = dao.get(id) ?: return@withTransaction null
        val named = name?.trim()?.ifEmpty { null }
        if (named == automation.name) return@withTransaction automation
        automation.copy(name = named, updatedAt = clock.millis()).also { dao.update(it) }
    }

    /**
     * Records a [run] that changed nothing of the automation's state, such as one run by hand ("הרצה עכשיו"). Returns
     * false when the automation is gone, and then records nothing.
     */
    suspend fun recordRun(run: AutomationRunEntry): Boolean = db.withTransaction {
        if (dao.get(run.automationId) == null) return@withTransaction false
        dao.insertRun(run)
        true
    }

    /** Deletes [id] and its run history; the caller disarms it. */
    suspend fun delete(id: String) = dao.delete(id)

    /** Puts back [automation], which [delete] took away. Its runs and what they kept are gone. */
    suspend fun restore(automation: SavedAutomation) = db.withTransaction {
        if (dao.get(automation.id) == null) dao.insert(automation)
    }

    /** [id]'s run history, the latest first. */
    fun runs(id: String, limit: Int = RUNS_SHOWN): Flow<List<AutomationRunEntry>> = dao.observeRuns(id, limit)

    /** The latest runs of every automation. */
    fun recentRuns(limit: Int = RUNS_SHOWN): Flow<List<AutomationRunEntry>> = dao.observeRecentRuns(limit)

    /** Deletes the runs older than [days] days. */
    suspend fun deleteRunsOlderThan(days: Long): Int = dao.deleteRunsOlderThan(clock.millis() - days * 86_400_000)

    companion object {
        /** How many runs the history shows. */
        const val RUNS_SHOWN = 50

        /** Of what is put back: what the step set, so that a change by hand since is seen. */
        private const val FROM = "from"

        private fun SavedAutomation.armedFor(next: Arming?): SavedAutomation {
            val armed = next?.takeIf { enabled }
            return copy(nextAt = armed?.at, nextText = armed?.text, nextData = armed?.data)
        }
    }
}
