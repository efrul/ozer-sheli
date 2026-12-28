package io.github.efrul.ozersheli.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.AutomationRestore
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.model.EventRepeat
import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.NoteLabel
import io.github.efrul.ozersheli.data.model.PersonalAction
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.model.Shul

/**
 * The app database (docs/architecture.md §5). Schemas are exported to `android/data/schemas/`; every version bump
 * needs a migration and a migration test (`MigrationTest`).
 *
 * Versions: 1, the first; 2 adds `reminders.dayOfMonth` (an automatic migration: a new nullable column); 3 adds
 * `history.understood` and `history.score` (automatic, the same way); 4 adds the saved automations and their run
 * history (`automations`, `automation_runs`; automatic: new tables); 5 adds `list_items.quantity`; 6 adds an automation's
 * name and the parts of its card, `automations.name`, `whenText`, `ifText`, `thenText` and `triggerTool` (both
 * automatic: new nullable columns).
 *
 * 7 is the one migration of 0.5 (docs/roadmap.md, 0.5), automatic as well: new tables for the calendar's events
 * (`events`, ADR-0020), personal actions (`actions`, ADR-0019), a step's value before an automation changed it
 * (`automation_restores`), and a note's checklist rows and labels (`note_items`, `note_labels`); and new columns with
 * defaults: `notes.checklist` and `reminderId`, `reminders.priority`, `hebrewDay`, `hebrewMonth` and `hebrewRule`, and
 * `automations.onEnd`, `notifyAfterRun` and `askFirst`. The new foreign key of `notes` makes Room copy that table.
 *
 * 8 adds `reminders.alertStyle` and `events.alertStyle` (automatic: new nullable columns); 9 adds `notes.archivedAt` and
 * `deletedAt`, the archive and the trash of the notes (automatic, the same way).
 *
 * 10 adds the synagogues and the prayers in them, `shuls` and `minyanim` (ADR-0024; automatic: new tables). 11 adds
 * where each is: `area`, `latitude` and `longitude` (automatic: new nullable columns).
 *
 * 12 makes one kind of list (ADR-0028): the lists, which had tables of their own (`lists`, `list_items`), become notes
 * that are checklists, and `note_items` gets their `quantity` and `createdAt` ([ListsToNotes]).
 */
@Database(
    entities = [
        Note::class,
        Reminder::class,
        HistoryEntry::class,
        SavedAutomation::class,
        AutomationRunEntry::class,
        NoteItem::class,
        NoteLabel::class,
        AutomationRestore::class,
        PersonalAction::class,
        CalendarEvent::class,
        Shul::class,
        Minyan::class,
    ],
    version = OzerDatabase.VERSION,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
    ],
)
@TypeConverters(Converters::class)
abstract class OzerDatabase : RoomDatabase() {
    abstract fun notes(): NoteDao

    abstract fun reminders(): ReminderDao

    abstract fun lists(): ListDao

    abstract fun history(): HistoryDao

    abstract fun automations(): AutomationDao

    abstract fun actions(): ActionDao

    abstract fun events(): EventDao

    abstract fun minyanim(): MinyanDao

    companion object {
        const val NAME = "ozer.db"
        const val VERSION = 12

        fun create(context: Context): OzerDatabase =
            Room.databaseBuilder(context.applicationContext, OzerDatabase::class.java, NAME)
                .addMigrations(ListsToNotes)
                .build()

        /** For tests and previews. */
        fun inMemory(context: Context): OzerDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, OzerDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}

class Converters {
    @TypeConverter
    fun repeatToString(value: ReminderRepeat): String = value.name

    @TypeConverter
    fun stringToRepeat(value: String): ReminderRepeat =
        ReminderRepeat.entries.firstOrNull { it.name == value } ?: ReminderRepeat.NONE

    @TypeConverter
    fun alertStyleToString(value: AlertStyle?): String? = value?.name

    /** Null for a style of a later version too: the reminder then comes as the settings say. */
    @TypeConverter
    fun stringToAlertStyle(value: String?): AlertStyle? = AlertStyle.entries.firstOrNull { it.name == value }

    @TypeConverter
    fun eventRepeatToString(value: EventRepeat): String = value.name

    @TypeConverter
    fun stringToEventRepeat(value: String): EventRepeat =
        EventRepeat.entries.firstOrNull { it.name == value } ?: EventRepeat.NONE
}
