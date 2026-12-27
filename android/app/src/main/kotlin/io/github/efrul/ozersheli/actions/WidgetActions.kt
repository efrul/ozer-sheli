package io.github.efrul.ozersheli.actions

import android.content.Context
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.assist.AssistantController
import io.github.efrul.ozersheli.assist.newAssistantController
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.engine.InputSource
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.flow.first

/**
 * The action [id] among those "הפעולות שלי" offers (`WidgetDependencies.actions`), or null when it is no longer there.
 * Only an id ever comes from the widget, so it cannot make the assistant run text of its own.
 */
suspend fun AppGraph.widgetAction(id: String?): Action? {
    val wanted = id ?: return null
    return actions.first().firstOrNull { it.id == wanted }
}

/**
 * Runs the action [id] of "הפעולות שלי" in the assistant window ([runAction]); a screen opens in the app, and then
 * [opened]. Returns false, having done nothing, when [id] is no longer an action.
 */
suspend fun AppGraph.runWidgetAction(
    controller: AssistantController,
    context: Context,
    id: String?,
    opened: () -> Unit = {},
): Boolean {
    val action = widgetAction(id) ?: return false
    runAction(controller, action, InputSource.WIDGET) { screen ->
        context.startActivity(WidgetIntents.openScreen(context, screen))
        opened()
    }
    return true
}

/**
 * Switches the switch of action [id] over from the widget, without a window: through [runAction] with a controller
 * of its own, quiet as on the dashboard, so the engine runs the plan and history records it. Only when the switch's
 * state is known and the app can switch it itself; false otherwise, and the widget opens the assistant instead.
 */
suspend fun AppGraph.runWidgetActionInPlace(id: String): Boolean {
    val action = widgetAction(id) ?: return false
    val switch = (action.does as? ActionDoes.Toggle)?.switch ?: return false
    val state = actionStates.read(switch)
    if (state.on == null || state.opensSettings) return false
    val controller = newAssistantController(context, appScope, withSpeech = false)
    runAction(controller, action, InputSource.WIDGET) { screen ->
        context.startActivity(WidgetIntents.openScreen(context, screen))
    }
    return true
}
