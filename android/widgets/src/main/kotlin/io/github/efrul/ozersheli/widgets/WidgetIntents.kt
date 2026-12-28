package io.github.efrul.ozersheli.widgets

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.data.model.FormerLists
import java.time.LocalDate

/**
 * The contract between surfaces (widgets, tile, shortcuts) and the app's activities. Intents carry an action and
 * the app's package, and are made explicit before they go into a PendingIntent.
 */
object WidgetIntents {
    /** Opens the assistant overlay (`AssistActivity`). */
    const val ACTION_OPEN_ASSISTANT = "io.github.efrul.ozersheli.action.OPEN_ASSISTANT"

    /** Opens a list in the app (`MainActivity`). */
    const val ACTION_OPEN_LIST = "io.github.efrul.ozersheli.action.OPEN_LIST"

    /** Opens a note in the app, or a new note when there is no [EXTRA_NOTE_ID] (`MainActivity`). */
    const val ACTION_OPEN_NOTE = "io.github.efrul.ozersheli.action.OPEN_NOTE"

    /** Opens the notes screen (`MainActivity`). */
    const val ACTION_OPEN_NOTES = "io.github.efrul.ozersheli.action.OPEN_NOTES"
    const val ACTION_OPEN_MINYANIM = "io.github.efrul.ozersheli.action.OPEN_MINYANIM"

    /**
     * Opens the calendar on [EXTRA_DATE] (`MainActivity`); with [EXTRA_CREATE], a new event on that day. From the month
     * widget (U34).
     */
    const val ACTION_OPEN_CALENDAR = "io.github.efrul.ozersheli.action.OPEN_CALENDAR"

    /** Opens the reminders screen; with [EXTRA_CREATE], its new-reminder sheet (`MainActivity`). */
    const val ACTION_OPEN_REMINDERS = "io.github.efrul.ozersheli.action.OPEN_REMINDERS"

    const val ACTION_OPEN_LISTS = "io.github.efrul.ozersheli.action.OPEN_LISTS"

    /** History, for an action that opens it (ADR-0019). */
    const val ACTION_OPEN_HISTORY = "io.github.efrul.ozersheli.action.OPEN_HISTORY"

    /** The automations screen, or one automation (`MainActivity.EXTRA_AUTOMATION_ID`). */
    const val ACTION_OPEN_AUTOMATIONS = "io.github.efrul.ozersheli.action.OPEN_AUTOMATIONS"

    /** The stopwatch screen, on its tab of the stopwatch (or `MainActivity.EXTRA_TAB`), and on the one of the timers. */
    const val ACTION_OPEN_STOPWATCH = "io.github.efrul.ozersheli.action.OPEN_STOPWATCH"
    const val ACTION_OPEN_TIMERS = "io.github.efrul.ozersheli.action.OPEN_TIMERS"

    /** The zmanim screen (U23), with a day in [EXTRA_DATE]. */
    const val ACTION_OPEN_ZMANIM = "io.github.efrul.ozersheli.action.OPEN_ZMANIM"

    const val EXTRA_MODE = "io.github.efrul.ozersheli.extra.MODE"
    const val EXTRA_SOURCE = "io.github.efrul.ozersheli.extra.SOURCE"

    /**
     * With [ACTION_OPEN_LIST], in an icon or a widget from before the lists were notes: the id that the list had then
     * ([FormerLists]). Now a list is opened by [EXTRA_NOTE_ID].
     */
    const val EXTRA_LIST_ID = "io.github.efrul.ozersheli.extra.LIST_ID"

    /** In place of an id in [EXTRA_LIST_ID]: the shopping list, which the app finds by its name, or makes. */
    const val SHOPPING_LIST = -2L
    const val EXTRA_FOCUS_ADD = "io.github.efrul.ozersheli.extra.FOCUS_ADD"
    const val EXTRA_NOTE_ID = "io.github.efrul.ozersheli.extra.NOTE_ID"
    const val EXTRA_CREATE = "io.github.efrul.ozersheli.extra.CREATE"
    const val EXTRA_EVENT_ID = "io.github.efrul.ozersheli.extra.EVENT_ID"
    const val EXTRA_REMINDER_ID = "io.github.efrul.ozersheli.extra.REMINDER_ID"

    /** With [ACTION_OPEN_NOTE] or [ACTION_OPEN_LIST]: it listens at once, and what is said goes into it. */
    const val EXTRA_DICTATE = "io.github.efrul.ozersheli.extra.DICTATE"

    /** A day, ISO (2026-12-16): the day of the calendar to open ([ACTION_OPEN_CALENDAR]). */
    const val EXTRA_DATE = "io.github.efrul.ozersheli.extra.DATE"

