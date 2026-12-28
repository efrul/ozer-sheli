package io.github.efrul.ozersheli.ui.automations

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanStep
import kotlinx.serialization.json.JsonPrimitive

/** What a tile is called: one of the app's strings, with a [number] in some, or a pack's own [text]. */
@Immutable
data class TileLabel(@param:StringRes val id: Int = 0, val number: Int? = null, val text: String = "") {
    @Composable
    fun said(): String = when {
        id == 0 -> text
        number != null -> stringResource(id, number)
        else -> stringResource(id)
    }
}

/** One value of a tile ("מחברים"), and what is chosen with it. */
@Immutable
data class TileOption(val label: TileLabel, val call: PlanCall, @param:DrawableRes val icon: Int)

/** What comes after a tap on a [PartTile]. */
sealed interface Opens {
    /** Nothing more to ask. */
    data class Part(val call: PlanCall) : Opens

    data class Options(val options: List<TileOption>) : Opens

    /** `trigger.time.at`: a time, and days of the week. */
    data object Clock : Opens

    /** `trigger.zmanim`: one of the day's times, or a while before or after it. */
    data object Zman : Opens

    /** [tool], `trigger.place.arrive`, `.leave` or `condition.place`: one of the saved places, or a new one. */
    data class Place(val tool: String) : Opens

    /** `condition.time.between`. */
    data object Hours : Opens

    /** `condition.weekday`. */
    data object Days : Opens

    /** `condition.monthday`. */
    data object MonthDays : Opens

    /** Something that happens, and what may be chosen about it: who wrote, which app. */
    data class Happens(val what: Happening) : Opens

    /** Words that are kept as they are written, and what is chosen next to them. */
    data class Text(val what: Written) : Opens

    /** [tool] for a while (`steps.wait`, `timer.set`): one of [ready], in seconds, or another; [note] is under them. */
    data class Length(val tool: String, val ready: List<Int>, @param:StringRes val note: Int? = null) : Opens

    /** [tool] at a level, in percent. */
    data class Level(val tool: String) : Opens

    /** A personal action of the user's: its steps ([DoPanel]). */
    data class Mine(val action: Action) : Opens

    /** A tool of an added pack, without a look of its own here: its params, one under another. */
    data class Values(val tool: AutomationTool) : Opens

    /** What the app itself does, for a personal action to do ([ReadyActions]). */
    data object Ready : Opens

    /** The installed apps, and then what the chosen one opens ([AppPicks]). */
    data object Apps : Opens

    /** The screens of the phone's settings. */
    data object Settings : Opens

    /** An intent that is written by hand ([IntentDraft]). */
    data object ByHand : Opens
}

/** A tile of "מתי?", "רק אם" or "מה לעשות?". */
@Immutable
data class PartTile(val label: TileLabel, @param:DrawableRes val icon: Int, val opens: Opens)

/** Tiles of one kind, under their [title]; the first ones, and those of a picker with few tiles, have none. */
@Immutable
data class TileGroup(@param:StringRes val title: Int?, val tiles: List<PartTile>)

/**
 * The tiles of the automation page's pickers (docs/design/screens.md §7). The app's own packs have tiles in words and
 * icons of their own; a trigger or a condition of any other pack comes after them, under its name in the pack.
 */
object AutomationTiles {
    /** The tiles of "מתי?" for the triggers among [tools]. */
    fun triggers(tools: List<AutomationTool>): List<TileGroup> = of(tools, AutomationTool.Kind.TRIGGER, TRIGGERS)

    /** The tiles of "רק אם" for the conditions among [tools]. */
    fun conditions(tools: List<AutomationTool>): List<TileGroup> = of(tools, AutomationTool.Kind.CONDITION, CONDITIONS)

