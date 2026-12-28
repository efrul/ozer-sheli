package io.github.efrul.ozersheli.widgets

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.note.asRead
import io.github.efrul.ozersheli.widgets.suggest.forWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Refreshes the widgets after data changes: every change schedules one `updateAll` of the widgets that show it,
 * debounced by [DEBOUNCE_MS] so a burst of edits ("add milk, eggs and bread") redraws once
 * (docs/design/widgets.md). A change of the app's style redraws every widget, for those in the "app style", and a
 * change of the city for zmanim redraws the Hebrew date.
 * Time itself (the date, the next alarm) is handled by the widgets' own receivers and update period; the suggested
 * actions are also ranked again every [SUGGESTIONS_PERIOD_MS] while the app runs, and redrawn when what they show
 * changes (a request was made, an action pinned, the charger plugged in).
 */
class WidgetUpdater(private val context: Context, private val deps: WidgetDependencies) {
    fun start(scope: CoroutineScope): Job = scope.launch {
        launch {
            refreshOn(
                combine(deps.lists.summaries, deps.lists.itemChanges) { summaries, digest ->
                    summaries to digest
                },
            ) {
                // Quick capture's "add to a list" leads to the main list.
                refresh(WidgetKind.LIST, WidgetKind.QUICK_CAPTURE)
            }
        }
        launch { refreshOn(deps.notes.asRead { notes }) { refresh(WidgetKind.NOTE, WidgetKind.NOTES) } }
        // A note chosen for a widget stays in it when it is archived.
        launch { refreshOn(deps.notes.archived) { refresh(WidgetKind.NOTE) } }
        launch { refreshOn(deps.reminders.pending) { refresh(WidgetKind.NEXT_UP) } }
        launch {
            val shown = deps.suggestions.observe(ticks = every(SUGGESTIONS_PERIOD_MS))
                .map { ranked -> ranked.forWidget() }
                .distinctUntilChanged()
            refreshOn(shown) { refresh(WidgetKind.SUGGESTIONS) }
        }
        launch { refreshOn(deps.settings.appearance) { refresh(*WidgetKind.entries.toTypedArray()) } }
        launch {
            refreshOn(deps.settings.zmanim) { refresh(WidgetKind.HEBREW_DATE, WidgetKind.ZMANIM, WidgetKind.MINYANIM) }
        }
        launch { refreshOn(deps.minyanimChanges) { refresh(WidgetKind.MINYANIM) } }
        // A switch turned over from the app, the widget or a request: "הפעולות שלי" says its new state.
        launch { refreshOn(deps.switchStates()) { refresh(WidgetKind.MY_ACTIONS) } }
        launch { refreshOn(deps.actions) { refresh(WidgetKind.MY_ACTIONS) } }
        launch { refreshOn(deps.settings.quickActions) { refresh(WidgetKind.MY_ACTIONS) } }
        // The month's dots: our events, and the reminders (the phone's calendar is read when it is drawn). The next up
        // has our events too.
        launch { refreshOn(deps.calendarChanges) { refresh(WidgetKind.MONTH, WidgetKind.NEXT_UP) } }
        launch { refreshOn(deps.reminders.pending) { refresh(WidgetKind.MONTH) } }
        // Which dates it shows, and whether reminders and the phone's events are among its marks.
        launch { refreshOn(deps.settings.calendar) { refresh(WidgetKind.MONTH) } }
    }

    /** Runs [action] after each change of [source], skipping the value it starts with. */
    @OptIn(FlowPreview::class)
    private suspend fun <T> refreshOn(source: Flow<T>, action: suspend () -> Unit) {
        source.drop(1).debounce(DEBOUNCE_MS).collectLatest { action() }
    }

    private fun every(periodMs: Long): Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(periodMs)
        }
    }

    suspend fun refresh(vararg kinds: WidgetKind) {
        for (kind in kinds) {
            runCatching { kind.widget().updateAll(context) }
                .onFailure { Log.w(TAG, "Updating ${kind.name} failed", it) }
        }
    }

    companion object {
        const val DEBOUNCE_MS = 500L
        const val SUGGESTIONS_PERIOD_MS = 15 * 60_000L
        private const val TAG = "WidgetUpdater"
    }
}
