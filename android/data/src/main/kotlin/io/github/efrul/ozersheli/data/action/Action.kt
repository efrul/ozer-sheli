package io.github.efrul.ozersheli.data.action

/**
 * An action (ADR-0019, docs/design/screens.md §17): one thing every surface shows and runs with the same code, the
 * dashboard, the assistant window's chips and the widgets alike. A tap does it; a long press shows its details.
 *
 * [icon] is an icon name for `OzerIcons.byName` (a tool id such as "phone.call", or a name such as "cart").
 */
data class Action(val id: String, val label: String, val icon: String, val does: ActionDoes)

/**
 * What a tap on an [Action] does. The kinds are those of a personal action in the database
 * (`PersonalAction.KIND_…`), so an action the user builds (U17) is one of these too.
 */
sealed interface ActionDoes {
    /** Opens [screen] of the app. */
    data class OpenScreen(val screen: AppScreen) : ActionDoes

    /**
     * Switches [switch] over, and shows its state now ("דולק", "כבוי"). The run is a plan of the switch's tool with
     * the direction read from the live state, so the history says what was done. With [set], it only turns it on
     * (true) or off (false), as a personal action may ("אור למדרגות": הדלקה).
     */
    data class Toggle(val switch: Switch, val set: Boolean? = null) : ActionDoes

    /** Runs steps in `ozer-plan/1` ([plan], JSON), as the "אז" of an automation, and shows what happened. */
    data class RunPlan(val plan: String) : ActionDoes

    /**
     * Listens for a request to [toolId] only ("הכתבה לפתק", "שיר", "חיוג"): what is said goes to that tool
     * (`Request.tool`), so a singer's name is not read as a contact or an app.
     */
    data class Listen(val toolId: String) : ActionDoes

    /** Sends [text] to the assistant as if it was said: the engine still asks to confirm sensitive tools. */
    data class Say(val text: String) : ActionDoes

    /** Opens the keyboard with [prefill], for a request that needs a few more words ("תזכורת …"). */
    data class Type(val prefill: String) : ActionDoes
}

/**
 * Screens an action can open. [id] is how a personal action stores it (`{"screen": "note.new"}`) and must not change.
 * More come with their screens (stopwatch U25).
 */
enum class AppScreen(val id: String) {
    NEW_NOTE("note.new"),
    NEW_REMINDER("reminder.new"),
    SHOPPING_LIST("list.shopping"),
    NOTES("notes"),
    REMINDERS("reminders"),
    LISTS("lists"),
    AUTOMATIONS("automations"),
    HISTORY("history"),
    STOPWATCH("stopwatch"),
    TIMERS("timers"),

    /** The zmanim of the day (U23). */
    ZMANIM("zmanim"),

    /** The calendar (U21). */
    CALENDAR("calendar"),
    ;

    companion object {
        fun of(id: String?): AppScreen? = entries.firstOrNull { it.id == id }
    }
}

/**
 * A two-state switch a [ActionDoes.Toggle] turns over. [setting] is its `setting` in `setting.switch` and
 * `device.toggle` (`wifi`, `bluetooth`, `airplane`), null for the torch (`torch.set`).
 */
enum class Switch(val id: String, val setting: String?) {
    TORCH("torch", null),
    WIFI("wifi", "wifi"),
    BLUETOOTH("bluetooth", "bluetooth"),
    AIRPLANE("airplane", "airplane"),
    ;

    companion object {
        fun of(id: String?): Switch? = entries.firstOrNull { it.id == id }
    }
}

/**
 * A switch as it is now. [on] is null when it can't be read: then the tile says nothing of its state and does not
 * guess. [opensSettings] when Android does not let the app switch it (Wi-Fi and Bluetooth without root or secure
 * settings): the tile says "פותח הגדרות" before the tap.
 */
data class SwitchState(val on: Boolean?, val opensSettings: Boolean = false)
