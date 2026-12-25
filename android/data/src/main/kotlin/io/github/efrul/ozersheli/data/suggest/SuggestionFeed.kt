package io.github.efrul.ozersheli.data.suggest

import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.model.HistoryEntry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

/**
 * Suggested actions for the dashboard, the assistant window and the widgets: [history], [pinned] and the device
 * [signals], ranked by [ranker] again on every change and on every tick, without what has nothing to do on this phone
 * ([fit]). An action with a condition of the user's ([rules]) is suggested while that holds ([checks]), right after the
 * pinned ones, and not by the ranking.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SuggestionFeed(
    private val history: Flow<List<HistoryEntry>>,
    private val pinned: Flow<List<String>>,
    private val signals: SuggestionSignalsSource,
    private val clock: Clock,
    private val ranker: SuggestionRanker = SuggestionRanker(),
    /** Actions the user asked not to be suggested ("לא להציע"); a pinned one stays. */
    private val hidden: Flow<Set<String>> = flowOf(emptySet()),
    /** The user's own actions (U17): ranked only once pinned, that is, put in "גישה מהירה". */
    private val personal: Flow<List<Action>> = flowOf(emptyList()),
    private val fit: SuggestionFit = SuggestionFit.Always,
    /** "מתי להציע", by the action's id: of the app's actions, and "מתי להציג" of the user's own. */
    private val rules: Flow<Map<String, ShowWhen>> = flowOf(emptyMap()),
    private val checks: SuggestionRules = SuggestionRules.None,
) {
    /** What each condition was found to be the last time, and why it holds, to say at once until it is checked again. */
    private val checked = ConcurrentHashMap<ShowWhen, Held>()

    /**
     * The ranked list, best first. Emits again only when what is shown changes (order, explanations, pins). What takes a
     * while to be known to fit is in it until it is known not to, and a condition is what it was until it is checked.
     */
    fun observe(ticks: Flow<Unit> = minuteTicks(clock)): Flow<List<RankedSuggestion>> =
        combine(history, pinned, hidden, combine(personal, rules, ::Pair), ticks) { entries, pins, off, (own, on), _ ->
            Inputs(entries, pins, off, own, on)
        }
            .transformLatest { inputs ->
                val ranked = rank(inputs).map { one -> one to known(one) }
                val shown = ranked.filter { (_, fits) -> fits != false }.map { (one, _) -> one }
                emit(withDue(shown, inputs))
                val conditions = inputs.rules.filterKeys { it !in inputs.hidden }.values.toSet()
                conditions.forEach { check(it) }
                if (conditions.isNotEmpty()) emit(withDue(shown, inputs))
                val fitting = if (ranked.any { (_, fits) -> fits == null }) {
                    ranked.filter { (one, fits) -> fits ?: fit.fits(one.action) }.map { (one, _) -> one }
                } else {
                    shown
                }
                if (fitting.size != shown.size) emit(withDue(fitting, inputs))
            }
            .distinctUntilChangedBy { list -> list.map { Triple(it.action, it.explanation, it.pinned) } }

    /**
     * Everything that can be suggested here, for the screen that sets when: what the ranking knows and this phone has
     * something to do with, best first, then what only a condition or "לא להציע" is known of, newest first. An id this
     * version cannot name is left out.
     */
    fun observeChoices(): Flow<List<SuggestionChoice>> =
        combine(history, pinned, hidden, combine(personal, rules, ::Pair)) { entries, pins, off, (own, on) ->
            Inputs(entries, pins, off, own, on)
        }.map { inputs ->
            val now = clock.instant()
            val ranked = ranker.rank(now, clock.zone, inputs.history, signals = signals.read(now))
                .filter { it.id in inputs.hidden || it.id in inputs.rules || fit.fits(it.action) }
            val known = ranked.map { it.id }.toSet()
            val others = (inputs.rules.keys - inputs.hidden + inputs.hidden).filter { it !in known }.asReversed()
            fun choice(action: Action, hint: String, byHabits: Boolean) = SuggestionChoice(
                action = action,
                timing = timing(action.id, inputs),
                hint = hint,
                byHabits = byHabits,
                pinned = action.id in inputs.pins,
            )
            ranked.map { choice(it.action, it.hint, byHabits = true) } +
                others.mapNotNull { id ->
                    val action = action(id, inputs) ?: ActionCatalog.candles("").takeIf { id == ActionCatalog.CANDLES }
                    action?.let { choice(it, hint = "", byHabits = ranker.ranks(id)) }
                }
        }.distinctUntilChanged()

    private fun timing(id: String, inputs: Inputs): SuggestionTiming = when {
        id in inputs.hidden -> SuggestionTiming.Never
        else -> inputs.rules[id]?.let(SuggestionTiming::Condition) ?: SuggestionTiming.Habits
    }

    /** The ranked list now, without waiting to know what fits, or to check a condition again. */
    suspend fun current(): List<RankedSuggestion> = inputs().let { inputs ->
        withDue(rank(inputs).filter { known(it) != false }, inputs)
    }

    /**
     * The suggestion [id] as ranked now, or null when it is no longer suggested. Widgets pass only an id, so a tap
     * can run only what the ranker offers, never a request text from outside the app. An action with a condition is
     * found even when that has just ended: it was suggested when it was tapped.
     */
    suspend fun find(id: String): RankedSuggestion? {
        val inputs = inputs()
        return rank(inputs).firstOrNull { it.id == id }
            ?: action(id, inputs)?.takeIf { id in inputs.rules }?.let { RankedSuggestion(it, 0.0, emptyList()) }
    }

    private suspend fun inputs() =
        Inputs(history.first(), pinned.first(), hidden.first(), personal.first(), rules.first())

    /** Checks [show] now and remembers it. One that cannot be checked does not hold. */
    private suspend fun check(show: ShowWhen) {
        val holds = checks.holds(show) == true
        checked[show] = Held(holds, if (holds) checks.why(show) else "")
    }

    /**
     * [ranked], with the actions whose condition holds right after the pinned ones, in the order they were set. One that
     * is pinned and that the ranking knows is there already.
     */
    private fun withDue(ranked: List<RankedSuggestion>, inputs: Inputs): List<RankedSuggestion> {
        val there = ranked.map { it.id }.toSet()
        val due = inputs.rules.mapNotNull { (id, show) ->
            val held = checked[show]?.takeIf { it.holds && id !in inputs.hidden && id !in there }
            val action = held?.let { action(id, inputs) } ?: return@mapNotNull null
            val reason = SuggestionReason(SuggestionReason.Kind.CONDITION, held.why, 0.0)
            RankedSuggestion(action, score = 0.0, reasons = listOf(reason))
        }
        val (pins, others) = ranked.partition { it.pinned }
        return if (due.isEmpty()) ranked else pins + due + others
    }

    /** The action [id] that a condition was set for: one of the app, of the user's own, or learned from history. */
    private fun action(id: String, inputs: Inputs): Action? =
        inputs.personal.firstOrNull { it.id == id } ?: ranker.actionOf(id)

    /** What the user pinned stays, whatever is on the phone. */
    private suspend fun known(suggestion: RankedSuggestion): Boolean? =
        if (suggestion.pinned) true else fit.known(suggestion.action)

    /** Without what the user hid, and what has a condition of its own ([withDue]). */
    private suspend fun rank(inputs: Inputs): List<RankedSuggestion> {
        val now = clock.instant()
        return ranker.rank(now, clock.zone, inputs.history, inputs.pins, signals.read(now), inputs.personal)
            .filter { it.pinned || (it.id !in inputs.hidden && it.id !in inputs.rules) }
    }

    private class Inputs(
        val history: List<HistoryEntry>,
        val pins: List<String>,
        val hidden: Set<String>,
        val personal: List<Action>,
        val rules: Map<String, ShowWhen>,
    )

    /** What a condition was found to be. */
    private class Held(val holds: Boolean, val why: String)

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
