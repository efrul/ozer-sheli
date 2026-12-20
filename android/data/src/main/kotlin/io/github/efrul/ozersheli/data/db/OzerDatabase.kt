package io.github.efrul.ozersheli.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.model.TaskList

/**
 * The app database (docs/architecture.md §5). Schemas are exported to `android/data/schemas/`; every version bump
 * needs a migration and a migration test (`MigrationTest`).
 *
 * Versions: 1, the first; 2 adds `reminders.dayOfMonth` (an automatic migration: a new nullable column); 3 adds
 * `history.understood` and `history.score` (automatic, the same way); 4 adds the saved automations and their run
 * history (`automations`, `automation_runs`; automatic: new tables); 5 adds `list_items.quantity`; 6 adds an automation's
 * name and the parts of its card, `automations.name`, `whenText`, `ifText`, `thenText` and `triggerTool` (both
 * automatic: new nullable columns).
 */
@Database(
    entities = [
        Note::class,
        Reminder::class,
        TaskList::class,
        ListItem::class,
        HistoryEntry::class,
        SavedAutomation::class,
        AutomationRunEntry::class,
    ],
    version = 6,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
    ],
)
@TypeConverters(Converters::class)
abstract class OzerDatabase : RoomDatabase() {
    abstract fun notes(): NoteDao

    abstract fun reminders(): ReminderDao

    abstract fun lists(): ListDao

    abstract fun history(): HistoryDao

    abstract fun automations(): AutomationDao

    companion object {
        const val NAME = "ozer.db"

        fun create(context: Context): OzerDatabase =
            Room.databaseBuilder(context.applicationContext, OzerDatabase::class.java, NAME).build()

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
}