    private fun of(tools: List<AutomationTool>, kind: AutomationTool.Kind, own: List<OwnGroup>): List<TileGroup> {
        val loaded = tools.filter { it.kind == kind }
        val ids = loaded.mapTo(mutableSetOf()) { it.id }
        val known =
            own.flatMap { it.tiles.asList() }.flatMapTo(mutableSetOf<String>()) { it.tools.asList() } + SAID_BY_OTHERS
        val others = loaded.filter { it.id !in known }.map { tool ->
            // The one the page shows it with, when it has one, and else the pack's.
            val icon = AutomationPieces.triggerIcon(PlanCall(tool.id)).takeIf { it != OzerIcons.Bolt }
                ?: tool.icon?.let(OzerIcons::byName) ?: OzerIcons.Bolt
            val opens = if (tool.params.isEmpty()) Opens.Part(PlanCall(tool.id)) else Opens.Values(tool)
            PartTile(TileLabel(text = tool.name), icon, opens)
        }
        return grouped(
            own.map { group ->
                TileGroup(group.title, group.tiles.filter { it.tools.first() in ids }.map { it.tile })
            } + TileGroup(R.string.pick_group_more, others),
        )
    }

    /** [groups] that have tiles; few tiles are one group, which needs no title. */
    private fun grouped(groups: List<TileGroup>): List<TileGroup> {
        val some = groups.filter { it.tiles.isNotEmpty() }
        val tiles = some.flatMap { it.tiles }
        return if (tiles.size <= FEW) listOf(TileGroup(null, tiles)) else some
    }

    /** As many tiles as are seen at once, also on a small phone. */
    private const val FEW = 8

    private class OwnGroup(@param:StringRes val title: Int?, vararg val tiles: Own)

    /** The app's own tile for the [tools] it chooses among. */
    private class Own(val tile: PartTile, vararg val tools: String)

    private fun call(tool: String, vararg args: Pair<String, Any>) = PlanCall(
        tool,
        args.associate { (name, value) ->
            name to if (value is Number) JsonPrimitive(value) else JsonPrimitive(value.toString())
        },
    )

    private fun option(@StringRes label: Int, call: PlanCall, icon: Int, number: Int? = null) =
        TileOption(TileLabel(label, number), call, icon)

    /** A tile whose tool comes and goes: [on] is `connected` and [off] `disconnected`. */
    private fun connection(@StringRes label: Int, icon: Int, tool: String, @StringRes on: Int, @StringRes off: Int) =
        Own(
            PartTile(
                TileLabel(label),
                icon,
                Opens.Options(
                    listOf(
                        option(on, call(tool, "state" to "connected"), icon),
                        option(off, call(tool, "state" to "disconnected"), icon),
                    ),
                ),
            ),
            tool,
        )

    private fun place(@StringRes label: Int, icon: Int, tool: String) =
        Own(PartTile(TileLabel(label), icon, Opens.Place(tool)), tool)

    /** [tool] for the saved place [id]. */
    fun place(tool: String, id: String): PlanCall = call(tool, "place" to id)

    private fun condition(@StringRes label: Int, icon: Int, tool: String) =
        Own(PartTile(TileLabel(label), icon, Opens.Part(PlanCall(tool))), tool)

    private fun happens(@StringRes label: Int, icon: Int, what: Happening) =
        Own(PartTile(TileLabel(label), icon, Opens.Happens(what)), *what.tools)

