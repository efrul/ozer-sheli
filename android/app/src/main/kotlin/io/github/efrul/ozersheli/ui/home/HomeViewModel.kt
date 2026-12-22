package io.github.efrul.ozersheli.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.data.suggest.SuggestionFeed
import io.github.efrul.ozersheli.data.suggest.SuggestionReason
import io.github.efrul.ozersheli.platform.CallKind
import io.github.efrul.ozersheli.platform.CallLogReader
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.platform.ScreenTime
import io.github.efrul.ozersheli.ui.automations.AutomationPieces
import io.github.efrul.ozersheli.ui.automations.AutomationsUiState
import io.github.efrul.ozersheli.ui.automations.automationStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime

class HomeViewModel(private val graph: AppGraph) : ViewModel() {
    /** Null until it was first read ([refreshDevice]): the dashboard waits for it, and has nothing to correct then. */
    private val device = MutableStateFlow<DeviceSnapshot?>(null)
    private val refreshes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Minute ticks, so the greeting and "הבא בתור" stay current. */
    private val clock = flow {
        while (true) {
            emit(LocalDateTime.now(graph.clock))
            delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
        }
    }

    /** Ranked again every minute, on every change, and on resume (the charger or headphones may have changed). */
    private val suggested = graph.suggestions
        .observe(ticks = merge(SuggestionFeed.minuteTicks(graph.clock), refreshes))
        .catch { emit(emptyList()) }

    /** The switches' state for their tiles ("דולק", "כבוי"), read again on the same ticks and after every run. */
    private val switches = graph.actionStates
        .observe(ticks = merge(SuggestionFeed.minuteTicks(graph.clock), refreshes))
        .catch { emit(emptyMap()) }

    /**
     * The user's own actions whose "מתי להציג" holds now (U17), checked by the engine with the tools of automations,
     * again on every tick and on resume; each with why, for the line under its name.
     */
    private val fitting = combine(
        graph.personalActions.actions,
        graph.personalActions.showWhen,
        merge(SuggestionFeed.minuteTicks(graph.clock), refreshes),
    ) { own, shows, _ -> own to shows }
        .map { (own, shows) ->
            own.mapNotNull { action ->
                val show = shows[action.id] ?: return@mapNotNull null
                val plan = ActionPlans.conditions(show) ?: return@mapNotNull null
                if (graph.engine.holds(plan) != true) return@mapNotNull null
                val why = whyNow(show)
                RankedSuggestion(
                    action,
                    FITTING_SCORE,
                    listOf(SuggestionReason(SuggestionReason.Kind.CONDITION, why, 0.0)),
                )
            }
        }
        .catch { emit(emptyList()) }

    /**
     * "מתאים לעכשיו" without what is in "גישה מהירה", and "גישה מהירה" itself (U19). A learned action keeps the name the
     * ranking gives it; one the app no longer has is left out.
     */
    private val suggestedWithState = combine(
        suggested,
        switches,
        graph.settings.quickActions,
        graph.personalActions.actions,
        fitting,
    ) { ranked, states, ids, own, now ->
        val mine = own.associateBy { it.id }
        val quick = ids.mapNotNull { id ->
            mine[id] ?: ranked.firstOrNull { it.id == id }?.action ?: ActionCatalog.find(id)
        }
        // What the user set to show now comes first, then the smart suggestions (docs/design/screens.md §17).
        val first = now.filter { it.id !in ids }
        HomeActionsState(
            first + ranked.filter {
                it.id !in ids && first.none { f -> f.id == it.id }
            },
            states,
            quick,
            own,
        )
    }

    /** Why a personal action is in "מתאים לעכשיו": its "מתי להציג" in a few words. */
    private fun whyNow(show: ShowWhen): String {
        val context = graph.context
        return when (show) {
            is ShowWhen.Hours -> context.getString(R.string.action_when_hours_short, HebrewDates.time(show.to))
            ShowWhen.Headphones -> context.getString(R.string.action_when_headphones_short)
            ShowWhen.Car -> context.getString(R.string.action_when_car_short)
            ShowWhen.Always, is ShowWhen.Other -> context.getString(R.string.action_when_other_short)
        }
    }

