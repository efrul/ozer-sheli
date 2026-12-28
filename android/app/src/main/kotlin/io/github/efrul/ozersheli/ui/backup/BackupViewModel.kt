package io.github.efrul.ozersheli.ui.backup

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.backup.Backup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Writes a backup to a file and reads one (docs/platform/backup.md). It goes on when the screen is left: a restore must
 * not stop in the middle. Each says how it ended, as a string of the app.
 */
internal class BackupViewModel(private val graph: AppGraph) : ViewModel() {
    private val read = MutableStateFlow<Backup?>(null)

    /** A backup that was opened, until it is restored or not. */
    val asking: StateFlow<Backup?> = read.asStateFlow()

    fun save(files: ContentResolver, file: Uri, say: (Int) -> Unit) = run(say, R.string.backup_not_saved) {
        val text = graph.backups.make().text()
        withContext(Dispatchers.IO) {
            // "t" cuts a longer file that was there.
            checkNotNull(files.openOutputStream(file, "wt")).use { it.write(text.toByteArray()) }
        }
        R.string.backup_saved
    }

    fun open(files: ContentResolver, file: Uri, say: (Int) -> Unit) = run(say, R.string.backup_not_read) {
        val text = withContext(Dispatchers.IO) {
            checkNotNull(files.openInputStream(file)).use { Backup.textOf(it) }
        } ?: return@run R.string.backup_other_file
        when (val found = withContext(Dispatchers.Default) { Backup.read(text) }) {
            is Backup.Read.Ok -> null.also { read.value = found.backup }
            Backup.Read.NotABackup -> R.string.backup_other_file
            Backup.Read.Newer -> R.string.backup_newer
        }
    }

    fun dismiss() {
        read.value = null
    }

    fun restore(backup: Backup, say: (Int) -> Unit) {
        dismiss()
        run(say, R.string.backup_not_restored) {
            graph.backups.restore(backup)
            R.string.backup_restored
        }
    }

    fun undo(say: (Int) -> Unit) = run(say, R.string.backup_not_restored) {
        graph.backups.undo()
        R.string.backup_undone
    }

    private fun run(say: (Int) -> Unit, @StringRes failed: Int, work: suspend () -> Int?) {
        graph.appScope.launch(Dispatchers.Main) {
            val said = try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Backup", "It did not work", e)
                failed
            }
            said?.let(say)
        }
    }
}