    private val TRIGGERS = listOf(
        OwnGroup(
            null,
            Own(
                PartTile(TileLabel(R.string.pick_said), OzerIcons.Voice, Opens.Part(PlanCall(SaidCommands.TOOL))),
                SaidCommands.TOOL,
            ),
            Own(PartTile(TileLabel(R.string.pick_clock), OzerIcons.Schedule, Opens.Clock), "trigger.time.at"),
        ),
        OwnGroup(
            R.string.pick_group_time,
            Own(PartTile(TileLabel(R.string.pick_zman), OzerIcons.Candle, Opens.Zman), "trigger.zmanim"),
            happens(R.string.pick_every, OzerIcons.Timer, Happening.EVERY),
            Own(
                PartTile(
                    TileLabel(R.string.pick_alarm),
                    OzerIcons.Alarm,
                    Opens.Options(
                        listOf(
                            option(R.string.pick_alarm_rings, call(ALARM), OzerIcons.Alarm),
                            option(R.string.pick_alarm_before, call(ALARM, "before" to 600), OzerIcons.Alarm, 10),
                            option(R.string.pick_alarm_before, call(ALARM, "before" to 1800), OzerIcons.Alarm, 30),
                        ),
                    ),
                ),
                ALARM,
            ),
            happens(R.string.pick_minyan, OzerIcons.Synagogue, Happening.MINYAN),
        ),
        OwnGroup(
            R.string.pick_group_place,
            place(R.string.pick_arrive, OzerIcons.Place, ARRIVE),
            place(R.string.pick_leave, OzerIcons.Door, "trigger.place.leave"),
        ),
        OwnGroup(
            R.string.pick_group_people,
            happens(R.string.pick_message, OzerIcons.Chat, Happening.MESSAGE),
            happens(R.string.pick_call, OzerIcons.Call, Happening.CALL),
            happens(R.string.pick_alert, OzerIcons.Notifications, Happening.ALERT),
            happens(R.string.pick_calendar, OzerIcons.Today, Happening.CALENDAR),
        ),
        OwnGroup(
            R.string.pick_group_connection,
            connection(R.string.pick_car, OzerIcons.Car, "trigger.car", R.string.pick_car_in, R.string.pick_car_out),
            connection(
                R.string.pick_headphones,
                OzerIcons.Headphones,
                "trigger.headphones",
                R.string.pick_plug,
                R.string.pick_unplug,
            ),
            connection(
                R.string.automation_wifi,
                OzerIcons.Wifi,
                "trigger.wifi",
                R.string.pick_wifi_join,
                R.string.pick_disconnect,
            ),
            connection(
                R.string.pick_internet,
                OzerIcons.Wifi,
                "trigger.internet",
                R.string.pick_internet_back,
                R.string.pick_internet_gone,
            ),
            connection(
                R.string.automation_bluetooth,
                OzerIcons.Bluetooth,
                "trigger.bluetooth",
                R.string.pick_connect,
                R.string.pick_disconnect,
            ),
            connection(
                R.string.pick_charger,
                OzerIcons.Charging,
                "trigger.charging",
                R.string.pick_plug,
                R.string.pick_unplug,
            ),
            Own(
                PartTile(
                    TileLabel(R.string.pick_battery),
                    OzerIcons.Battery,
                    Opens.Options(
                        listOf(10, 15, 20, 30, 50).map {
                            option(
                                R.string.pick_battery_to,
                                call("trigger.battery.below", "percent" to it),
                                OzerIcons.Battery,
                                it,
                            )
                        } + option(
                            R.string.pick_battery_up,
                            call("trigger.battery.above", "percent" to CHARGED_ENOUGH),
                            OzerIcons.Charging,
                            CHARGED_ENOUGH,
                        ) + option(R.string.pick_battery_full, call("trigger.battery.full"), OzerIcons.Charging),
                    ),
                ),
                "trigger.battery.below",
                "trigger.battery.above",
                "trigger.battery.full",
            ),
        ),
        OwnGroup(
            R.string.pick_group_phone,
            Own(
                PartTile(
                    TileLabel(R.string.pick_phone),
                    OzerIcons.Smartphone,
                    Opens.Options(
                        listOf(
                            option(R.string.pick_phone_unlock, call("trigger.screen.unlock"), OzerIcons.LockOpen),
                            option(R.string.pick_phone_on, call(SCREEN, "state" to "on"), OzerIcons.Smartphone),
                            option(R.string.pick_phone_off, call(SCREEN, "state" to "off"), OzerIcons.Smartphone),
                            option(R.string.pick_phone_start, call("trigger.phone.start"), OzerIcons.Bolt),
                        ),
                    ),
                ),
                "trigger.screen.unlock",
                SCREEN,
                "trigger.phone.start",
            ),
            happens(R.string.pick_app, OzerIcons.Apps, Happening.APP),
            Own(
                PartTile(
                    TileLabel(R.string.pick_mode),
                    OzerIcons.DoNotDisturb,
                    Opens.Options(
                        listOf(
                            option(R.string.pick_mode_silent, call(MODE, "state" to "silent"), OzerIcons.DoNotDisturb),
                            option(R.string.pick_mode_vibrate, call(MODE, "state" to "vibrate"), OzerIcons.Smartphone),
                            option(R.string.pick_mode_ring, call(MODE, "state" to "normal"), OzerIcons.Volume),
                            option(
                                R.string.pick_mode_airplane_on,
                                call(MODE, "state" to "airplane_on"),
                                OzerIcons.Flight,
                            ),
                            option(
                                R.string.pick_mode_airplane_off,
                                call(MODE, "state" to "airplane_off"),
                                OzerIcons.Flight,
                            ),
                            option(R.string.pick_mode_saver_on, call(MODE, "state" to "saver_on"), OzerIcons.Battery),
                            option(R.string.pick_mode_saver_off, call(MODE, "state" to "saver_off"), OzerIcons.Battery),
                        ),
                    ),
                ),
                MODE,
            ),
            Own(
                PartTile(
                    TileLabel(R.string.pick_music_on),
                    OzerIcons.Music,
                    Opens.Options(
                        listOf(
                            option(R.string.pick_music_starts, call(MUSIC, "state" to "started"), OzerIcons.Music),
                            option(R.string.pick_music_stops, call(MUSIC, "state" to "stopped"), OzerIcons.Music),
                        ),
                    ),
                ),
                MUSIC,
            ),
            Own(
                PartTile(
                    TileLabel(R.string.pick_installs),
                    OzerIcons.Download,
                    Opens.Options(
                        listOf(
                            option(R.string.pick_installed, call(INSTALLS, "state" to "installed"), OzerIcons.Download),
                            option(R.string.pick_removed, call(INSTALLS, "state" to "removed"), OzerIcons.Delete),
                        ),
                    ),
                ),
                INSTALLS,
            ),
            happens(R.string.pick_tag, OzerIcons.Smartphone, Happening.TAG),
        ),
    )

