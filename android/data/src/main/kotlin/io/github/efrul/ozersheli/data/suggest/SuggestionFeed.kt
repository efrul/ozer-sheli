package io.github.efrul.ozersheli.data.suggest

import io.github.efrul.ozersheli.data.model.HistoryEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Clock

/**
 * Suggested actions for the dashboard, the assistant window and the widgets: [history], [pinned] and the device
 * [signals], ranked by [ranker] again on every change and on every tick.
 */
class SuggestionFeed(
    private val history: Flow<List<HistoryEntry>>,
    private val pinned: Flow<List<String>>,
    private val signals: SuggestionSignalsSource,
    private val clock: Clock,
    private val ranker: SuggestionRanker = SuggestionRanker(),
    /** Actions the user asked not to be suggested ("לא להציע"); a pinned one stays. */
    private val hidden: Flow<Set<String>> = flowOf(emptySet()),
) {
    /** The ranked list, best first. Emits again only when what is shown changes (order, explanations, pins). */
    fun observe(ticks: Flow<Unit> = minuteTicks(clock)): Flow<List<RankedSuggestion>> =
        combine(history, pinned, hidden, ticks) { entries, pins, off, _ -> Triple(entries, pins, off) }
            .map { (entries, pins, off) -> rank(entries, pins, off) }
            .distinctUntilChangedBy { list -> list.map { Triple(it.action, it.explanation, it.pinned) } }

    /** The ranked list now. */
    suspend fun current(): List<RankedSuggestion> = rank(history.first(), pinned.first(), hidden.first())

    /**
     * The suggestion [id] as ranked now, or null when it is no longer suggested. Widgets pass only an id, so a tap
     * can run only what the ranker offers, never a request text from outside the app.
     */
    suspend fun find(id: String): RankedSuggestion? = current().firstOrNull { it.id == id }

    private suspend fun rank(
        entries: List<HistoryEntry>,
        pins: List<String>,
        off: Set<String>,
    ): List<RankedSuggestion> {
        val now = clock.instant()
        return ranker.rank(now, clock.zone, entries, pins, signals.read(now)).filter { it.pinned || it.id !in off }
    }

    companion object {
        /** How much history the ranker reads: enough for two months of daily use. */
        const val HISTORY_LIMIT = 1000

        /** Emits now and at the start of every minute of [clock]. */
        fun minuteTicks(clock: Clock): Flow<Unit> = flow {
            while (true) {
                emit(Unit)
                delay(60_000 - clock.millis() % 60_000)
            }
        }
    }
}
