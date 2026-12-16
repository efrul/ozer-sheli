package io.github.efrul.ozersheli.widgets

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.widgets.list.ListWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Refreshes the widgets after data changes: every change to lists or items schedules one `updateAll`, debounced by
 * [DEBOUNCE_MS] so a burst of edits ("add milk, eggs and bread") redraws once (docs/design/widgets.md).
 */
class WidgetUpdater(private val context: Context, private val lists: ListsRepository) {
    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope): Job = scope.launch {
        combine(lists.summaries, lists.itemChanges) { summaries, digest -> summaries to digest }
            .drop(1)
            .debounce(DEBOUNCE_MS)
            .collectLatest { refreshLists() }
    }

    suspend fun refreshLists() {
        runCatching { ListWidget().updateAll(context) }
            .onFailure { Log.w(TAG, "List widget update failed", it) }
    }

    companion object {
        const val DEBOUNCE_MS = 500L
        private const val TAG = "WidgetUpdater"
    }
}