    /** The id of a suggested action to run ([MODE_RUN]); never request text, which only the app's ranking holds. */
    const val EXTRA_SUGGESTION_ID = "io.github.efrul.ozersheli.extra.SUGGESTION_ID"

    /** The id of an action of the app's catalog, or of the user's, to run ([MODE_ACTION]); never request text. */
    const val EXTRA_ACTION_ID = "io.github.efrul.ozersheli.extra.ACTION_ID"

    /** In every intent that opens a screen of the app ([toScreen]). */
    const val EXTRA_ASKED = "io.github.efrul.ozersheli.extra.ASKED"

    /** The assistant's usual opening (it listens if the settings say so). */
    const val MODE_OPEN = "open"

    /** Start listening right away. */
    const val MODE_LISTEN = "listen"

    /** Open with the keyboard. */
    const val MODE_TYPE = "type"

    /** Open with the quick-create choices (note, reminder, list item). */
    const val MODE_CREATE = "create"

    /** Run the suggested action [EXTRA_SUGGESTION_ID], if the ranking still offers it. */
    const val MODE_RUN = "run"

    /** Run the action [EXTRA_ACTION_ID] ("הפעולות שלי"), if it is still there. */
    const val MODE_ACTION = "action"

    const val SOURCE_WIDGET = "widget"
    const val SOURCE_TILE = "tile"
    const val SOURCE_SHORTCUT = "shortcut"

    /**
     * This intent for a screen of the app (`MainActivity`), over what the app shows. It is never without an extra: when one
     * without any comes again, Android shows the app as it was left until it has drawn the screen that is asked for, and
     * the dashboard was seen on the way to the notes.
     */
    fun Intent.toScreen(): Intent = putExtra(EXTRA_ASKED, true)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    fun openAssistant(context: Context, mode: String, source: String = SOURCE_WIDGET): Intent =
        Intent(ACTION_OPEN_ASSISTANT)
            .setPackage(context.packageName)
            .putExtra(EXTRA_MODE, mode)
            .putExtra(EXTRA_SOURCE, source)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .explicit(context)

    /**
     * Opens the assistant to run the suggested action [id]. The app looks the id up in its ranking, so this intent
     * cannot make the assistant run text of its own.
     */
    fun runSuggestion(context: Context, id: String): Intent = Intent(ACTION_OPEN_ASSISTANT)
        .setPackage(context.packageName)
        .putExtra(EXTRA_MODE, MODE_RUN)
        .putExtra(EXTRA_SUGGESTION_ID, id)
        .putExtra(EXTRA_SOURCE, SOURCE_WIDGET)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .explicit(context)

    /**
     * Opens the assistant to run action [id] of "הפעולות שלי" (ADR-0019). The app looks the id up among its actions, so
     * this intent cannot make the assistant run text of its own. A personal action's tile and its shortcut on the home
     * screen open it too, with their [source]. An action that opens a screen does not go through it.
     */
    fun runAction(context: Context, id: String, source: String = SOURCE_WIDGET): Intent = Intent(ACTION_OPEN_ASSISTANT)
        .setPackage(context.packageName)
        .putExtra(EXTRA_MODE, MODE_ACTION)
        .putExtra(EXTRA_ACTION_ID, id)
        .putExtra(EXTRA_SOURCE, source)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .explicit(context)

    /**
     * Runs [action] from outside the app: a screen opens at once ([openScreen]), and anything else in the assistant, by
     * its id. On the way to a screen the assistant's window was seen for a moment (the trial of 2026-12-27).
     */
    fun runAction(context: Context, action: Action, source: String = SOURCE_WIDGET): Intent =
        when (val does = action.does) {
            is ActionDoes.OpenScreen -> openScreen(context, does.screen)
            else -> runAction(context, action.id, source)
        }

    /** Opens [screen] of the app. */
    fun openScreen(context: Context, screen: AppScreen): Intent {
        fun screen(action: String) = Intent(action).setPackage(context.packageName).toScreen().explicit(context)
        return when (screen) {
            AppScreen.NEW_NOTE -> openNote(context, noteId = null)
            AppScreen.NEW_REMINDER -> openReminders(context, create = true)
            AppScreen.SHOPPING_LIST -> openList(context, SHOPPING_LIST, focusAdd = true)
            AppScreen.NOTES -> openNotes(context)
            AppScreen.REMINDERS -> openReminders(context)
            AppScreen.LISTS -> screen(ACTION_OPEN_LISTS)
            AppScreen.AUTOMATIONS -> screen(ACTION_OPEN_AUTOMATIONS)
            AppScreen.HISTORY -> screen(ACTION_OPEN_HISTORY)
            AppScreen.STOPWATCH -> screen(ACTION_OPEN_STOPWATCH)
            AppScreen.TIMERS -> screen(ACTION_OPEN_TIMERS)
            AppScreen.ZMANIM -> screen(ACTION_OPEN_ZMANIM)
            AppScreen.CALENDAR -> screen(ACTION_OPEN_CALENDAR)
        }
    }

