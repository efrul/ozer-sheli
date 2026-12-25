package io.github.efrul.ozersheli.actions

import android.content.Context
import android.content.Intent
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.AssistantController
import io.github.efrul.ozersheli.assist.sayText
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.engine.InputSource
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.ui.navigation.AutomationsRoute
import io.github.efrul.ozersheli.ui.navigation.CalendarRoute
import io.github.efrul.ozersheli.ui.navigation.HistoryRoute
import io.github.efrul.ozersheli.ui.navigation.ListRoute
import io.github.efrul.ozersheli.ui.navigation.ListsRoute
import io.github.efrul.ozersheli.ui.navigation.NoteRoute
import io.github.efrul.ozersheli.ui.navigation.NotesRoute
import io.github.efrul.ozersheli.ui.navigation.RemindersRoute
import io.github.efrul.ozersheli.ui.navigation.StopwatchRoute
import io.github.efrul.ozersheli.ui.navigation.ZmanimRoute
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.WidgetIntents.toScreen
import java.time.LocalDateTime

/**
 * Runs [action] from any surface, with the same code everywhere (ADR-0019): the dashboard's tiles, the assistant
 * window's chips and the widgets. A switch and steps run as a plan through the engine (confirmation, undo and history
 * as for a request); a screen opens through [open], which each surface does its own way; words go to [controller].
 */
suspend fun AppGraph.runAction(
    controller: AssistantController,
    action: Action,
    source: InputSource,
    open: suspend (AppScreen) -> Unit,
) {
    when (val does = action.does) {
        is ActionDoes.OpenScreen -> open(does.screen)

        is ActionDoes.Toggle -> {
            // Turning it on is switching it over from off; switching it over reads where it is now.
            val now = does.set?.let { !it } ?: actionStates.read(does.switch).on
            val plan = ActionPlans.toggle(does.switch, now, action.label)
            controller.runPlan(plan, action.label, source, quiet = true, after = actionStates::changed)
        }

        is ActionDoes.RunPlan -> ActionPlans.parse(does.plan)?.let { plan ->
            controller.runPlan(plan, action.label, source, after = actionStates::changed)
        }

        is ActionDoes.Listen -> controller.startListening(does.toolId)

        is ActionDoes.Say -> controller.submitText(does.text, source)

        is ActionDoes.Type -> controller.startTyping(does.prefill)
    }
}

/**
 * "ניסיון" in the action editor (U17): runs [action] without saving it, and returns what the assistant said. A switch
 * and steps run as a plan, words as a request; a screen is not opened from here (it opens when the action is tapped),
 * and gives null.
 */
suspend fun AppGraph.tryAction(action: Action): String? = when (val does = action.does) {
    is ActionDoes.Toggle -> {
        val now = does.set?.let { !it } ?: actionStates.read(does.switch).on
        engine.run(ActionPlans.toggle(does.switch, now, action.label), action.label).sayText()
            .also { actionStates.changed() }
    }

    is ActionDoes.RunPlan -> ActionPlans.parse(does.plan)?.let { engine.run(it, action.label).sayText() }

    is ActionDoes.Say -> engine.handle(Request(does.text, now = LocalDateTime.now(clock))).sayText()

    is ActionDoes.OpenScreen, is ActionDoes.Listen, is ActionDoes.Type -> null
}

/**
 * What the user made and [request]'s words name, run in its place, with its answer: a command ("כשאני אומר לילה טוב…",
 * [SaidCommands][io.github.efrul.ozersheli.automations.SaidCommands]), and then a personal action by its name (U17:
 * "שלום בית"). Null when nothing is called so, or when the action listens or types, which only the window can do. A
 * screen opens over everything.
 */
suspend fun AppGraph.runByName(context: Context, request: Request): Response? {
    saidCommands.run(request)?.let { answer -> return answer.also { actionStates.changed() } }
    val action = personalActions.named(request.text) ?: return null
    return when (val does = action.does) {
        is ActionDoes.Toggle -> {
            val now = does.set?.let { !it } ?: actionStates.read(does.switch).on
            engine.run(ActionPlans.toggle(does.switch, now, action.label), action.label).also { actionStates.changed() }
        }

        is ActionDoes.RunPlan -> ActionPlans.parse(does.plan)?.let { plan ->
            engine.run(plan, action.label).also { actionStates.changed() }
        }

        is ActionDoes.Say -> engine.handle(request.copy(text = does.text, alternatives = emptyList()))

        is ActionDoes.OpenScreen -> {
            context.startActivity(intentOf(context, does.screen))
            Response.Done(context.getString(R.string.action_opened, action.label))
        }

        is ActionDoes.Listen, is ActionDoes.Type -> null
    }
}

/** The dashboard's route for [screen]: the shopping list is found, or made, by its name. */
suspend fun AppGraph.routeOf(context: Context, screen: AppScreen): Any = when (screen) {
    AppScreen.NEW_NOTE -> NoteRoute()
    AppScreen.NEW_REMINDER -> RemindersRoute(create = true)
    AppScreen.SHOPPING_LIST -> ListRoute(shoppingListId(context), focusAdd = true)
    AppScreen.NOTES -> NotesRoute
    AppScreen.REMINDERS -> RemindersRoute()
    AppScreen.LISTS -> ListsRoute()
    AppScreen.AUTOMATIONS -> AutomationsRoute
    AppScreen.HISTORY -> HistoryRoute
    AppScreen.STOPWATCH -> StopwatchRoute(tab = 0)
    AppScreen.TIMERS -> StopwatchRoute(tab = 1)
    AppScreen.ZMANIM -> ZmanimRoute()
    AppScreen.CALENDAR -> CalendarRoute()
}

/** The intent that opens [screen] in the app, from outside it: the assistant window, a widget. */
suspend fun AppGraph.intentOf(context: Context, screen: AppScreen): Intent = when (screen) {
    AppScreen.NEW_NOTE -> WidgetIntents.openNote(context, null)
    AppScreen.NEW_REMINDER -> WidgetIntents.openReminders(context, create = true)
    AppScreen.SHOPPING_LIST -> WidgetIntents.openList(context, shoppingListId(context), focusAdd = true)
    AppScreen.NOTES -> WidgetIntents.openNotes(context)
    AppScreen.REMINDERS -> WidgetIntents.openReminders(context)
    AppScreen.LISTS -> main(context, MainActivity.ACTION_OPEN_LISTS)
    AppScreen.AUTOMATIONS -> main(context, MainActivity.ACTION_OPEN_AUTOMATIONS)
    AppScreen.HISTORY -> main(context, MainActivity.ACTION_OPEN_HISTORY)
    AppScreen.STOPWATCH -> main(context, MainActivity.ACTION_OPEN_STOPWATCH).putExtra(MainActivity.EXTRA_TAB, 0)
    AppScreen.TIMERS -> main(context, MainActivity.ACTION_OPEN_STOPWATCH).putExtra(MainActivity.EXTRA_TAB, 1)
    AppScreen.ZMANIM -> main(context, MainActivity.ACTION_OPEN_ZMANIM)
    AppScreen.CALENDAR -> main(context, MainActivity.ACTION_OPEN_CALENDAR)
}

private suspend fun AppGraph.shoppingListId(context: Context): Long =
    lists.findOrCreate(context.getString(R.string.shopping_list_name)).first.id

private fun main(context: Context, action: String): Intent = Intent(action)
    .setClass(context, MainActivity::class.java)
    .toScreen()