    /** The minute, with the city for zmanim and the chip's choice, so the Hebrew line and the chip follow them. */
    private val moment = combine(clock, graph.settings.zmanimCity, graph.settings.homeZmanChip) { now, city, chip ->
        Triple(now, city, chip)
    }

    /**
     * The minute with the calendar's coming events, read again every minute and on resume (access to the calendar may
     * have been given meanwhile). Without access there are none, and "הבא בתור" is as before.
     */
    private val momentAndEvents = combine(moment, merge(flowOf(Unit), refreshes)) { now, _ -> now }.map { now ->
        now to runCatching { graph.calendar.upcoming(now.first, HomeUiState.UPCOMING_LIMIT) }.getOrDefault(emptyList())
    }

    private val words = HebrewDates.DayWords(
        today = graph.context.getString(R.string.time_today),
        tomorrow = graph.context.getString(R.string.time_tomorrow),
        yesterday = graph.context.getString(R.string.time_yesterday),
    )

    /** The list cards: summaries with their open items' texts. */
    private val lists = combine(graph.lists.summaries, graph.lists.openItems) { summaries, items -> summaries to items }

    private val dashboard = combine(
        momentAndEvents,
        graph.reminders.pending,
        lists,
        graph.notes.notes,
        // Read here too when the dashboard is in view but not in front, as beside another app.
        device.onStart { if (device.value == null) refreshDevice() }.filterNotNull(),
    ) { (moment, events), reminders, (lists, listItems), notes, snapshot ->
        val (now, city, chip) = moment
        val day = graph.hebrewDay(now, city)
        HomeUiState.build(
            now = now,
            zone = graph.clock.zone,
            words = words,
            reminders = reminders,
            lists = lists,
            listItems = listItems,
            notes = notes,
            device = snapshot,
            hebrewDate = HebrewDates.hebrewHeader(day),
            zmanChip = ZmanChip.of(chip, day, now, words) {
                // After nightfall the day has no zman left: tomorrow's first, just after midnight.
                runCatching { graph.hebrewDay(now.toLocalDate().plusDays(1).atTime(0, 1), city) }.getOrNull()
            },
            events = events,
        )
    }

    private val onboardingDone = graph.settings.onboardingDone

    private val automationStrings = automationStrings(graph.context)
    private val automationPieces = AutomationPieces(graph.context)

    /** The automations' cards, again every minute too, so "רצה לאחרונה היום" turns into "אתמול". */
    private val automations = combine(clock, graph.automations.automations, graph.settings.automationsPaused) {
            _,
            saved,
            paused,
        ->
        AutomationsUiState.build(
            saved,
            paused,
            Instant.now(graph.clock),
            graph.clock.zone,
            automationStrings,
            automationPieces,
        )
    }

    val state: StateFlow<HomeUiState> = combine(
        dashboard,
        suggestedWithState,
        onboardingDone,
        combine(
            graph.settings.homeLayout,
            graph.settings.homeStats,
            graph.suggestions.observeHidden().catch { emit(emptyList()) },
        ) { layout, stats, hidden -> Triple(layout, stats, hidden) },
        automations,
    ) { home, (ranked, states, quick, own), done, (layout, stats, hidden), auto ->
        home.copy(
            quick = quick,
            personal = own,
            stats = stats,
            hiddenSuggestions = hidden,
            suggested = ranked.take(HomeUiState.SUGGESTED_LIMIT),
            switches = states,
            showWelcome = !done,
            sections = layout.visible,
            automations = auto.cards,
            automationsPaused = auto.paused,
        )
    }
        // Zmanim, switches and ranking are worked out again on every return to the dashboard: not on the thread that draws.
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /** The switch on an automation's card. In the app's scope, so that leaving the dashboard does not cancel it. */
    fun setAutomationEnabled(id: String, enabled: Boolean) {
        graph.appScope.launch { graph.automationManager.setEnabled(id, enabled) }
    }

