package io.github.efrul.ozersheli.ui.backup

import io.github.efrul.ozersheli.data.backup.Backup
import io.github.efrul.ozersheli.data.backup.Backups
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

/**
 * [Backups] in the app: what was here before a restore is kept in [before], and can come back, until the next restore
 * (docs/platform/backup.md). [onRestored] sets the alarms of what came. It gets the ids of the [reminders] that were
 * open here, whose alarms are still set, and until when those that came rang elsewhere: null for a file, whose
 * reminders rang on the phone it was made on, whenever they came due.
 */
class AppBackups(
    private val backups: Backups,
    private val before: File,
    private val reminders: suspend () -> List<Long>,
    private val onRestored: suspend (replaced: List<Long>, rangUntil: Instant?) -> Unit,
) {
    private val lock = Mutex()
    private val undoable = MutableStateFlow(before.exists())

    /** Whether there is a restore to take back. */
    val canUndo: StateFlow<Boolean> = undoable.asStateFlow()

    suspend fun make(): Backup = withContext(Dispatchers.IO) { backups.make() }

    /** Puts [backup] in place of what is here. Nothing changes when this throws. */
    suspend fun restore(backup: Backup) = withContext(Dispatchers.IO) {
        lock.withLock {
            // To a file of its own first: a copy that was cut in the middle is worse than the one of the last restore.
            val written = File(before.path + ".new")
            written.writeText(backups.make().text())
            val replaced = reminders()
            backups.restore(backup)
            check(written.renameTo(before)) { "the previous data was not kept" }
            undoable.value = true
            onRestored(replaced, null)
        }
    }

    /** What was here before the last restore is back. */
    suspend fun undo() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!before.exists()) return@withLock
            val read = Backup.read(before.readText())
            check(read is Backup.Read.Ok) { "the previous data can't be read" }
            val replaced = reminders()
            backups.restore(read.backup)
            before.delete()
            undoable.value = false
            // What came due since it was put aside rang nowhere.
            onRestored(replaced, read.backup.madeAt)
        }
    }
}