    /** The note of the list that an [openList] intent opens, also one from before the lists were notes; 0 for none. */
    fun listOf(intent: Intent): Long = intent.getLongExtra(EXTRA_NOTE_ID, 0L).takeIf { it > 0 }
        ?: intent.getLongExtra(EXTRA_LIST_ID, 0L).let { if (it > 0) FormerLists.noteId(it) else it.coerceAtMost(0L) }

    /** Opens a list, ready to add to it by the keyboard ([focusAdd]) or by voice ([dictate]). */
    fun openList(context: Context, listId: Long?, focusAdd: Boolean = false, dictate: Boolean = false): Intent =
        Intent(ACTION_OPEN_LIST)
            .setPackage(context.packageName)
            .apply {
                when (listId) {
                    null -> Unit
                    SHOPPING_LIST -> putExtra(EXTRA_LIST_ID, SHOPPING_LIST)
                    else -> putExtra(EXTRA_NOTE_ID, listId)
                }
            }
            .putExtra(EXTRA_FOCUS_ADD, focusAdd)
            .apply { if (dictate) putExtra(EXTRA_DICTATE, true) }
            .toScreen()
            .explicit(context)

    /** Opens a note, or a new note when [noteId] is null; with [dictate] it listens for what to write in it. */
    fun openNote(context: Context, noteId: Long?, dictate: Boolean = false): Intent = Intent(ACTION_OPEN_NOTE)
        .setPackage(context.packageName)
        .apply { if (noteId != null) putExtra(EXTRA_NOTE_ID, noteId) }
        .apply { if (dictate) putExtra(EXTRA_DICTATE, true) }
        .toScreen()
        .explicit(context)

    /** Opens the calendar on [date]; with [create], a new event on that day. */
    fun openCalendar(context: Context, date: LocalDate, create: Boolean = false): Intent = Intent(ACTION_OPEN_CALENDAR)
        .setPackage(context.packageName)
        .putExtra(EXTRA_DATE, date.toString())
        .putExtra(EXTRA_CREATE, create)
        .toScreen()
        .explicit(context)

    /** The day of an [openCalendar] intent, or null when it has none, or one that is not a date. */
    fun dateOf(intent: Intent?): LocalDate? =
        intent?.getStringExtra(EXTRA_DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Opens the prayers of the user's synagogues. */
    fun openMinyanim(context: Context): Intent = Intent(ACTION_OPEN_MINYANIM)
        .setPackage(context.packageName)
        .toScreen()
        .explicit(context)

    fun openNotes(context: Context): Intent = Intent(ACTION_OPEN_NOTES)
        .setPackage(context.packageName)
        .toScreen()
        .explicit(context)

    /** Opens the reminders screen; [create] opens its new-reminder sheet, and [id] that reminder in its editor. */
    fun openReminders(context: Context, create: Boolean = false, id: Long = 0): Intent = Intent(ACTION_OPEN_REMINDERS)
        .setPackage(context.packageName)
        .putExtra(EXTRA_CREATE, create)
        .putExtra(EXTRA_REMINDER_ID, id)
        .toScreen()
        .explicit(context)

    /**
     * Event [id] in the calendar app, at its occurrence from [begin] to [end] (epoch milliseconds); the calendar at that
     * time when no app shows events, and the app when no app shows the calendar either.
     */
    fun openCalendarEvent(context: Context, id: Long, begin: Long, end: Long): Intent {
        val event = Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (event.resolveActivity(context.packageManager) != null) return event
        val time = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").let { ContentUris.appendId(it, begin) }
        val calendar = Intent(Intent.ACTION_VIEW, time.build()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (calendar.resolveActivity(context.packageManager) != null) calendar else openApp(context)
    }

    /** The app's dashboard, as the launcher opens it. */
    fun openApp(context: Context): Intent {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(Intent.ACTION_MAIN).setPackage(context.packageName)
        return launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * Sets the component that handles [intent] in our package. Glance adds a unique data URI to every intent, which
     * would no longer match an intent filter, so the intent must name its activity.
     */
    private fun Intent.explicit(context: Context): Intent {
        val info = context.packageManager.resolveActivity(this, 0)?.activityInfo ?: return this
        return setClassName(info.packageName, info.name)
    }
}