    /** Battery, storage, next alarm and the assistant role change outside the app: read them on resume. */
    fun refreshDevice() {
        refreshes.tryEmit(Unit)
        viewModelScope.launch(Dispatchers.IO) {
            val info = graph.deviceInfo
            val alarm = runCatching { info.nextAlarm() }.getOrNull()?.let {
                LocalDateTime.ofInstant(Instant.ofEpochMilli(it), graph.clock.zone)
            }
            val now = DeviceSnapshot(
                battery = runCatching { info.battery() }.getOrNull(),
                storageUsedPercent = runCatching { info.storage().usedPercent }.getOrNull(),
                nextAlarm = alarm?.let { HebrewDates.time(it.toLocalTime()) },
                nextAlarmAt = alarm,
                isDefaultAssistant = graph.capabilities.isDefaultAssistant(),
            )
            // Calls and screen time take longer: what was last read of them stays until then.
            device.update {
                now.copy(missedCallsToday = it?.missedCallsToday, screenMinutesToday = it?.screenMinutesToday)
            }
            val missed = runCatching { missedCallsToday() }.getOrNull()
            val screen = runCatching { ScreenTime(graph.context) { graph.clock.zone }.minutesToday() }.getOrNull()
            device.update { it?.copy(missedCallsToday = missed, screenMinutesToday = screen) }
        }
    }

    /** Calls missed today, for "נתונים"; null without access to the call log. */
    private suspend fun missedCallsToday(): Int? {
        val calls = CallLogReader(graph.context) { graph.clock.zone }
        if (!calls.canRead()) return null
        val today = LocalDateTime.now(graph.clock).toLocalDate()
        return calls.recent(MISSED_LOOKBACK).count { it.kind == CallKind.MISSED && it.at.toLocalDate() == today }
    }

    /** Chooses the tiles of "נתונים" (U20). */
    fun setStats(stats: List<HomeStat>) {
        viewModelScope.launch { graph.settings.setHomeStats(stats) }
    }

    /** "אחר כך" on the welcome card: the onboarding stays a tap away in settings. */
    fun dismissWelcome() {
        viewModelScope.launch { graph.settings.setOnboardingDone(true) }
    }

    /** "לא להציע", from "למה זה מוצע?" on a tile of "מתאים לעכשיו". */
    fun hide(suggestion: RankedSuggestion) {
        viewModelScope.launch { graph.settings.hideSuggestion(suggestion.id) }
    }

    /** "להחזיר" in "הצעות מוסתרות": [id] is suggested again. */
    fun unhide(id: String) {
        viewModelScope.launch { graph.settings.showSuggestion(id) }
    }

    /** "עריכה" of "גישה מהירה" chose these actions, in order. */
    fun setQuick(ids: List<String>) {
        viewModelScope.launch { graph.settings.setQuickActions(ids) }
    }

    fun completeReminder(id: Long) {
        viewModelScope.launch {
            val updated = graph.reminders.complete(id) ?: return@launch
            if (updated.done) graph.reminderScheduler.cancel(id) else graph.reminderScheduler.schedule(updated)
        }
    }

    private companion object {
        const val MINUTE_MS = 60_000L

        /** How many calls are read to count today's missed ones. */
        const val MISSED_LOOKBACK = 50

        /** A personal action that fits now is first, whatever the smart suggestions score. */
        const val FITTING_SCORE = 100.0
    }
}

/** What the dashboard's actions need, read together: "מתאים לעכשיו", the switches, "גישה מהירה" and the user's own. */
private data class HomeActionsState(
    val now: List<RankedSuggestion>,
    val switches: Map<Switch, SwitchState>,
    val quick: List<Action>,
    val personal: List<Action>,
)
