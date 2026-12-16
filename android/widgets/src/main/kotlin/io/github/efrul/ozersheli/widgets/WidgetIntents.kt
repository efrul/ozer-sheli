package io.github.efrul.ozersheli.widgets

import android.content.Context
import android.content.Intent

/**
 * The contract between surfaces (widgets, tile, shortcuts) and the app's activities. Intents carry an action and
 * the app's package, and are made explicit before they go into a PendingIntent.
 */
object WidgetIntents {
    /** Opens the assistant overlay (`AssistActivity`). */
    const val ACTION_OPEN_ASSISTANT = "io.github.efrul.ozersheli.action.OPEN_ASSISTANT"

    /** Opens a list in the app (`MainActivity`). */
    const val ACTION_OPEN_LIST = "io.github.efrul.ozersheli.action.OPEN_LIST"

    const val EXTRA_MODE = "io.github.efrul.ozersheli.extra.MODE"
    const val EXTRA_SOURCE = "io.github.efrul.ozersheli.extra.SOURCE"
    const val EXTRA_LIST_ID = "io.github.efrul.ozersheli.extra.LIST_ID"
    const val EXTRA_FOCUS_ADD = "io.github.efrul.ozersheli.extra.FOCUS_ADD"

    /** The assistant's usual opening (it listens if the settings say so). */
    const val MODE_OPEN = "open"

    /** Start listening right away. */
    const val MODE_LISTEN = "listen"

    /** Open with the keyboard. */
    const val MODE_TYPE = "type"

    /** Open with the quick-create choices (note, reminder, list item). */
    const val MODE_CREATE = "create"

    const val SOURCE_WIDGET = "widget"
    const val SOURCE_TILE = "tile"

    fun openAssistant(context: Context, mode: String, source: String = SOURCE_WIDGET): Intent =
        Intent(ACTION_OPEN_ASSISTANT)
            .setPackage(context.packageName)
            .putExtra(EXTRA_MODE, mode)
            .putExtra(EXTRA_SOURCE, source)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .explicit(context)

    fun openList(context: Context, listId: Long?, focusAdd: Boolean = false): Intent = Intent(ACTION_OPEN_LIST)
        .setPackage(context.packageName)
        .apply { if (listId != null) putExtra(EXTRA_LIST_ID, listId) }
        .putExtra(EXTRA_FOCUS_ADD, focusAdd)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        .explicit(context)

    /**
     * Sets the component that handles [intent] in our package. Glance adds a unique data URI to every intent, which
     * would no longer match an intent filter, so the intent must name its activity.
     */
    private fun Intent.explicit(context: Context): Intent {
        val info = context.packageManager.resolveActivity(this, 0)?.activityInfo ?: return this
        return setClassName(info.packageName, info.name)
    }
}
