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

/**
 * A reminder. Times are epoch milliseconds; the alarm is armed by the app (AlarmManager). A repeating reminder keeps
 * one row whose [triggerAt] is its next time.
 *
 * [dayOfMonth] is the day a monthly reminder repeats on (1–31), kept apart from [triggerAt] because a short month
 * moves that one time to its last day ("ב-31" is February 28th, then March 31st again). It is null for every other
 * reminder, and for monthly ones made before schema version 2, which repeat on the day of [triggerAt].
 */
@Entity(tableName = "reminders", indices = [Index("triggerAt"), Index("done")])
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val triggerAt: Long,
    val repeat: ReminderRepeat = ReminderRepeat.NONE,
    val done: Boolean = false,
    val doneAt: Long? = null,
    val createdAt: Long,
    val dayOfMonth: Int? = null,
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
    /** How much of it, in its written form ("×2", "10", "1 ק״ג"), shown at the side of the row; see `ItemQuantity`. */
    val quantity: String? = null,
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

/** An open item's text, for the items line of a list card (the design review, D18). */
data class OpenListItem(val listId: Long, val text: String)

/**
 * One handled request: what was said, how it was understood, how it ended, and what the assistant answered
 * (docs/design/screens.md §13). [understood] ("תזכורת: מחר ב-08:00, לקנות חלב") and [score] since version 3.
 */
@Entity(tableName = "history", indices = [Index("createdAt")])
data class HistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val source: String,
    val outcome: String,
    val toolId: String? = null,
    val say: String? = null,
    val createdAt: Long,
    val understood: String? = null,
    val score: Double? = null,
)

/**
 * A saved automation (docs/platform/automation.md): its confirmed plan as ozer-plan/1 JSON ([plan]), what it does in
 * words as it was confirmed ([title]: "כל יום ב-07:00, רק בימי חול: פנס: תדליק"), and its state. [runs] counts the
 * times its steps ran and [lastRunAt] is the last of them, which `options.repeat` and the cooldown read.
 *
 * [nextAt] is when its alarm is armed (epoch milliseconds), [nextText] says when it fires ("כל יום ב-07:00"), and
 * [nextData] is the trigger's answer for that time as JSON, which the steps read as `{trigger.…}` when it fires. One
 * that waits for an event on the phone (the battery, Bluetooth) has no [nextAt]: [nextText] says the event
 * ("כשמחברים אוזניות"), and [nextData] is the trigger's answer with what to watch (`watch`), which the app matches each
 * event against. All three are null when nothing is armed: it is off, or it will not fire again.
 *
 * [whenText], [ifText] and [thenText] are [title] in the parts its card shows (docs/design/screens.md §7): when it fires
 * ("כל יום ב-07:00"), its conditions ("רק בימי חול", null without any), and its steps ("פנס: תדליק"). [triggerTool] is
 * the id of its trigger's tool ("trigger.place.arrive"), which its icon is chosen by. An automation saved before they
 * were kept (version 6) has none of them, and shows [title] alone. [name] is what the user called it ("מצב לילה"),
 * null until they do.
 */
@Entity(tableName = "automations")
data class SavedAutomation(
    @PrimaryKey val id: String,
    val title: String,
    val plan: String,
    val enabled: Boolean = true,
    val runs: Int = 0,
    val lastRunAt: Long? = null,
    val nextAt: Long? = null,
    val nextText: String? = null,
    val nextData: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val whenText: String? = null,
    val ifText: String? = null,
    val thenText: String? = null,
    val triggerTool: String? = null,
    val name: String? = null,
)

/**
 * A confirmed automation in words: all of it in one line ([title]), and in the parts its card shows ([SavedAutomation]'s
 * `whenText`, `ifText`, `thenText` and `triggerTool`).
 */
data class AutomationWords(
    val title: String,
    val whenText: String? = null,
    val ifText: String? = null,
    val thenText: String? = null,
    val triggerTool: String? = null,
)

/**
 * What a saved automation is armed for: an alarm at [at] (epoch milliseconds), or, when [at] is null, an event on the
 * phone; when it fires in words ([text], "כל יום ב-07:00", "כשמחברים אוזניות"); and the trigger's answer as JSON
 * ([data]), which for an event says what to watch. Stored in [SavedAutomation]'s `next…` columns.
 */
data class Arming(val at: Long?, val text: String?, val data: String?)

/**
 * One firing of an automation's trigger, for its run history (automation.md §6): when it fired, what happened
 * ([outcome], a key such as "ran", "failed" or "conditions_not_met"), what the steps said, the error of the step that
 * failed, and the steps themselves as JSON ([steps]: each one's id, tool and status).
 */
@Entity(
    tableName = "automation_runs",
    foreignKeys = [
        ForeignKey(
            entity = SavedAutomation::class,
            parentColumns = ["id"],
            childColumns = ["automationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("automationId"), Index("firedAt")],
)
data class AutomationRunEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val automationId: String,
    val firedAt: Long,
    val outcome: String,
    val say: String? = null,
    val error: String? = null,
    val steps: String? = null,
)
