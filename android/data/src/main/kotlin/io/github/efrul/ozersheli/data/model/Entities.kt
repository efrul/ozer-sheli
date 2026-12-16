package io.github.efrul.ozersheli.data.model

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/** A note. [color] is a note-tint id from the design system ("primary", "yellow"…), so it follows the preset. */
@Entity(tableName = "notes")
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val color: String? = null,
    val pinned: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

enum class ReminderRepeat { NONE, DAILY, WEEKDAYS, WEEKLY, MONTHLY }

/** A reminder. Times are epoch milliseconds; the alarm is armed by the app (AlarmManager). */
@Entity(tableName = "reminders", indices = [Index("triggerAt"), Index("done")])
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val triggerAt: Long,
    val repeat: ReminderRepeat = ReminderRepeat.NONE,
    val done: Boolean = false,
    val doneAt: Long? = null,
    val createdAt: Long,
)

/** A user list ("קניות", "מטלות"). Named TaskList to avoid clashing with kotlin.collections.List. */
@Entity(tableName = "lists", indices = [Index("name")])
data class TaskList(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val icon: String? = null,
    val pinned: Boolean = false,
    val position: Int = 0,
    val createdAt: Long,
)

@Entity(
    tableName = "list_items",
    foreignKeys = [
        ForeignKey(
            entity = TaskList::class,
            parentColumns = ["id"],
            childColumns = ["listId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("listId")],
)
data class ListItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val listId: Long,
    val text: String,
    val done: Boolean = false,
    val position: Int = 0,
    val createdAt: Long,
)

data class TaskListWithItems(
    @Embedded val list: TaskList,
    @Relation(parentColumn = "id", entityColumn = "listId")
    val items: List<ListItem>,
) {
    /** Open items first (in order), then checked ones. */
    val sortedItems: List<ListItem> get() = items.sortedWith(compareBy<ListItem> { it.done }.thenBy { it.position })
}

/** A list with its progress, for the dashboard and the lists overview. */
data class ListSummary(
    val id: Long,
    val name: String,
    val icon: String?,
    val pinned: Boolean,
    @ColumnInfo(name = "total") val total: Int,
    @ColumnInfo(name = "doneCount") val doneCount: Int,
) {
    val progress: Float get() = if (total == 0) 0f else doneCount.toFloat() / total
}

/** One handled request: what was said, how it ended, and what the assistant answered (docs/design/screens.md §13). */
@Entity(tableName = "history", indices = [Index("createdAt")])
data class HistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val source: String,
    val outcome: String,
    val toolId: String? = null,
    val say: String? = null,
    val createdAt: Long,
)
