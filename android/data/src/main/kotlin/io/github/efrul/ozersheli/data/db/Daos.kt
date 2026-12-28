package io.github.efrul.ozersheli.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import io.github.efrul.ozersheli.data.model.AutomationRestore
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.NoteLabel
import io.github.efrul.ozersheli.data.model.NoteWithItems
import io.github.efrul.ozersheli.data.model.PersonalAction
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.model.ShulWithMinyanim
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import kotlinx.coroutines.flow.Flow

/** What is written in a row, and which one it is: all but its place and its check. */
private val NoteItem.words get() = Triple(id, text, quantity)

private fun NoteItem.says(row: NoteItem) = words == row.words && done == row.done

/** This row with what changed from [old] to [new]; what changed in it elsewhere stays. */
private fun NoteItem.changed(old: NoteItem?, new: NoteItem) = copy(
    text = if (new.text == old?.text) text else new.text,
    done = if (new.done == old?.done) done else new.done,
    quantity = if (old != null && new.quantity == old.quantity) quantity else new.quantity,
)

@Dao
interface NoteDao {
    /** The notes of the notes screen: neither put away nor thrown out. */
    @Query(
        "SELECT * FROM notes WHERE archivedAt IS NULL AND deletedAt IS NULL " +
            "ORDER BY pinned DESC, updatedAt DESC, id DESC",
    )
    fun observeAll(): Flow<List<Note>>

    @Query(
        "SELECT * FROM notes WHERE archivedAt IS NOT NULL AND deletedAt IS NULL ORDER BY archivedAt DESC, id DESC",
    )
    fun observeArchived(): Flow<List<Note>>

    /** The ids of the notes of both, in one read: a note that moves between them is never missing. */
    @Query("SELECT id FROM notes WHERE deletedAt IS NULL")
    fun observeIds(): Flow<List<Long>>

    @Query("SELECT * FROM notes WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC, id DESC")
    fun observeTrashed(): Flow<List<Note>>

    @Query("SELECT * FROM notes WHERE id = :id")
    fun observe(id: Long): Flow<Note?>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun get(id: Long): Note?

    @Query("SELECT * FROM notes WHERE id IN (:ids)")
    suspend fun get(ids: List<Long>): List<Note>

    /** A note with its rows, read together. */
    @Transaction
    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getWithItems(id: Long): NoteWithItems?

    @Transaction
    @Query("SELECT * FROM notes WHERE id = :id")
    fun observeWithItems(id: Long): Flow<NoteWithItems?>

    /** Every note that is not in the trash, the ones that were put away last. */
    @Query("SELECT * FROM notes WHERE deletedAt IS NULL ORDER BY archivedAt IS NOT NULL, updatedAt DESC, id DESC")
    suspend fun all(): List<Note>

    /** The rows of every checklist, for a search in what they say. */
    @Query("SELECT * FROM note_items ORDER BY noteId, position, id")
    suspend fun allItems(): List<NoteItem>

    @Insert
    suspend fun insert(note: Note): Long

