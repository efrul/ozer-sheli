package io.github.efrul.ozersheli.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.OpenListItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY pinned DESC, updatedAt DESC, id DESC")
    fun observeAll(): Flow<List<Note>>

    @Query("SELECT * FROM notes WHERE id = :id")
    fun observe(id: Long): Flow<Note?>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun get(id: Long): Note?

    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    suspend fun all(): List<Note>

    @Query(
        "SELECT * FROM notes WHERE title LIKE '%' || :query || '%' OR body LIKE '%' || :query || '%' " +
            "ORDER BY pinned DESC, updatedAt DESC",
    )
    suspend fun search(query: String): List<Note>

    @Insert
    suspend fun insert(note: Note): Long

    @Update
    suspend fun update(note: Note)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: Long)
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

@Dao
interface ListDao {
    @Query(
        "SELECT l.id AS id, l.name AS name, l.icon AS icon, l.pinned AS pinned, " +
            "COUNT(i.id) AS total, COALESCE(SUM(i.done), 0) AS doneCount " +
            "FROM lists l LEFT JOIN list_items i ON i.listId = l.id " +
            "GROUP BY l.id ORDER BY l.pinned DESC, l.position, l.id",
    )
    fun observeSummaries(): Flow<List<ListSummary>>

    /** Open items of every list, in each list's order (the list cards' items line). */
    @Query("SELECT listId, text FROM list_items WHERE done = 0 ORDER BY listId, position, id")
    fun observeOpenItems(): Flow<List<OpenListItem>>

    @Transaction
    @Query("SELECT * FROM lists WHERE id = :id")
    fun observeWithItems(id: Long): Flow<TaskListWithItems?>

    @Transaction
    @Query("SELECT * FROM lists WHERE id = :id")
    suspend fun getWithItems(id: Long): TaskListWithItems?

    @Query("SELECT * FROM lists ORDER BY pinned DESC, position, id")
    suspend fun allLists(): List<TaskList>

    @Query("SELECT * FROM lists WHERE id = :id")
    suspend fun getList(id: Long): TaskList?

    @Query("SELECT * FROM list_items WHERE id = :id")
    suspend fun getItem(id: Long): ListItem?

    @Query("SELECT * FROM list_items WHERE listId = :listId ORDER BY done, position, id")
    suspend fun items(listId: Long): List<ListItem>

    /** Any change to lists or items; used to refresh widgets. */
    @Query("SELECT COUNT(*) + COALESCE(SUM(done), 0) * 1000 + COALESCE(MAX(id), 0) * 7 FROM list_items")
    fun observeItemsDigest(): Flow<Long>

    @Query("SELECT COALESCE(MAX(position), -1) FROM list_items WHERE listId = :listId")
    suspend fun maxPosition(listId: Long): Int

    @Query("SELECT COALESCE(MAX(position), -1) FROM lists")
    suspend fun maxListPosition(): Int

    @Insert
    suspend fun insertList(list: TaskList): Long

    @Update
    suspend fun updateList(list: TaskList)

    @Query("DELETE FROM lists WHERE id = :id")
    suspend fun deleteList(id: Long)

    @Insert
    suspend fun insertItems(items: List<ListItem>): List<Long>

    @Update
    suspend fun updateItem(item: ListItem)

    @Delete
    suspend fun deleteItems(items: List<ListItem>)

    @Query("UPDATE list_items SET done = :done WHERE id = :id")
    suspend fun setDone(id: Long, done: Boolean)

    @Query("DELETE FROM list_items WHERE listId = :listId AND done = 1")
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
}
