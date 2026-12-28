package io.github.efrul.ozersheli.surfaces

import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.WidgetIntents.toScreen

/**
 * The icons of the app that can stand on the phone's home screen, 1×1, one for each thing it does
 * (docs/platform/assistant.md §6.2), in the order they are offered. The user's own actions and automations have one too
 * (`ActionPlaces`, `AutomationShortcuts`).
 *
 * Each of these but the last five is also in the launcher's own list, beside the widgets: an `activity-alias` of
 * [AssistantShortcutActivity] named [alias], with the same icon and name. The last five the phone's quick settings have.
 */
enum class PhoneIcon(val icon: ShortcutIcon, @param:StringRes val label: Int, private val opens: (Context) -> Intent) {
    LISTEN(ShortcutIcon.LISTEN, R.string.shortcut_listen_label, assistant(WidgetIntents.MODE_LISTEN)),
    TYPE(ShortcutIcon.TYPE, R.string.shortcut_type_label, assistant(WidgetIntents.MODE_TYPE)),
    CREATE(ShortcutIcon.CREATE, R.string.shortcut_create_label, assistant(WidgetIntents.MODE_CREATE)),
    SKILLS(ShortcutIcon.IDEAS, R.string.phone_icon_skills, screen(MainActivity.ACTION_OPEN_SKILLS)),
    NOTES(ShortcutIcon.NOTES, R.string.phone_icon_notes, screen(MainActivity.ACTION_OPEN_NOTES)),
    NOTE(ShortcutIcon.NOTE, R.string.phone_icon_note, { WidgetIntents.openNote(it, null) }),
    DICTATE(ShortcutIcon.DICTATE, R.string.phone_icon_dictate, action(ActionCatalog.DICTATE)),
    LISTS(ShortcutIcon.LISTS, R.string.phone_icon_lists, screen(MainActivity.ACTION_OPEN_LISTS)),
    SHOPPING(
        ShortcutIcon.SHOPPING,
        R.string.phone_icon_shopping,
        { WidgetIntents.openScreen(it, AppScreen.SHOPPING_LIST) },
    ),
    CALENDAR(ShortcutIcon.CALENDAR, R.string.phone_icon_calendar, screen(MainActivity.ACTION_OPEN_CALENDAR)),
    EVENT(ShortcutIcon.EVENT, R.string.phone_icon_event, screen(MainActivity.ACTION_OPEN_CALENDAR, create = true)),
    AGENDA(ShortcutIcon.AGENDA, R.string.phone_icon_agenda, action(ActionCatalog.AGENDA)),
    ZMANIM(ShortcutIcon.ZMANIM, R.string.phone_icon_zmanim, screen(MainActivity.ACTION_OPEN_ZMANIM)),
    REMINDERS(ShortcutIcon.REMINDERS, R.string.phone_icon_reminders, screen(MainActivity.ACTION_OPEN_REMINDERS)),
    REMINDER(
        ShortcutIcon.REMINDER,
        R.string.phone_icon_reminder,
        screen(MainActivity.ACTION_OPEN_REMINDERS, create = true),
    ),
    ALARM(ShortcutIcon.ALARM, R.string.phone_icon_alarm, action(ActionCatalog.ALARM)),
    TIMER(ShortcutIcon.TIMER, R.string.phone_icon_timer, screen(MainActivity.ACTION_OPEN_TIMERS)),
    STOPWATCH(ShortcutIcon.STOPWATCH, R.string.phone_icon_stopwatch, screen(MainActivity.ACTION_OPEN_STOPWATCH)),
    TORCH(ShortcutIcon.TORCH, R.string.phone_icon_torch, action(ActionCatalog.TORCH)),
    DIAL(ShortcutIcon.CALL, R.string.phone_icon_dial, action(ActionCatalog.DIAL)),
    SONG(ShortcutIcon.MUSIC, R.string.phone_icon_song, action(ActionCatalog.SONG)),
    AUTOMATIONS(
        ShortcutIcon.AUTOMATION,
        R.string.phone_icon_automations,
        screen(MainActivity.ACTION_OPEN_AUTOMATIONS),
    ),
    HISTORY(ShortcutIcon.HISTORY, R.string.phone_icon_history, screen(MainActivity.ACTION_OPEN_HISTORY)),
    MEDIA(ShortcutIcon.PLAY, R.string.phone_icon_media, action(ActionCatalog.MEDIA)),
    WIFI(ShortcutIcon.WIFI, R.string.phone_icon_wifi, action(ActionCatalog.WIFI)),
    BLUETOOTH(ShortcutIcon.BLUETOOTH, R.string.phone_icon_bluetooth, action(ActionCatalog.BLUETOOTH)),
    AIRPLANE(ShortcutIcon.AIRPLANE, R.string.phone_icon_airplane, action(ActionCatalog.AIRPLANE)),
    BATTERY(ShortcutIcon.BATTERY, R.string.phone_icon_battery, action(ActionCatalog.BATTERY)),
    ;

    /** The name of its `activity-alias` in the manifest. */
    val alias: String = ALIASES + name.lowercase()

    /** The shortcut where it is put: its name, its icon and what a tap opens. */
    fun shortcut(context: Context): ShortcutInfoCompat {
        val name = context.getString(label)
        return ShortcutInfoCompat.Builder(context, "app:${this.name.lowercase()}")
            .setShortLabel(name)
            .setLongLabel(name)
            .setIcon(IconCompat.createWithResource(context, icon.icon))
            .setIntent(opens(context))
            .build()
    }

    companion object {
        /** The icon whose `activity-alias` is [className], or null. */
        fun ofAlias(className: String?): PhoneIcon? = entries.firstOrNull { it.alias == className }

        /** Gives the icons that stand on the phone's home screen what this version opens by them, after an update. */
        fun update(context: Context) {
            runCatching {
                val there = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
                    .mapTo(HashSet()) { it.id }
                val icons = entries.map { it.shortcut(context) }.filter { it.id in there }
                if (icons.isNotEmpty()) ShortcutManagerCompat.updateShortcuts(context, icons)
            }
        }
    }
}

/** What the names of the `activity-alias`es start with: `.icon.` in the manifest's namespace. */
private const val ALIASES = "io.github.efrul.ozersheli.icon."

private fun assistant(mode: String): (Context) -> Intent =
    { WidgetIntents.openAssistant(it, mode, WidgetIntents.SOURCE_SHORTCUT) }

/** Runs [id] of the catalog as "הפעולות שלי" does. */
private fun action(id: String): (Context) -> Intent = { WidgetIntents.runAction(it, id, WidgetIntents.SOURCE_SHORTCUT) }

/** Opens a screen by [action] at once, and not through the assistant's window. */
private fun screen(action: String, create: Boolean = false): (Context) -> Intent = { context ->
    Intent(action)
        .setClass(context, MainActivity::class.java)
        .toScreen()
        .apply { if (create) putExtra(WidgetIntents.EXTRA_CREATE, true) }
}