    @Update
    suspend fun update(note: Note)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: Long)

    /**
     * The editor's fields alone, so a stale copy of the note never writes back its reminder, or takes it out of the
     * trash. Returns how many notes there are with this [id].
     */
    @Query(
        "UPDATE notes SET title = :title, body = :body, color = :color, pinned = :pinned, checklist = :checklist, " +
            "updatedAt = :updatedAt WHERE id = :id",
    )
    suspend fun updateContent(
        id: Long,
        title: String,
        body: String,
        color: String?,
        pinned: Boolean,
        checklist: Boolean,
        updatedAt: Long,
    ): Int

    /**
     * [updateContent] and the note's [rows] together, in their order; null rows are those of a note that is not a
     * checklist. [was] are its rows as whoever writes knew them, and only what is not as in them is written: a row that
     * was added, checked or taken out elsewhere since stays so. Without [was] the rows are these alone.
     *
     * When the note was written is [at], unless nothing but checks, its color or its pin changed: a check leaves a list
     * in its place among the notes. Returns the ids that [rows] have now, null for one that is gone, or null without a
     * note.
     */
    @Transaction
    suspend fun write(
        id: Long,
        title: String,
        body: String,
        color: String?,
        pinned: Boolean,
        rows: List<NoteItem>?,
        was: List<NoteItem>?,
        at: Long,
    ): List<Long?>? {
        val note = get(id) ?: return null
        val there = items(id).sortedWith(compareBy(NoteItem::position, NoteItem::id))
        val here = there.associateBy { it.id }
        val known = (was ?: there).associateBy { it.id }
        val given = rows.orEmpty().map { row ->
            val now = here[row.id]
            val old = known[row.id]
            when {
                now != null -> now.changed(old, row)

                // It was taken out elsewhere, and nothing was done with it here since.
                old != null && old.says(row) -> null

                else -> row.copy(noteId = id, createdAt = if (row.createdAt > 0) row.createdAt else at)
            }
        }
        val left = rows.orEmpty().mapTo(HashSet()) { it.id }
        // What was added elsewhere comes last, in a note that is still a checklist.
        val (added, gone) = there.filter { it.id !in left }.partition { rows != null && it.id !in known }
        deleteRows(gone)
        val all = given.filterNotNull() + added
        // One that was moved to another list is there with its id, and a new row here.
        val elsewhere = existing(all.map { it.id }.filter { it > 0 && it !in here }).toSet()
        val ids = all.mapIndexed { place, row ->
            val placed = row.copy(position = place)
            when (here[row.id]) {
                null -> insertItems(listOf(if (row.id in elsewhere) placed.copy(id = 0) else placed)).single()
                placed -> row.id
                else -> updateRow(placed).let { row.id }
            }
        }.iterator()
        val sameWords = note.title == title && note.body == body && note.checklist == (rows != null) &&
            there.map { it.words } == all.map { it.words }
        val written = if (sameWords) note.updatedAt else at
        updateContent(id, title, body, color, pinned, checklist = rows != null, written)
        return given.map { row -> if (row == null) null else ids.next() }
    }

    @Query("SELECT id FROM note_items WHERE id IN (:ids)")
    suspend fun existing(ids: List<Long>): List<Long>

    @Update
    suspend fun updateRow(row: NoteItem)

    @Delete
    suspend fun deleteRows(rows: List<NoteItem>)

    /** A new note with its rows and labels. Returns its id. */
    @Transaction
    suspend fun insert(note: Note, rows: List<NoteItem>, labels: List<String>): Long {
        val id = insert(note)
        insertItems(rows.map { it.copy(noteId = id) })
        insertLabels(labels.map { NoteLabel(id, it) })
        return id
    }

    @Query("UPDATE notes SET pinned = :pinned WHERE id IN (:ids)")
    suspend fun setPinned(ids: List<Long>, pinned: Boolean)

    @Query("UPDATE notes SET color = :color WHERE id IN (:ids)")
    suspend fun setColor(ids: List<Long>, color: String?)

    @Query("UPDATE notes SET archivedAt = :at, pinned = 0 WHERE id IN (:ids)")
    suspend fun archive(ids: List<Long>, at: Long)

    @Query("UPDATE notes SET archivedAt = NULL WHERE id IN (:ids)")
    suspend fun unarchive(ids: List<Long>)

    @Query("UPDATE notes SET deletedAt = :at WHERE id IN (:ids)")
    suspend fun setDeletedAt(ids: List<Long>, at: Long?)

    /** Deletes for good what was thrown out [before] a time. */
    @Query("DELETE FROM notes WHERE deletedAt <= :before")
    suspend fun deleteTrashed(before: Long)

    /** Checks a row of a checklist, or takes its mark away; when the note was written stays as it was. */
    @Query("UPDATE note_items SET done = :done WHERE id = :id")
    suspend fun setItemDone(id: Long, done: Boolean)

    /** The checklist rows of every note, each note's in its order: for the cards. */
    @Query("SELECT * FROM note_items ORDER BY noteId, done, position, id")
    fun observeAllItems(): Flow<List<NoteItem>>

    /** Every note's labels: for the cards and the label filters. */
    @Query("SELECT * FROM note_labels ORDER BY noteId, label")
    fun observeAllLabels(): Flow<List<NoteLabel>>

    @Query("DELETE FROM note_labels WHERE noteId = :noteId")
    suspend fun deleteLabels(noteId: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM reminders WHERE id = :id)")
    suspend fun reminderExists(id: Long): Boolean

    @Query("SELECT * FROM note_items WHERE noteId = :noteId ORDER BY done, position, id")
    suspend fun items(noteId: Long): List<NoteItem>

    @Insert
    suspend fun insertItems(items: List<NoteItem>): List<Long>

    @Query("SELECT label FROM note_labels WHERE noteId = :noteId ORDER BY label")
    suspend fun labels(noteId: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLabels(labels: List<NoteLabel>)

    @Query("DELETE FROM note_labels WHERE label = :label AND noteId IN (:noteIds)")
    suspend fun deleteLabel(noteIds: List<Long>, label: String)

    @Query("DELETE FROM note_labels WHERE label = :label")
    suspend fun deleteLabel(label: String)

    /** A note that has [to] already keeps it once. */
    @Query("UPDATE OR REPLACE note_labels SET label = :to WHERE label = :from")
    suspend fun renameLabel(from: String, to: String)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE done = 0 ORDER BY triggerAt, id")
    fun observePending(): Flow<List<Reminder>>

    @Query("SELECT * FROM reminders WHERE done = 1 ORDER BY doneAt DESC, id DESC")
    fun observeDone(): Flow<List<Reminder>>

    @Query("SELECT * FROM reminders WHERE done = 0 ORDER BY triggerAt, id")
    suspend fun pending(): List<Reminder>

    @Query("SELECT * FROM reminders WHERE done = 0 AND triggerAt >= :from AND triggerAt < :to ORDER BY triggerAt")
    suspend fun pendingBetween(from: Long, to: Long): List<Reminder>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun get(id: Long): Reminder?

    @Insert
    suspend fun insert(reminder: Reminder): Long

    @Update
    suspend fun update(reminder: Reminder)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun delete(id: Long)
}