    /** The days of `condition.date`; its months are said ("אם זה אלול"). */
    private val SPECIAL_DAYS = linkedMapOf(
        "rosh_chodesh" to R.string.pick_rosh_chodesh,
        "holiday_eve" to R.string.pick_holiday_eve,
        "chol_hamoed" to R.string.pick_chol_hamoed,
        "fast" to R.string.pick_fast,
        "chanukah" to R.string.pick_chanukah,
        "purim" to R.string.pick_purim,
        "omer" to R.string.pick_omer,
    )

    private val CONDITIONS = listOf(
        OwnGroup(
            R.string.pick_group_time,
            Own(PartTile(TileLabel(R.string.pick_hours), OzerIcons.Schedule, Opens.Hours), "condition.time.between"),
            Own(PartTile(TileLabel(R.string.pick_days), OzerIcons.Today, Opens.Days), "condition.weekday"),
            Own(PartTile(TileLabel(R.string.pick_monthday), OzerIcons.Month, Opens.MonthDays), "condition.monthday"),
            condition(R.string.pick_shabbat, OzerIcons.Candle, "condition.is_shabbat"),
            Own(
                PartTile(
                    TileLabel(R.string.pick_special_day),
                    OzerIcons.Candle,
                    Opens.Options(
                        SPECIAL_DAYS.map { (kind, label) ->
                            option(label, call(DATE, "kind" to kind), OzerIcons.Candle)
                        },
                    ),
                ),
                DATE,
            ),
            happens(R.string.pick_zman, OzerIcons.Sun, Happening.SUN),
            happens(R.string.pick_event_now, OzerIcons.Today, Happening.EVENT_NOW),
        ),
        OwnGroup(
            R.string.pick_group_place,
            place(R.string.pick_place, OzerIcons.Place, AT_PLACE),
            condition(R.string.pick_in_car, OzerIcons.Car, "condition.car"),
        ),
        OwnGroup(
            R.string.pick_group_connection,
            condition(R.string.pick_headphones, OzerIcons.Headphones, "condition.headphones"),
            condition(R.string.automation_wifi, OzerIcons.Wifi, "condition.wifi"),
            condition(R.string.pick_internet, OzerIcons.Wifi, "condition.internet"),
            condition(R.string.automation_bluetooth, OzerIcons.Bluetooth, "condition.bluetooth"),
            condition(R.string.pick_charging, OzerIcons.Charging, "condition.charging"),
            Own(
                PartTile(
                    TileLabel(R.string.pick_battery),
                    OzerIcons.Battery,
                    Opens.Options(
                        listOf(20, 40).map {
                            option(
                                R.string.pick_battery_under,
                                call("condition.battery.below", "percent" to it),
                                OzerIcons.Battery,
                                it,
                            )
                        } + option(
                            R.string.pick_battery_over,
                            call("condition.battery.above", "percent" to HALF_FULL),
                            OzerIcons.Battery,
                            HALF_FULL,
                        ),
                    ),
                ),
                "condition.battery.below",
                "condition.battery.above",
            ),
        ),
        OwnGroup(
            R.string.pick_group_phone,
            Own(
                PartTile(
                    TileLabel(R.string.pick_phone),
                    OzerIcons.Smartphone,
                    Opens.Options(
                        listOf(
                            phone(R.string.pick_now_locked, "locked", OzerIcons.Lock),
                            phone(R.string.pick_now_unlocked, "unlocked", OzerIcons.LockOpen),
                            phone(R.string.pick_now_screen_on, "screen_on", OzerIcons.Smartphone),
                            phone(R.string.pick_now_screen_off, "screen_off", OzerIcons.Smartphone),
                            phone(R.string.pick_now_call, "call", OzerIcons.Call),
                            phone(R.string.pick_now_music, "music", OzerIcons.Music),
                            phone(R.string.pick_now_dnd, "dnd", OzerIcons.DoNotDisturb),
                            phone(R.string.pick_now_airplane, "airplane", OzerIcons.Flight),
                            phone(R.string.pick_now_saver, "saver", OzerIcons.Battery),
                            phone(R.string.pick_now_wifi_on, "wifi_on", OzerIcons.Wifi),
                            phone(R.string.pick_now_wifi_off, "wifi_off", OzerIcons.Wifi),
                            phone(R.string.pick_now_bluetooth_on, "bluetooth_on", OzerIcons.Bluetooth),
                            phone(R.string.pick_now_bluetooth_off, "bluetooth_off", OzerIcons.Bluetooth),
                        ),
                    ),
                ),
                PHONE,
            ),
            Own(ringer(R.string.pick_ringer, OzerIcons.Volume, "condition.ringer"), "condition.ringer"),
            happens(R.string.pick_app_now, OzerIcons.Apps, Happening.APP_NOW),
            happens(R.string.pick_alert_now, OzerIcons.Notifications, Happening.ALERT_NOW),
        ),
    )

