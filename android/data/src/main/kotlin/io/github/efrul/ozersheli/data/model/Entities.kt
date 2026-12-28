package io.github.efrul.ozersheli.data.model

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import java.io.Serializable

/**
 * A note. [color] is a note-tint id from the design system ("primary", "yellow"…), so it follows the preset.
 *
 * Since version 7 (docs/design/screens.md §4): [checklist] shows it as a checklist, whose rows are its [NoteItem]s (the
 * body stays, above them); since version 12 every list is such a note, and its name is the [title] ([TaskList]).
 * [reminderId] is the reminder set on it, which goes back to null when that reminder is deleted. Its labels are [NoteLabel] rows.
 */
@Entity(
    tableName = "notes",
    foreignKeys = [
        ForeignKey(
            entity = Reminder::class,
            parentColumns = ["id"],
            childColumns = ["reminderId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("reminderId")],
)
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val color: String? = null,
    val pinned: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "0") val checklist: Boolean = false,
    val reminderId: Long? = null,
    /** When it was put away in the archive; null for a note of the notes screen (since version 9). */
    val archivedAt: Long? = null,
    /** When it was thrown in the trash, which deletes it for good some time later; null otherwise (since version 9). */
    val deletedAt: Long? = null,
)

/**
 * A row of a checklist (since version 7), an item of a list. Goes with its note. [quantity] and [createdAt] since version
 * 12: before it lists had items of their own.
 */
@Entity(
    tableName = "note_items",
    foreignKeys = [
        ForeignKey(
            entity = Note::class,
            parentColumns = ["id"],
            childColumns = ["noteId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("noteId")],
)
data class NoteItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val text: String,
    val done: Boolean = false,
    /** Its place among all the rows, also while it is checked: taking the mark away puts it back there. */
    val position: Int = 0,
    /** How much of it, in its written form ("×2", "10", "1 ק״ג"), shown at the side of the row; see `ItemQuantity`. */
    val quantity: String? = null,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
)

/** A note with its rows, in no order ([asShown]). */
data class NoteWithItems(
    @Embedded val note: Note,
    @Relation(parentColumn = "id", entityColumn = "noteId")
    val items: List<NoteItem>,
)

/** The rows as they are shown: those that are checked under the others, and each part in its order. */
fun List<NoteItem>.asShown(): List<NoteItem> = sortedWith(compareBy(NoteItem::done, NoteItem::position, NoteItem::id))

/**
 * A label on a note ("עבודה", "מתכונים"), one row per note and label (since version 7). [label] is kept as it was
 * written; the notes screen filters by it.
 */
@Entity(
    tableName = "note_labels",
    primaryKeys = ["noteId", "label"],
    foreignKeys = [
        ForeignKey(
            entity = Note::class,
            parentColumns = ["id"],
            childColumns = ["noteId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("label")],
)
data class NoteLabel(val noteId: Long, val label: String)

/**
 * How a reminder repeats, stored by name. [MONTH_END] is the last day of every month, [HEBREW_MONTHLY] a day of every
 * Hebrew month (`hebrewDay`) and [HEBREW_MONTH_END] the last day of it. [HEBREW_YEARLY] is every year on its Hebrew date
 * (`hebrewDay`, `hebrewMonth`), since 0.5.
 */
enum class ReminderRepeat {
    NONE,
    DAILY,
    WEEKDAYS,
    WEEKLY,
    MONTHLY,
    MONTH_END,
    HEBREW_MONTHLY,
    HEBREW_MONTH_END,
    HEBREW_YEARLY,
}

/**
 * How a reminder or the alert of an event comes (docs/design/screens.md §5): only a line in the notification shade
 * ([QUIET]), a banner with the notification sound ([SOUND]), ringing like an alarm clock until it is stopped ([RING]),
 * or ringing over the whole screen, a locked one too ([FULL]).
 */
enum class AlertStyle { QUIET, SOUND, RING, FULL }

/**
 * A reminder. Times are epoch milliseconds; the alarm is armed by the app (AlarmManager). A repeating reminder keeps
 * one row whose [triggerAt] is its next time.
 *
 * [dayOfMonth] is the day a monthly reminder repeats on (1–31), kept apart from [triggerAt] because a short month
 * moves that one time to its last day ("ב-31" is February 28th, then March 31st again). It is null for every other
 * reminder, and for monthly ones made before schema version 2, which repeat on the day of [triggerAt].
 *
 * Since version 7 (docs/design/screens.md §5): [priority] is [PRIORITY_LOW], [PRIORITY_NORMAL] or [PRIORITY_HIGH].
 * [hebrewDay] and [hebrewMonth] are the Hebrew date a reminder repeats on every year, kept like [dayOfMonth] because
 * the Gregorian date moves; months are numbered as in KosherJava's `JewishCalendar` (Nisan 1 … Adar 12, Adar II 13):
 * a date in the Adar of a common year is 12, and in a leap year 12 (Adar I) or 13 (Adar II). [hebrewRule] is the
 * answer to the question asked once when that date is not in every year, which says what it is in the other kind of
 * year: see [HebrewDateRule].
 * All three are null for any other reminder.
 *
 * Since version 8: [alertStyle] is how it comes when it is due, or null for what the settings say.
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
    @ColumnInfo(defaultValue = "0") val priority: Int = PRIORITY_NORMAL,
    val hebrewDay: Int? = null,
    val hebrewMonth: Int? = null,
    val hebrewRule: String? = null,
    val alertStyle: AlertStyle? = null,
) {
    companion object {
        const val PRIORITY_LOW = -1
        const val PRIORITY_NORMAL = 0
        const val PRIORITY_HIGH = 1
    }
}

/**
 * A list ("קניות", "מטלות"): a [Note] that is a checklist, as what works with lists sees it. Until version 12 lists had
 * a table of their own ([FormerLists]). Named TaskList to avoid clashing with kotlin.collections.List.
 */
data class TaskList(
    val id: Long = 0,
    /** The title of the note, which may be blank. */
    val name: String,
    val pinned: Boolean = false,
    val createdAt: Long = 0,
    /** When something was written in it; a check is not that. */
    val updatedAt: Long = createdAt,
)

/** An item of a list is a row of a checklist, whose `noteId` is the list. */
typealias ListItem = NoteItem

/** The ids that lists had while they were a table of their own, which widgets, icons and backups may still hold. */
object FormerLists {
    /** Above every note there was: the lists went after the notes, with their numbers and their order. */
    const val FIRST = 1_000_000L

    /** The note that the list [id] is since version 12. */
    fun noteId(id: Long): Long = if (id in 0 until FIRST) FIRST + id else id

    /** The id that [noteId] had as a list, or null for one that never was. */
    fun formerId(noteId: Long): Long? = (noteId - FIRST).takeIf { it in 1 until FIRST }
}

data class TaskListWithItems(
    @Embedded val list: TaskList,
    @Relation(entity = NoteItem::class, parentColumn = "id", entityColumn = "noteId")
    val items: List<ListItem>,
) {
    /** The items as they are shown: the checked ones under the others. */
    val sortedItems: List<ListItem> get() = items.asShown()
}

/** A list with how many items it has and how many of them are checked, to choose it by. */
data class ListSummary(
    val id: Long,
    /** The name it was given, which may be blank. */
    val title: String,
    val pinned: Boolean,
    @ColumnInfo(name = "total") val total: Int,
    @ColumnInfo(name = "doneCount") val doneCount: Int,
    /** Its first item, by which one without a name is known. */
    val firstItem: String? = null,
) {
    val name: String get() = title.ifBlank { firstItem.orEmpty() }
}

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
 *
 * Since version 7 (ADR-0019, docs/design/screens.md §7): [onEnd] is what happens when a trigger that has an end ends
 * (disconnecting, leaving a place, the end of a time range): [END_KEEP] or [END_RESTORE]. [notifyAfterRun] shows the
 * notification after it runs, as before version 7; one that failed is always told. [askFirst] asks before it runs
 * what it does: a command on the assistant, and any other in a notification. An automation whose plan has no trigger is the steps of a personal action
 * ([PersonalAction.automationId]).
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
    @ColumnInfo(defaultValue = "'keep'") val onEnd: String = END_KEEP,
    @ColumnInfo(defaultValue = "1") val notifyAfterRun: Boolean = true,
    @ColumnInfo(defaultValue = "0") val askFirst: Boolean = false,
) {
    companion object {
        /** When the trigger ends, nothing changes back. */
        const val END_KEEP = "keep"

        /** When the trigger ends, the steps that can be undone go back to the values in `automation_restores`. */
        const val END_RESTORE = "restore"
    }
}

/**
 * What the user chose about how an automation runs, beside what it does: the choices of its page. [SavedAutomation] says
 * what each of them means.
 */
data class AutomationOptions(
    val onEnd: String = SavedAutomation.END_KEEP,
    val notifyAfterRun: Boolean = true,
    val askFirst: Boolean = false,
)

val SavedAutomation.options: AutomationOptions get() = AutomationOptions(onEnd, notifyAfterRun, askFirst)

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

/**
 * What a step changed when its automation fired, kept so that [SavedAutomation.END_RESTORE] can put it back when the
 * trigger ends, even after the process was stopped (ADR-0019: the undo of a run lives in memory only). [previous] is the
 * value before the step as JSON, in the form the step's tool reads (`{"on": true}`, `{"level": 7}`). Rows are deleted
 * once restored, and go with their automation.
 *
 * Since 0.5 (docs/platform/automation.md §3.1): [toolId] is the builtin that puts the value back (`volume.set` for a
 * step of `volume.adjust`), and [previous] its arguments. One row of each automation that has any is [END] rather
 * than a value: [previous] is then the answer of the trigger's end, which the events are matched against, kept with
 * the values because an automation that ran its last time is no longer armed.
 */
@Entity(
    tableName = "automation_restores",
    foreignKeys = [
        ForeignKey(
            entity = SavedAutomation::class,
            parentColumns = ["id"],
            childColumns = ["automationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("automationId")],
)
data class AutomationRestore(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val automationId: String,
    val stepId: String,
    val toolId: String,
    val previous: String,
    val savedAt: Long,
) {
    companion object {
        /** [toolId] of the row that keeps when the trigger ends. */
        const val END = "automation.end"
    }
}

/**
 * A personal action (ADR-0019, docs/design/screens.md §17): its [name], which is also what to say to run it, its [icon]
 * (an icon id of the design system), and what a tap does ([kind], one of the `KIND_` values, with [target] as JSON):
 *
 * - [KIND_RUN_PLAN]: steps in ozer-plan/1, kept in [target] as a plan without a trigger, whose source says each step in
 *   words. "להפעיל לבד" makes an automation of its own that starts with the same steps. [automationId] is of the time
 *   when the steps were meant to be kept there, and is not used.
 * - [KIND_OPEN_SCREEN]: `{"screen": "zmanim", "args": {…}}`. [KIND_TOGGLE]: `{"tool": "torch.set", "args": {…}}`.
 *   [KIND_LISTEN]: `{"tool": "notes.create"}`. [KIND_SAY], [KIND_TYPE]: `{"text": "…"}`.
 *
 * A value left to "לשאול בכל פעם" is a slot missing from the arguments or the plan, so the assistant asks for it.
 * [showWhen] is when it is suggested, as ozer-plan/1 conditions in JSON (`{"if": […]}`), null for always. [places] is
 * where the user put it, comma-separated `PLACE_` values. [position] orders it among the user's own actions.
 */
@Entity(
    tableName = "actions",
    foreignKeys = [
        ForeignKey(
            entity = SavedAutomation::class,
            parentColumns = ["id"],
            childColumns = ["automationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("automationId")],
)
data class PersonalAction(
    @PrimaryKey val id: String,
    val name: String,
    val icon: String? = null,
    val kind: String,
    val target: String? = null,
    val automationId: String? = null,
    val showWhen: String? = null,
    @ColumnInfo(defaultValue = "''") val places: String = "",
    @ColumnInfo(defaultValue = "0") val position: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
) {
    companion object {
        const val KIND_OPEN_SCREEN = "open_screen"
        const val KIND_TOGGLE = "toggle"
        const val KIND_RUN_PLAN = "run_plan"
        const val KIND_LISTEN = "listen"
        const val KIND_SAY = "say"
        const val KIND_TYPE = "type"

        const val PLACE_HOME = "home"
        const val PLACE_WIDGET = "widget"
        const val PLACE_QUICK_SETTINGS = "quick_settings"
        const val PLACE_SHORTCUT = "shortcut"
    }
}

/**
 * How an event repeats. [MONTH_END] is the last day of every month, [HEBREW_MONTHLY] a day of every Hebrew month and
 * [HEBREW_MONTH_END] the last day of it (`MonthDays` in core:builtins). Stored by name.
 */
enum class EventRepeat {
    NONE,
    DAILY,
    WEEKLY,
    MONTHLY,
    MONTH_END,
    HEBREW_MONTHLY,
    HEBREW_MONTH_END,
    YEARLY,
    HEBREW_YEARLY,
}

/**
 * The answer to the question asked once when an event or reminder falls on a Hebrew date that not every year has
 * (ADR-0020), stored as its [name] (`hebrewRule`): Adar in a leap year ([ADAR_I], [ADAR_II], [BOTH_ADARS]), and the
 * 30th of Cheshvan or Kislev in a year where the month is short ([DAY_29], [NEXT_DAY]).
 */
enum class HebrewDateRule { ADAR_I, ADAR_II, BOTH_ADARS, DAY_29, NEXT_DAY }

/**
 * An event of the assistant's own calendar (ADR-0020, docs/design/screens.md §14). [startAt] and [endAt] are epoch
 * milliseconds; an [allDay] event starts at local midnight of its day. [dateBasis] says which calendar the user chose
 * it by ("gregorian" or "hebrew"); a Hebrew one keeps its Hebrew date in [hebrewDay], [hebrewMonth] and [hebrewYear],
 * with [hebrewRule] when the date needed it. Months are numbered as in KosherJava's `JewishCalendar` (Nisan 1 … Adar
 * 12, Adar II 13): Adar of a common year is 12, and in a leap year 12 (Adar I) or 13 (Adar II); [hebrewRule] says what
 * it is in the other kind of year.
 * [reminders] is how long before it to remind, in minutes, comma-separated ("1440,30"): before its start, or before
 * the midnight an [allDay] one starts at, so that "-540" is nine in its morning. Since version 8, [alertStyle] is how
 * they come, or null for what the settings say. [location] and [note] are free text.
 */
@Entity(tableName = "events", indices = [Index("startAt")])
data class CalendarEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val startAt: Long,
    val endAt: Long? = null,
    val allDay: Boolean = false,
    val repeat: EventRepeat = EventRepeat.NONE,
    val dateBasis: String = BASIS_GREGORIAN,
    val hebrewDay: Int? = null,
    val hebrewMonth: Int? = null,
    val hebrewYear: Int? = null,
    val hebrewRule: String? = null,
    val location: String? = null,
    val note: String? = null,
    val reminders: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val alertStyle: AlertStyle? = null,
) {
    /** The minutes of [reminders], the earliest alert first. */
    val alerts: List<Int>
        get() = reminders.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.distinct().sortedDescending()

    companion object {
        const val BASIS_GREGORIAN = "gregorian"
        const val BASIS_HEBREW = "hebrew"
    }
}

/**
 * A synagogue the user prays in (ADR-0024, docs/design/screens.md §19), since version 10: its [name] as they call it,
 * [address] when they wrote one, for navigating to it, and a [note] ("הכניסה מהחצר"). [position] orders them as the user
 * added them. Its prayers are [Minyan] rows.
 */
@Entity(tableName = "shuls")
data class Shul(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val address: String? = null,
    val note: String? = null,
    @ColumnInfo(defaultValue = "0") val position: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    /** The neighborhood, as the user calls it: "מתי מנחה בגבעת הזית" is of all that are there. Since version 11. */
    val area: String? = null,
    /** Where it is, saved while being there, for the ones near the phone. Both or neither; since version 11. */
    val latitude: Double? = null,
    val longitude: Double? = null,
) : Serializable

/**
 * A prayer in a synagogue, since version 10: [prayer] is `shacharit`, `mincha` or `arvit`, on the weekdays of [days]
 * ("1,2,3,4,5": Sunday is 1; empty is every day). A holiday counts as Shabbat and its eve as Friday: that is worked out
 * by core:builtins and not kept here.
 *
 * It is at [minute] of the day (13:15 is 795), or when that is null, [offset] minutes from the zman [zman] (a
 * `zmanim.get` id; negative is before it: "20 דקות לפני השקיעה" is `sunset`, -20). [remindBefore] is how many minutes
 * before it the phone reminds of it, each time; null for never. Goes with its synagogue.
 */
@Entity(
    tableName = "minyanim",
    foreignKeys = [
        ForeignKey(
            entity = Shul::class,
            parentColumns = ["id"],
            childColumns = ["shulId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("shulId")],
)
data class Minyan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val shulId: Long,
    val prayer: String,
    @ColumnInfo(defaultValue = "''") val days: String = "",
    val minute: Int? = null,
    val zman: String? = null,
    @ColumnInfo(defaultValue = "0") val offset: Int = 0,
    val note: String? = null,
    val remindBefore: Int? = null,
) : Serializable {
    /** The weekdays of [days], 1 (Sunday) to 7; empty is every day. */
    val weekdays: Set<Int> get() = days.split(',').mapNotNullTo(sortedSetOf()) { it.trim().toIntOrNull() }
}

data class ShulWithMinyanim(
    @Embedded val shul: Shul,
    @Relation(parentColumn = "id", entityColumn = "shulId")
    val minyanim: List<Minyan>,
)
