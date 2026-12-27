package io.github.efrul.ozersheli.widgets

import android.content.Context
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.data.prefs.ZmanimSettings
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.data.suggest.SuggestionFeed
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDayInfo
import io.github.efrul.ozersheli.widgets.zmanim.WidgetZman
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * What the widgets need from the app. The app's dependency graph implements it, and the `Application` implements
 * [WidgetDependenciesProvider], so this module never depends on `:android:app`.
 */
interface WidgetDependencies {
    val lists: ListsRepository

    /** The app's settings; widgets in the "app style" read the appearance from here. */
    val settings: SettingsRepository

    val notes: NotesRepository

    val reminders: RemindersRepository

    /** The suggested actions, ranked as on the dashboard and in the assistant window. */
    val suggestions: SuggestionFeed

    /** "Now" for the widgets: the app's clock, so tests can fix it. */
    val clock: Clock

    /**
     * The day of [now] as the Hebrew date widget shows it, with the candle lighting and zmanim still ahead, at the place
     * chosen in settings ([zmanim], `SettingsRepository.zmanim`).
     */
    fun hebrewDay(now: LocalDateTime, zmanim: ZmanimSettings): HebrewDayInfo

    /** The next alarm of the clock app, or null when none is set (AlarmManager, no permission needed). */
    fun nextAlarm(): Instant?

    /**
     * Marks a reminder done from a widget, as the reminders screen does: a repeating reminder moves to its next time
     * and is armed again, any other one is disarmed, and its notification is cleared. Nothing changes when it is not at
     * [at] any more, the time that the widget showed: that time was marked already.
     */
    suspend fun completeReminder(id: Long, at: Instant)

    /**
     * The calendar's events with a time that start after [now], today and tomorrow, the soonest first: "הבא בתור"
     * shows them with the reminders. None without access to the calendar.
     */
    suspend fun upcomingEvents(now: LocalDateTime): List<WidgetEvent> = emptyList()

    /**
     * The actions "הפעולות שלי" can show and its configuration offers (ADR-0019): the app's, and the app adds the
     * user's own (U17, ids that start with "my:").
     */
    val actions: Flow<List<Action>> get() = flowOf(ActionCatalog.all)

    /** The state of every switch (`ActionStates`), read now and again when one may have changed. */
    fun switchStates(): Flow<Map<Switch, SwitchState>> = flowOf(emptyMap())

    /**
     * Runs action [id] from a widget without opening a window, through `runAction`: only a switch whose state is known
     * and that the app can turn over itself. False, having done nothing, for any other action: the assistant runs it.
     */
    suspend fun runInPlace(id: String): Boolean = false

    /**
     * All the zmanim of [date] at the place chosen in settings ([zmanim]), in order and in the phone's time zone, each at
     * its last time (`DayZmanim.day`, as the zmanim screen lists them); none when they cannot be known there.
     */
    fun dayZmanim(date: LocalDate, zmanim: ZmanimSettings): List<WidgetZman> = emptyList()

    /** The name of every zman that [dayZmanim] can have, by its id, in the day's order: "זמני היום" lets choose of them. */
    val zmanimNames: Map<String, String> get() = emptyMap()

    /** The name of the place chosen for [zmanim], as the widgets write it ("ירושלים"), or null. */
    fun zmanimPlaceName(zmanim: ZmanimSettings): String? = null

    /**
     * The prayers of the user's synagogues that are after [now], on the first day that has any (ADR-0024), by the zmanim
     * of the place chosen in settings ([zmanim]); null when there are none.
     */
    suspend fun comingMinyanim(now: LocalDateTime, zmanim: ZmanimSettings): WidgetMinyanim? = null

    /** Changes to the synagogues and their prayers; the widget of them is drawn again after each. */
    val minyanimChanges: Flow<Any> get() = flowOf(Unit)

    /**
     * The month that is [offset] months from the one of [today] as the calendar shows it (U21): in the kind of month last
     * chosen there, with the dates that it shows and the marks of each day; null when it cannot be made.
     */
    suspend fun month(today: LocalDate, offset: Int = 0): WidgetMonth? = null

    /** Changes to our own events, which the month and "הבא בתור" show; both are drawn again after each. */
    val calendarChanges: Flow<Any> get() = flowOf(Unit)
}

/** The prayers still to come on one [day] ("היום", "מחר"), the soonest first, each with where it is. */
data class WidgetMinyanim(val day: String, val prayers: List<WidgetZman>)

/**
 * A month for the month widget (U34): its [title] in the calendar it follows and [subtitle] in the other, null when the
 * calendar shows one kind of dates, its [first] day, and its weeks, Sunday first.
 */
data class WidgetMonth(
    val title: String,
    val subtitle: String?,
    val first: LocalDate,
    val weeks: List<List<WidgetDay>>,
)

/**
 * A day of [WidgetMonth]: [main] is its date in the calendar the month follows, [other] in the other one, or null when
 * that one is not shown; [inMonth] is false for the days of the months around it. [marks] are its bars, as on the
 * calendar, and [description] says all of it.
 */
data class WidgetDay(
    val date: LocalDate,
    val main: String,
    val other: String?,
    val inMonth: Boolean,
    val holiday: Boolean = false,
    val marks: List<WidgetMark> = emptyList(),
    val description: String = main,
)

/** What a bar under a day stands for: one of our events, the phone's calendar, or a reminder. */
enum class WidgetMark { EVENT, DEVICE, REMINDER }

/**
 * A calendar event for a widget: its [title] (maybe blank), and when this occurrence [begin]s and [end]s. One of the
 * assistant's [own] calendar opens there, and the rest in the phone's calendar app.
 */
data class WidgetEvent(val id: Long, val title: String, val begin: Instant, val end: Instant, val own: Boolean = false)

interface WidgetDependenciesProvider {
    val widgetDependencies: WidgetDependencies
}

internal fun Context.widgetDependencies(): WidgetDependencies =
    (applicationContext as WidgetDependenciesProvider).widgetDependencies
