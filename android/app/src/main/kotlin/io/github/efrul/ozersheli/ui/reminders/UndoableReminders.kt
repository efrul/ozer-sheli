package io.github.efrul.ozersheli.ui.reminders

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.reminders.ReminderChanges.Changed
import io.github.efrul.ozersheli.ui.common.LocalMessages
import io.github.efrul.ozersheli.ui.common.Messages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime

/** Marks and deletes reminders at a tap, and says so with "ביטול", which works after the screen was left too. */
internal class UndoableReminders(
    private val graph: AppGraph,
    private val messages: Messages?,
    private val resources: Resources,
) {
    /** Marks [id] done; with [at], only while it is open for that time (epoch ms). */
    fun complete(id: Long, at: Long? = null) = change({ graph.reminderChanges.complete(id, at) }) { changed ->
        val next = changed.now?.takeUnless { it.done }
        if (next == null) {
            resources.getString(R.string.reminder_done_said, changed.before.text)
        } else {
            resources.getString(R.string.reminder_done_next_said, next.text, whenOf(next))
        }
    }

    fun reopen(id: Long) = change({ graph.reminderChanges.reopen(id) }) {
        resources.getString(R.string.reminder_open_said, it.before.text)
    }

    fun delete(id: Long) = change({ graph.reminderChanges.delete(id) }) {
        resources.getString(R.string.reminder_deleted_said, it.before.text)
    }

    private fun change(change: suspend () -> Changed?, said: (Changed) -> String) {
        graph.appScope.launch(Dispatchers.Main) {
            val changed = change() ?: return@launch
            messages?.show(said(changed), resources.getString(R.string.action_undo)) {
                graph.appScope.launch { graph.reminderChanges.takeBack(changed) }
            }
        }
    }

    private fun whenOf(reminder: Reminder): String = HebrewDates.relative(
        LocalDateTime.ofInstant(Instant.ofEpochMilli(reminder.triggerAt), graph.clock.zone),
        LocalDateTime.now(graph.clock),
        resources.getString(R.string.time_tomorrow),
    )
}

@Composable
internal fun rememberUndoableReminders(graph: AppGraph): UndoableReminders {
    val messages = LocalMessages.current
    val resources = LocalResources.current
    return remember(graph, messages, resources) { UndoableReminders(graph, messages, resources) }
}
