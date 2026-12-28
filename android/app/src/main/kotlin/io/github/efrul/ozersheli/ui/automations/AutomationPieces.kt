package io.github.efrul.ozersheli.ui.automations

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.iconOf
import io.github.efrul.ozersheli.assist.words
import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.builtins.Places
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.ConditionNode
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.engine.Template
import io.github.efrul.ozersheli.executors.IntentSend
import io.github.efrul.ozersheli.executors.hebrewPrefix
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.platform.PhoneSetting
import io.github.efrul.ozersheli.ui.places.icon
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * A part of an automation as its row shows it: an icon, a few words ("להדליק וויפי"), and what the user has to allow
 * before it can happen.
 */
@Immutable
data class Piece(@param:DrawableRes val icon: Int, val text: String, val access: List<Access> = emptyList())

/** What a saved automation is made of, read from its plan. */
class SavedPieces(
    val plan: Plan?,
    @param:DrawableRes val icon: Int,
    val steps: List<Piece>,
    /** What all of it needs, its trigger and conditions too. */
    val access: List<Access>,
) {
    /** The id of the place that it waits for arriving at or leaving. */
    val place: String? get() = plan?.trigger?.takeIf { ".place." in it.call }?.args?.text("place")
}

/**
 * Says the parts of an automation as its screens do (docs/design/screens.md §7). The engine names a step by its tool and
 * values ("בהירות: 30"), to be confirmed; on a list of what will happen it reads as something to do ("בהירות 30%"). A
 * tool without words here, of an added pack for one, keeps the engine's.
 */