    private fun phone(@StringRes label: Int, now: String, icon: Int) = option(label, call(PHONE, "state" to now), icon)

    /** The three modes of the ringer, for the condition and for the action. */
    private fun ringer(@StringRes label: Int, icon: Int, tool: String) = PartTile(
        TileLabel(label),
        icon,
        Opens.Options(
            listOf(
                option(R.string.pick_silent, call(tool, "mode" to "silent"), OzerIcons.DoNotDisturb),
                option(R.string.pick_vibrate, call(tool, "mode" to "vibrate"), OzerIcons.Smartphone),
                option(R.string.pick_ring, call(tool, "mode" to "normal"), OzerIcons.Volume),
            ),
        ),
    )

    /** Arriving at a place; any other trigger of a place is of leaving it. */
    const val ARRIVE = "trigger.place.arrive"

    /** Being at a place now. */
    const val AT_PLACE = "condition.place"

    private const val PHONE = "condition.phone"
    private const val PLAYER = "media.control"
    private const val ALOUD = "notifications.aloud"
    private val HEARS = setOf("trigger.message", "trigger.alert")
    private const val MODE = "trigger.mode"
    private const val MUSIC = "trigger.music"
    private const val INSTALLS = "trigger.installs"
    private const val ALARM = "trigger.alarm"
    private const val DATE = "condition.date"
    private const val SCREEN = "trigger.screen.state"