/** The columns of [TaskList], and which notes are lists: the checklists that were neither put away nor thrown out. */
private const val A_LIST = "SELECT id, trim(title) AS name, pinned, createdAt, updatedAt FROM notes "
private const val A_LIST_OR_PUT_AWAY = "checklist = 1 AND deletedAt IS NULL"
private const val LISTS = "$A_LIST_OR_PUT_AWAY AND archivedAt IS NULL"
private const val IN_ORDER = "ORDER BY pinned DESC, createdAt, id"

/** The lists, which are the notes that are checklists ([NoteDao] writes them). */
@Dao
interface ListDao {
    @Query(
        "SELECT n.id AS id, trim(n.title) AS title, n.pinned AS pinned, " +
            "(SELECT text FROM note_items WHERE noteId = n.id ORDER BY position, id LIMIT 1) AS firstItem, " +
            "COUNT(i.id) AS total, COALESCE(SUM(i.done), 0) AS doneCount " +
            "FROM notes n LEFT JOIN note_items i ON i.noteId = n.id " +
            "WHERE n.checklist = 1 AND n.archivedAt IS NULL AND n.deletedAt IS NULL " +
            "GROUP BY n.id ORDER BY n.pinned DESC, n.createdAt, n.id",
    )
    fun observeSummaries(): Flow<List<ListSummary>>

    /** Every list with its items. */
    @Transaction
    @Query("$A_LIST WHERE $LISTS $IN_ORDER")
    fun observeAllWithItems(): Flow<List<TaskListWithItems>>

    /** The list [id], also from the archive: whoever holds it by its id, like a widget, put it there. */
    @Transaction
    @Query("$A_LIST WHERE id = :id AND $A_LIST_OR_PUT_AWAY")
    fun observeWithItems(id: Long): Flow<TaskListWithItems?>

    @Transaction
    @Query("$A_LIST WHERE id = :id AND $A_LIST_OR_PUT_AWAY")
    suspend fun getWithItems(id: Long): TaskListWithItems?

    /** Every list with its items, those of the archive too. */
    @Transaction
    @Query("$A_LIST WHERE $A_LIST_OR_PUT_AWAY $IN_ORDER")
    suspend fun allWithItems(): List<TaskListWithItems>

    @Query("$A_LIST WHERE $LISTS $IN_ORDER")
    suspend fun allLists(): List<TaskList>

    @Query("SELECT * FROM note_items WHERE id = :id")
    suspend fun getItem(id: Long): ListItem?

    @Query("SELECT * FROM note_items WHERE noteId = :listId ORDER BY done, position, id")
    suspend fun items(listId: Long): List<ListItem>

    /** The items of every list, for what has to know of any change to them. */
    @Query("SELECT * FROM note_items ORDER BY id")
    fun observeItems(): Flow<List<ListItem>>

    @Query("SELECT COALESCE(MAX(position), -1) FROM note_items WHERE noteId = :listId")
    suspend fun maxPosition(listId: Long): Int

    @Query("UPDATE notes SET title = :name, updatedAt = :at WHERE id = :id")
    suspend fun rename(id: Long, name: String, at: Long)