class AutomationPieces(
    /** What is said of going to a saved place, by its id; null for one that is not known here. */
    private val placeTo: (String) -> String? = { Places.ALL[it]?.to },
    private val string: (Int, Array<out Any>) -> String,
) {
    constructor(context: Context) : this(string = { id, args -> context.getString(id, *args) })

    /** With the places that the user added, as they are [now][places]. */
    constructor(context: Context, places: () -> List<SavedPlace>) : this(
        { id -> places().firstOrNull { it.id == id }?.words?.to ?: Places.ALL[id]?.to },
        { id, args -> context.getString(id, *args) },
    )

    /** A step, [said] being how the engine says it. */
    fun step(step: PlanStep, said: String?): Piece = Piece(
        icon = stepIcon(step),
        text = text(step) ?: said?.trim()?.ifEmpty { null } ?: string(R.string.automation_step),
        access = access(step.call, step.args),
    )

    fun trigger(call: PlanCall, text: String): Piece = Piece(triggerIcon(call), text, access(call.call, call.args))

    /** When [call] fires, for one that cannot say so yet: it waits for a [place] whose position was not saved. */
    fun unsaid(call: PlanCall, place: Places.Words?): String? = when (call.call) {
        "trigger.place.arrive" -> place?.let { string(R.string.automation_arrive, it.to) }
        "trigger.place.leave" -> place?.let { string(R.string.automation_leave, it.from) }
        else -> null
    }

    /** A condition, whose calls say themselves as [said] says; one that must not hold starts with "לא". */
    fun condition(node: ConditionNode, said: (PlanCall) -> String): Piece {
        fun text(node: ConditionNode): String = when (node) {
            is ConditionNode.Call -> said(node.call)

            is ConditionNode.Not -> string(R.string.automation_not, text(node.item))

            is ConditionNode.All -> node.items.map(::text).reduceOrNull { a, b ->
                string(R.string.automation_and, a, b)
            }

            is ConditionNode.AnyOf -> node.items.map(::text).reduceOrNull { a, b ->
                string(R.string.automation_or, a, b)
            }
        }.orEmpty()
        val calls = node.calls()
        return Piece(
            icon = calls.firstOrNull()?.let(::conditionIcon) ?: OzerIcons.Bolt,
            text = text(node),
            access = calls.flatMap { access(it.call, it.args) }.distinct(),
        )
    }

    /** The parts of a saved automation. One whose plan does not read keeps the words it was saved with. */
    fun of(automation: SavedAutomation): SavedPieces {
        val plan = runCatching { PlanJson.parse(automation.plan) }.getOrNull()
        val said = said(automation)
        val steps = plan?.steps.orEmpty().mapIndexed { i, step ->
            step(step, said.getOrNull(i).takeIf { said.size == plan?.steps?.size })
        }
        val trigger = plan?.trigger
        val conditions = plan?.conditions?.calls().orEmpty()
        return SavedPieces(
            plan = plan,
            icon = triggerIcon(trigger ?: PlanCall(automation.triggerTool.orEmpty())),
            steps = steps.ifEmpty { said.map { Piece(OzerIcons.Bolt, it) } },
            access = (listOfNotNull(trigger) + conditions).flatMap { access(it.call, it.args) }
                .plus(steps.flatMap { it.access }).distinct(),
        )
    }

    private fun text(step: PlanStep): String? {
        val args = step.args
        return when (step.call) {
            "torch.set" -> switched(args.text("state"), string(R.string.automation_torch))

            "steps.wait" -> args.seconds("duration").takeIf { it > 0 }
                ?.let { string(R.string.automation_wait, HebrewText.duration(it.toLong())) }
                ?: (args["until"] as? JsonObject)?.text(SAID)?.let { string(R.string.automation_wait_until, it) }

            "steps.restore" -> string(R.string.pick_restore)

            "speech.say" -> args.plain("text")?.let { string(R.string.automation_speak, it) }

            "notify.show" -> args.plain("text")?.let { string(R.string.automation_alert, it) }

            "clipboard.copy" -> args.plain("text")?.let { string(R.string.automation_copy, it) }

            "phone.vibrate" -> string(R.string.automation_buzz)

            "notifications.aloud" -> string(R.string.automation_aloud)

            "screen.off" -> string(R.string.automation_screen_off)

            "media.control" -> when (args.text("command")) {
                "pause" -> string(R.string.automation_player_pause)
                "next" -> string(R.string.automation_player_next)
                "play" -> string(R.string.automation_player_play)
                else -> null
            }

            "timer.set" -> args.seconds("duration").takeIf { it > 0 && args.plain("label") == null }
                ?.let { string(R.string.automation_timer, HebrewText.duration(it.toLong())) }

            "phone.call" -> if ("contact" !in args) {
                string(R.string.automation_call_open)
            } else {
                args["contact"].written()?.takeIf { args.size == 1 }
                    ?.let { string(R.string.automation_call, hebrewPrefix("ל", it)) }
            }

            "rotation.set" -> switched(args.text("state"), string(R.string.automation_rotation))

            "screen.timeout" -> args.seconds("duration").takeIf { it > 0 }
                ?.let { string(R.string.automation_timeout, HebrewText.duration(it.toLong())) }

            "torch.toggle" -> string(R.string.automation_switch_over, string(R.string.automation_torch))

            "setting.toggle" -> SETTINGS[args.text("setting")]?.let { (name, _) ->
                string(R.string.automation_switch_over, string(name))
            }

            "setting.switch" -> SETTINGS[args.text("setting")]?.let { (name, _) ->
                switched(args.text("state"), string(name))
            }

            "ringer.set" -> string(
                when (args.text("mode")) {
                    "vibrate" -> R.string.automation_vibrate
                    "normal" -> R.string.automation_ring
                    else -> R.string.automation_silent
                },
            )

            "dnd.set" -> string(
                if (args.text("state") == OFF) R.string.automation_dnd_off else R.string.automation_dnd_on,
            )

            "brightness.set" -> args.percent("level")?.let {
                if (it >=
                    FULL
                ) {
                    string(R.string.automation_brightness_full)
                } else {
                    string(R.string.automation_brightness, it)
                }
            }

            "volume.set" -> args.percent("level")?.let { string(R.string.automation_volume, it) }

            "reminders.create" -> reminder(args)

            "notes.create" -> if ("text" !in args) {
                string(R.string.automation_note_open)
            } else {
                args["text"].written()?.let { string(R.string.automation_note, it) }
            }

            "music.play" -> when {
                "query" !in args -> string(R.string.automation_music_open).takeIf { args.isEmpty() }
                "kind" in args || "order" in args || "mix" in args -> null
                else -> args["query"].written()?.let { string(R.string.automation_music, it) }
            }

            "navigate.to" -> if (DESTINATION !in args) {
                string(R.string.automation_navigate_open)
            } else {
                args[DESTINATION].written()?.let { string(R.string.automation_navigate, hebrewPrefix("ל", it)) }
            }

            "navigate.home" -> args.text("place")?.let(placeTo)?.let { string(R.string.automation_navigate, it) }

            "sms.compose" -> message(R.string.automation_sms, args)

            "whatsapp.send" -> message(R.string.automation_whatsapp, args)

            AppSteps.OPEN, AppSteps.START -> args.plain("app")?.let { string(R.string.automation_open, it) }

            AppSteps.SETTING -> when (val setting = setting(args)) {
                null -> null
                PhoneSetting.ALL -> string(R.string.automation_open_settings)
                else -> string(R.string.automation_open_setting, string(setting.label))
            }

            AppSteps.INTENT -> args.plain("label")?.let {
                string(
                    when (args.text(AppSteps.HOW)) {
                        IntentSend.BROADCAST -> R.string.automation_broadcast
                        IntentSend.SERVICE -> R.string.automation_service
                        else -> R.string.automation_open_screen
                    },
                    it,
                )
            }

            else -> null
        }
    }

    /** The value of [name], or what is said of it when it is an app, without anything that is filled in only later. */
    private fun Map<String, JsonElement>.plain(name: String): String? =
        (text(name) ?: (get(name) as? JsonObject)?.text("query"))?.let(Template::plain)?.ifBlank { null }

    /** A reminder when the automation runs, or a while after it. One of a date of its own keeps the engine's words. */
    private fun reminder(args: Map<String, JsonElement>): String? {
        val time = args["when"]
        val later = (time as? JsonObject)?.text(SAID)
        if ("text" !in args) {
            val whenRun = time == null || args.text("when") == NOW
            return if (later == null && whenRun) string(R.string.automation_reminder_open) else null
        }
        val text = args["text"].written() ?: return null
        return when {
            later != null -> string(R.string.automation_reminder_later, later, text)
            time == null || args.text("when") == NOW -> string(R.string.automation_reminder, text)
            else -> null
        }
    }

    private fun message(@StringRes how: Int, args: Map<String, JsonElement>): String? {
        val name = if (args.text("app") == "whatsapp") R.string.automation_whatsapp else how
        // What was left to be asked about is not said, and the rest is: "הודעה לאמא".
        val to = if ("contact" in args) hebrewPrefix("ל", args["contact"].written() ?: return null) else ""
        val text = if ("text" in args) args["text"].written() ?: return null else ""
        val all = string(name, to, text)
        return when {
            text.isEmpty() -> all.substringBeforeLast(':').trim()
            to.isEmpty() -> all.replaceFirst(" :", ":")
            else -> all
        }
    }

    private fun switched(state: String?, name: String): String =
        string(if (state == OFF) R.string.automation_turn_off else R.string.automation_turn_on, name)

    private fun string(@StringRes id: Int, vararg args: Any): String = string.invoke(id, args)

    companion object {
        private const val OFF = "off"

        /** The times of a plan that are of the moment it runs (docs/skills-system/plan-ir.md §3). */
        private const val NOW = "{now}"
        private const val DESTINATION = "destination"
        private const val SAID = "said"
        private const val FULL = 100

        /** The hours a clock's icon turns into a moon. */
        private const val NIGHT_FROM = 21
        private const val NIGHT_TO = 5

        /** The settings `setting.switch` switches, with their names and icons. */
        private val SETTINGS: Map<String?, Pair<Int, Int>> = mapOf(
            "wifi" to (R.string.automation_wifi to OzerIcons.Wifi),
            "bluetooth" to (R.string.automation_bluetooth to OzerIcons.Bluetooth),
            "airplane" to (R.string.automation_airplane to OzerIcons.Flight),
            "dark_mode" to (R.string.automation_dark_mode to OzerIcons.DarkMode),
            "nfc" to (R.string.automation_nfc to OzerIcons.Smartphone),
            "hotspot" to (R.string.automation_hotspot to OzerIcons.Wifi),
            "battery_saver" to (R.string.automation_battery_saver to OzerIcons.Battery),
            "night_light" to (R.string.automation_night_light to OzerIcons.Moon),
            "internet" to (R.string.automation_internet to OzerIcons.Smartphone),
            "location" to (R.string.automation_location to OzerIcons.Place),
        )

        /** How the engine joins the steps of an automation it saves. */
        private const val THEN = ", ואז "

        /** The steps of [automation] as they were said when it was saved. */
        fun said(automation: SavedAutomation): List<String> = automation.thenText?.let(::parted).orEmpty()

        /** [steps] in one sentence, as the engine joins them; [parted] is the way back. */
        fun joined(steps: List<String>): String = steps.joinToString(THEN)

        /** The steps that [text] says one after another. */
        fun parted(text: String): List<String> = text.split(THEN).map { it.trim() }.filter { it.isNotEmpty() }

        /**
         * When [automation] fires, as a list says it: "כשמחברים אוזניות" for the "בכל פעם שמחברים אוזניות" that was
         * confirmed. Null for one saved before its parts were kept.
         */
        fun fires(automation: SavedAutomation): String? = automation.whenText?.let { text ->
            if (text.startsWith(EVERY_TIME)) "כש" + text.removePrefix(EVERY_TIME) else text
        }

        private const val EVERY_TIME = "בכל פעם ש"

        /**
         * What the one condition of [automation] says of itself, as it was said when it was saved: "בזמן טעינה" for
         * "רק בזמן טעינה", and "בשבת או בחג" for "לא בשבת או בחג", whose "לא" is not the condition's.
         */
        fun condition(automation: SavedAutomation): String? =
            automation.ifText?.removePrefix("רק ")?.removePrefix("לא ")

        @DrawableRes
        fun triggerIcon(call: PlanCall): Int = when (call.call) {
            "trigger.time.at" -> {
                val hour = call.args.text("time")?.substringBefore(':')?.toIntOrNull() ?: 12
                if (hour >= NIGHT_FROM || hour < NIGHT_TO) OzerIcons.Moon else OzerIcons.Schedule
            }

            "trigger.zmanim" -> when (call.args.text("event")) {
                "sunset", "tzeit", "tzeit_rt", "plag" -> OzerIcons.Twilight
                "chatzot_layla" -> OzerIcons.Moon
                "candle_lighting", "havdalah", "fast_start", "fast_end" -> OzerIcons.Candle
                else -> OzerIcons.Sun
            }

            "trigger.place.arrive" -> call.args.text("place")?.let { SavedPlace(it).icon } ?: OzerIcons.Place

            "trigger.place.leave", "trigger.place.depart" -> OzerIcons.Door

            "trigger.charging", "trigger.charged" -> OzerIcons.Charging

            "trigger.minyan" -> OzerIcons.Synagogue

            "trigger.every", "trigger.every.days" -> OzerIcons.Timer

            "trigger.alarm" -> OzerIcons.Alarm

            SaidCommands.TOOL -> OzerIcons.Voice

            else -> deviceIcon(call.call)
        }

        @DrawableRes
        fun conditionIcon(call: PlanCall): Int = when (call.call) {
            "condition.time.between" -> OzerIcons.Schedule
            "condition.weekday", "condition.monthday", "condition.date", "condition.event" -> OzerIcons.Today
            "condition.is_shabbat" -> OzerIcons.Candle
            "condition.charging" -> OzerIcons.Charging
            "condition.ringer" -> OzerIcons.Volume
            "condition.phone" -> OzerIcons.Smartphone
            else -> deviceIcon(call.call)
        }

        @DrawableRes
        private fun deviceIcon(tool: String): Int = when {
            ".battery" in tool -> OzerIcons.Battery
            tool.endsWith(".headphones") -> OzerIcons.Headphones
            tool.endsWith(".car") -> OzerIcons.Car
            tool.endsWith(".bluetooth") -> OzerIcons.Bluetooth
            tool.endsWith(".wifi") || tool.endsWith(".internet") -> OzerIcons.Wifi
            tool == "trigger.message" -> OzerIcons.Chat
            tool == "trigger.alert" -> OzerIcons.Notifications
            tool.startsWith("trigger.call") -> OzerIcons.Call
            tool.startsWith("trigger.app") -> OzerIcons.Apps
            tool == "trigger.screen.unlock" -> OzerIcons.LockOpen
            tool == "trigger.screen.state" || tool == "trigger.phone.start" -> OzerIcons.Smartphone
            tool == "trigger.nfc" || tool == "trigger.mode" -> OzerIcons.Smartphone
            tool == "trigger.music" -> OzerIcons.Music
            tool == "trigger.installs" -> OzerIcons.Download
            tool.startsWith("trigger.event") || tool.startsWith("trigger.calendar") -> OzerIcons.Today
            tool == "condition.place" -> OzerIcons.Place
            tool == "condition.zmanim" -> OzerIcons.Sun
            tool == "trigger.sleep" -> OzerIcons.Moon
            tool.startsWith("trigger.shabbat") -> OzerIcons.Candle
            else -> OzerIcons.Bolt
        }

        /** The screen of the phone's settings that a step of [AppSteps.SETTING] opens. */
        private fun setting(args: Map<String, JsonElement>): PhoneSetting? = args.text("setting")?.let(PhoneSetting::of)

        @DrawableRes
        fun stepIcon(step: PlanStep): Int = when {
            step.call.startsWith("setting.") -> SETTINGS[step.args.text("setting")]?.second ?: OzerIcons.Settings
            step.call == "ringer.set" && step.args.text("mode") in setOf(null, "silent") -> OzerIcons.DoNotDisturb
            step.call.startsWith("ringer.") -> OzerIcons.Volume
            step.call.startsWith("dnd.") -> OzerIcons.DoNotDisturb
            step.call.startsWith("brightness.") -> OzerIcons.Brightness
            step.call == "steps.wait" -> OzerIcons.Timer
            step.call == "steps.restore" -> OzerIcons.Undo
            step.call == "speech.say" || step.call == "notifications.aloud" -> OzerIcons.Speak
            step.call == "notify.show" -> OzerIcons.Notifications
            step.call == "clipboard.copy" -> OzerIcons.Copy
            step.call in PHONE -> OzerIcons.Smartphone
            step.call.startsWith("sms.") || step.call.startsWith("whatsapp.") -> OzerIcons.Chat
            step.call == AppSteps.SETTING -> setting(step.args)?.icon ?: OzerIcons.Settings
            step.call == AppSteps.INTENT -> if (AppSteps.HOW in step.args) OzerIcons.Code else OzerIcons.Shortcut
            else -> iconOf(step.call, null).takeIf { it != OzerIcons.Sparkle } ?: OzerIcons.Bolt
        }

        /**
         * What the user has to allow for a part of an automation to work. The triggers and conditions say so in their
         * own answers too, which is what stops one from being saved by voice; here it is known without asking them.
         */
        fun access(tool: String, args: Map<String, JsonElement>): List<Access> = when {
            ".place." in tool -> PLACE

            tool.endsWith(".wifi") && "network" in args -> PLACE

            tool in setOf("trigger.car", "trigger.bluetooth", "condition.car", "condition.bluetooth") ->
                listOf(Access.BLUETOOTH)

            // Out of silent mode too: only a phone that vibrates goes back and forth without it.
            tool == "ringer.set" -> if (args.text("mode") == "vibrate") emptyList() else listOf(Access.DO_NOT_DISTURB)

            tool == "dnd.set" -> listOf(Access.DO_NOT_DISTURB)

            tool in WRITES_SETTINGS -> listOf(Access.WRITE_SETTINGS)

            tool == "notify.show" || tool in REMINDERS -> listOf(Access.NOTIFICATIONS)

            tool in setOf("sms.compose", "whatsapp.send", "phone.call") -> listOf(Access.CONTACTS)

            tool.startsWith("calls.") -> listOf(Access.CALL_LOG)

            tool.startsWith("calendar.") -> listOf(Access.CALENDAR)

            tool in HEARS_ALERTS -> listOf(Access.READ_NOTIFICATIONS)

            tool in SEES_APPS -> listOf(Access.USAGE)

            // Whose number it is, is read from the call log and the contacts.
            tool == "trigger.call.stranger" || (tool.startsWith("trigger.call.") && "from" in args) ->
                listOf(Access.PHONE_STATE, Access.CALL_LOG, Access.CONTACTS)

            tool.startsWith("trigger.call.") -> listOf(Access.PHONE_STATE)

            else -> emptyList()
        }

        private val WRITES_SETTINGS = setOf("brightness.set", "rotation.set", "rotation.lock", "screen.timeout")
        private val PLACE = listOf(Access.LOCATION, Access.BACKGROUND_LOCATION)
        private val PHONE = setOf("phone.vibrate", "rotation.set", "rotation.lock", "screen.timeout")
        private val SEES_APPS = setOf("trigger.app.open", "trigger.app.close", "condition.app")
        private val HEARS_ALERTS = setOf("trigger.message", "trigger.alert", "condition.alert")
        private val REMINDERS = setOf(
            "reminders.create",
            "reminders.repeat",
            "reminders.monthly",
            "reminders.hebrew_monthly",
            "reminders.month_day",
            "reminders.hebrew_yearly",
        )
    }
}

/** The value of [name] as text; null when it is missing or not a single value. */
internal fun Map<String, JsonElement>.text(name: String): String? = (get(name) as? JsonPrimitive)?.contentOrNull

internal fun Map<String, JsonElement>.percent(name: String): Int? = text(name)?.toDoubleOrNull()?.toInt()