    /** Triggers whose moments the app's own tiles offer already, in other words. */
    private val SAID_BY_OTHERS = setOf(
        "trigger.place.depart",
        "trigger.place.new",
        "trigger.place.toward",
        "condition.place.new",
        "trigger.charged",
        "trigger.battery.reach",
        "trigger.sleep",
        "trigger.shabbat.before",
        "trigger.shabbat.after",
        "trigger.shabbat.during",
    )

    /** Where one unplugs it to spare the battery. */
    private const val CHARGED_ENOUGH = 80
    private const val HALF_FULL = 50

    /** "הדלקה" and "כיבוי" of [tool]. */
    private fun switch(@StringRes label: Int, icon: Int, tool: String, vararg args: Pair<String, Any>) = PartTile(
        TileLabel(label),
        icon,
        Opens.Options(
            listOf(
                option(R.string.pick_turn_on, call(tool, *args, "state" to "on"), icon),
                option(R.string.pick_turn_off, call(tool, *args, "state" to "off"), icon),
            ),
        ),
    )

    /** How long, in [minutes]; the tool takes seconds. */
    private fun minutes(@StringRes label: Int, icon: Int, tool: String, vararg minutes: Int) = PartTile(
        TileLabel(label),
        icon,
        Opens.Options(
            minutes.map {
                val seconds = it * 60
                TileOption(
                    TileLabel(text = HebrewText.duration(seconds.toLong())),
                    call(tool, "duration" to seconds),
                    icon,
                )
            },
        ),
    )

    private fun written(@StringRes label: Int, icon: Int, what: Written) =
        PartTile(TileLabel(label), icon, Opens.Text(what))