    /** What is in the list was changed at [at]: more than a check, which leaves it in its place among the notes. */
    @Query("UPDATE notes SET updatedAt = :at WHERE id IN (:ids)")
    suspend fun changed(ids: Collection<Long>, at: Long)

    @Insert
    suspend fun insertItems(items: List<ListItem>): List<Long>

    @Update
    suspend fun updateItem(item: ListItem)

    @Delete
    suspend fun deleteItems(items: List<ListItem>)

    @Query("UPDATE note_items SET done = :done WHERE id = :id")
    suspend fun setDone(id: Long, done: Boolean)

    @Query("UPDATE note_items SET done = :done WHERE id IN (:ids)")
    suspend fun setAllDone(ids: List<Long>, done: Boolean)

    @Query("DELETE FROM note_items WHERE noteId = :listId AND done = 1")
    suspend fun clearDone(listId: Long): Int
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<HistoryEntry>>

    @Query("SELECT * FROM history ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun last(): HistoryEntry?

    @Insert
    suspend fun insert(entry: HistoryEntry): Long

    @Query("DELETE FROM history WHERE createdAt < :before")
    suspend fun deleteOlderThan(before: Long): Int

    @Query("DELETE FROM history")
    suspend fun clear()

    @Query("SELECT * FROM history ORDER BY createdAt ASC, id ASC")
    suspend fun all(): List<HistoryEntry>

    @Query("SELECT * FROM history WHERE id = :id")
    suspend fun get(id: Long): HistoryEntry?

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AutomationDao {
    @Query("SELECT * FROM automations ORDER BY createdAt DESC, id")
    fun observeAll(): Flow<List<SavedAutomation>>

    @Query("SELECT * FROM automations WHERE id = :id")
    fun observe(id: String): Flow<SavedAutomation?>

    @Query("SELECT * FROM automations ORDER BY createdAt, id")
    suspend fun all(): List<SavedAutomation>

    @Query("SELECT * FROM automations WHERE id = :id")
    suspend fun get(id: String): SavedAutomation?

    /** The automations that are on and wait for an event on the phone: no alarm, and the trigger's answer kept. */
    @Query(
        "SELECT * FROM automations WHERE enabled = 1 AND nextAt IS NULL AND nextData IS NOT NULL " +
            "ORDER BY createdAt, id",
    )
    fun observeWatching(): Flow<List<SavedAutomation>>

    @Query(
        "SELECT * FROM automations WHERE enabled = 1 AND nextAt IS NULL AND nextData IS NOT NULL " +
            "ORDER BY createdAt, id",
    )
    suspend fun watching(): List<SavedAutomation>

    @Insert
    suspend fun insert(automation: SavedAutomation)

    @Update
    suspend fun update(automation: SavedAutomation)

    @Query("DELETE FROM automations WHERE id = :id")
    suspend fun delete(id: String)

    @Insert
    suspend fun insertRun(run: AutomationRunEntry): Long

    @Query("SELECT * FROM automation_runs WHERE automationId = :id ORDER BY firedAt DESC, id DESC LIMIT :limit")
    fun observeRuns(id: String, limit: Int): Flow<List<AutomationRunEntry>>

    @Query("SELECT * FROM automation_runs ORDER BY firedAt DESC, id DESC LIMIT :limit")
    fun observeRecentRuns(limit: Int): Flow<List<AutomationRunEntry>>

    @Query("DELETE FROM automation_runs WHERE firedAt < :before")
    suspend fun deleteRunsOlderThan(before: Long): Int

    @Insert
    suspend fun insertRestores(restores: List<AutomationRestore>): List<Long>

    @Query("SELECT * FROM automation_restores WHERE automationId = :id ORDER BY id")
    suspend fun restores(id: String): List<AutomationRestore>

    /** What all of them keep, without the ends, in the order that it was changed in. */
    @Query("SELECT * FROM automation_restores WHERE toolId != :end ORDER BY id")
    suspend fun allRestores(end: String = AutomationRestore.END): List<AutomationRestore>

    @Update
    suspend fun updateRestore(restore: AutomationRestore)

    @Query("DELETE FROM automation_restores WHERE automationId = :id")
    suspend fun deleteRestores(id: String)

    @Query("SELECT * FROM automation_restores WHERE toolId = :end ORDER BY id")
    suspend fun restoreEnds(end: String = AutomationRestore.END): List<AutomationRestore>

    @Query("SELECT * FROM automation_restores WHERE toolId = :end ORDER BY id")
    fun observeRestoreEnds(end: String = AutomationRestore.END): Flow<List<AutomationRestore>>
}

@Dao
interface ActionDao {
    @Query("SELECT * FROM actions ORDER BY position, createdAt, id")
    fun observeAll(): Flow<List<PersonalAction>>

    @Query("SELECT * FROM actions ORDER BY position, createdAt, id")
    suspend fun all(): List<PersonalAction>

    @Query("SELECT * FROM actions WHERE id = :id")
    suspend fun get(id: String): PersonalAction?

    @Insert
    suspend fun insert(action: PersonalAction)

    @Update
    suspend fun update(action: PersonalAction)

    @Query("DELETE FROM actions WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface EventDao {
    /**
     * Events that start in [from, to), and every repeating one, whose times the caller works out (a Hebrew yearly
     * event needs the Hebrew calendar, which is not in SQL).
     */
    @Query(
        "SELECT * FROM events WHERE (startAt >= :from AND startAt < :to) OR repeat != 'NONE' " +
            "ORDER BY startAt, id",
    )
    fun observeBetween(from: Long, to: Long): Flow<List<CalendarEvent>>

    @Query(
        "SELECT * FROM events WHERE (startAt >= :from AND startAt < :to) OR repeat != 'NONE' " +
            "ORDER BY startAt, id",
    )
    suspend fun between(from: Long, to: Long): List<CalendarEvent>

    @Query("SELECT * FROM events WHERE id = :id")
    suspend fun get(id: Long): CalendarEvent?

    @Query("SELECT * FROM events ORDER BY startAt, id")
    suspend fun all(): List<CalendarEvent>

    /** The events with an alert that start at [from] or later, and every repeating one with an alert. */
    @Query(
        "SELECT * FROM events WHERE reminders IS NOT NULL AND reminders != '' " +
            "AND (startAt >= :from OR repeat != 'NONE') ORDER BY startAt, id",
    )
    suspend fun withAlerts(from: Long): List<CalendarEvent>

    @Insert
    suspend fun insert(event: CalendarEvent): Long

    @Update
    suspend fun update(event: CalendarEvent)

    @Query("DELETE FROM events WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface MinyanDao {
    /** Every synagogue with its prayers, in the user's order (since version 10, ADR-0024). */
    @Transaction
    @Query("SELECT * FROM shuls ORDER BY position, id")
    fun observeAll(): Flow<List<ShulWithMinyanim>>

    @Transaction
    @Query("SELECT * FROM shuls ORDER BY position, id")
    suspend fun all(): List<ShulWithMinyanim>

    @Transaction
    @Query("SELECT * FROM shuls WHERE id = :id")
    suspend fun get(id: Long): ShulWithMinyanim?

    @Query("SELECT COALESCE(MAX(position), -1) FROM shuls")
    suspend fun maxPosition(): Int

    @Insert
    suspend fun insertShul(shul: Shul): Long

    /** Returns how many there were to change: 0 when it was deleted meanwhile. */
    @Update
    suspend fun updateShul(shul: Shul): Int

    @Query("DELETE FROM shuls WHERE id = :id")
    suspend fun deleteShul(id: Long)

    @Insert
    suspend fun insertMinyanim(minyanim: List<Minyan>): List<Long>

    @Update
    suspend fun updateMinyan(minyan: Minyan)

    @Query("UPDATE minyanim SET remindBefore = :before WHERE id = :id")
    suspend fun remindBefore(id: Long, before: Int?)

    @Transaction
    suspend fun remind(before: Map<Long, Int?>) = before.forEach { (id, minutes) -> remindBefore(id, minutes) }

    @Query("DELETE FROM minyanim WHERE id = :id")
    suspend fun deleteMinyan(id: Long)

    @Query("DELETE FROM minyanim WHERE shulId = :shulId")
    suspend fun deleteMinyanimOf(shulId: Long)

    /**
     * [shul] as it is now, with [minyanim] and no others: new when its id is 0, and again when it was deleted while it
     * was edited. Returns its id.
     */
    @Transaction
    suspend fun write(shul: Shul, minyanim: List<Minyan>): Long {
        val id = if (shul.id == 0L || updateShul(shul) == 0) insertShul(shul) else shul.id
        deleteMinyanimOf(id)
        insertMinyanim(minyanim.map { it.copy(shulId = id) })
        return id
    }
}