    /**
     * The tiles of "מה לעשות?": what is done most, what has words of the user's in it ([Written]), and what is picked
     * from the phone and its apps. Wi-Fi and Bluetooth are with what opens: Android lets no app switch them by itself, so
     * they only open their panel. An intent is last, for whoever knows what it is.
     */
    val actions: List<TileGroup> = listOf(
        TileGroup(
            null,
            listOf(
                written(R.string.pick_reminder, OzerIcons.Reminder, Written.REMINDER),
                written(R.string.pick_message, OzerIcons.Chat, Written.MESSAGE),
                written(R.string.pick_call, OzerIcons.Call, Written.CALL),
                written(R.string.pick_navigate, OzerIcons.Navigation, Written.NAVIGATE),
                written(R.string.pick_music, OzerIcons.Music, Written.MUSIC),
                written(R.string.pick_note, OzerIcons.Note, Written.NOTE),
                PartTile(
                    TileLabel(R.string.pick_wait),
                    OzerIcons.Timer,
                    Opens.Length(WAIT, listOf(10, 30, 60, 5 * 60, 10 * 60, 30 * 60, 60 * 60), R.string.pick_wait_note),
                ),
                PartTile(
                    TileLabel(R.string.pick_timer),
                    OzerIcons.Timer,
                    Opens.Length("timer.set", listOf(3, 5, 10, 20, 30, 45, 60).map { it * 60 }),
                ),
                PartTile(TileLabel(R.string.pick_restore), OzerIcons.Undo, Opens.Part(call("steps.restore"))),
            ),
        ),
        TileGroup(
            R.string.pick_group_phone,
            listOf(
                ringer(R.string.pick_quiet, OzerIcons.DoNotDisturb, "ringer.set"),
                switch(R.string.pick_now_dnd, OzerIcons.DoNotDisturb, "dnd.set"),
                PartTile(
                    TileLabel(R.string.pick_player),
                    OzerIcons.Music,
                    Opens.Options(
                        listOf(
                            option(R.string.pick_player_pause, call(PLAYER, "command" to "pause"), OzerIcons.Music),
                            option(R.string.pick_player_play, call(PLAYER, "command" to "play"), OzerIcons.Music),
                            option(R.string.pick_player_next, call(PLAYER, "command" to "next"), OzerIcons.Music),
                        ),
                    ),
                ),
                PartTile(TileLabel(R.string.pick_volume), OzerIcons.Volume, Opens.Level("volume.set")),
                PartTile(TileLabel(R.string.pick_brightness), OzerIcons.Brightness, Opens.Level("brightness.set")),
                switch(R.string.automation_torch, OzerIcons.Torch, "torch.set"),
                written(R.string.pick_copy, OzerIcons.Copy, Written.COPY),
                PartTile(TileLabel(R.string.pick_buzz), OzerIcons.Smartphone, Opens.Part(PlanCall("phone.vibrate"))),
                switch(R.string.pick_rotation, OzerIcons.Smartphone, "rotation.set"),
                minutes(R.string.pick_timeout, OzerIcons.Smartphone, "screen.timeout", 1, 2, 5, 10, 30),
            ),
        ),
        TileGroup(
            R.string.pick_group_tell,
            listOf(
                written(R.string.pick_speak, OzerIcons.Speak, Written.SPEAK),
                written(R.string.pick_alert, OzerIcons.Notifications, Written.NOTIFY),
            ),
        ),
        TileGroup(
            R.string.pick_group_open,
            listOf(
                PartTile(TileLabel(R.string.pick_app), OzerIcons.Apps, Opens.Apps),
                PartTile(TileLabel(R.string.phone_settings), OzerIcons.Settings, Opens.Settings),
                switch(R.string.automation_wifi, OzerIcons.Wifi, "setting.switch", "setting" to "wifi"),
                switch(R.string.automation_bluetooth, OzerIcons.Bluetooth, "setting.switch", "setting" to "bluetooth"),
                PartTile(TileLabel(R.string.pick_intent), OzerIcons.Code, Opens.ByHand),
            ),
        ),
    )

    /** Before [actions] on the page of a personal action: the app's own ones. */
    private val ready = PartTile(TileLabel(R.string.pick_ready), OzerIcons.Bolt, Opens.Ready)

    /** Says the message that started the automation, and so only after one of [HEARS]. */
    private val aloud = PartTile(TileLabel(R.string.pick_aloud), OzerIcons.Speak, Opens.Part(PlanCall(ALOUD)))

    /** [actions] for an automation that [trigger] starts, and then the user's own that it can do too ([mine]). */
    fun actions(trigger: PlanCall?, mine: List<Action> = emptyList()): List<TileGroup> {
        val hears = trigger?.call in HEARS
        val own = mine.map { PartTile(TileLabel(text = it.label), OzerIcons.byName(it.icon), Opens.Mine(it)) }
        return actions.map {
            if (hears && it.title == R.string.pick_group_tell) it.copy(tiles = listOf(aloud) + it.tiles) else it
        } + listOfNotNull(TileGroup(R.string.pick_group_mine, own).takeIf { own.isNotEmpty() })
    }

    val actionsWithReady: List<TileGroup> =
        listOf(TileGroup(null, listOf(ready) + actions.first().tiles)) + actions.drop(1)

    /** What a tile of [actions] makes, as a step. */
    fun step(call: PlanCall): PlanStep = PlanStep(id = "", call = call.call, args = call.args)
}
