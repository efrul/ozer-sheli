package io.github.efrul.ozersheli.designsystem.icon

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.efrul.ozersheli.designsystem.R

/** The hue of a drawn icon: the ground goes from [light] to [deep]. Things of one kind have one hue. */
enum class IconHue(@param:ColorRes val light: Int, @param:ColorRes val deep: Int) {
    ASSISTANT(R.color.icon_assistant_light, R.color.icon_assistant_deep),
    NOTES(R.color.icon_notes_light, R.color.icon_notes_deep),
    LISTS(R.color.icon_lists_light, R.color.icon_lists_deep),
    CALENDAR(R.color.icon_calendar_light, R.color.icon_calendar_deep),
    SKY(R.color.icon_sky_light, R.color.icon_sky_deep),
    REMINDERS(R.color.icon_reminders_light, R.color.icon_reminders_deep),
    TIME(R.color.icon_time_light, R.color.icon_time_deep),
    AUTOMATION(R.color.icon_automation_light, R.color.icon_automation_deep),
    LIGHT(R.color.icon_light_light, R.color.icon_light_deep),
    MUSIC(R.color.icon_music_light, R.color.icon_music_deep),
    PHONE(R.color.icon_phone_light, R.color.icon_phone_deep),
}

/**
 * The drawn icons (docs/design/README.md §4): what an icon on the phone's home screen looks like, and what the user
 * chooses from for an action or an automation. Each is a Material Symbol in a hue of its kind, its inside filled softly,
 * on a light ground.
 *
 * @property symbol the same symbol as the app's screens draw it, in one colour ([OzerIcons]).
 * @property picture the drawing alone, 108 by 108 with what is seen in the middle 72, as an adaptive icon has it.
 * @property icon the whole icon, for the launcher.
 * @property label what it shows, for screen readers.
 */
enum class ShortcutIcon(
    @param:DrawableRes val symbol: Int,
    @param:DrawableRes val picture: Int,
    @param:DrawableRes val icon: Int,
    val hue: IconHue,
    @param:StringRes val label: Int,
) {
    LISTEN(
        OzerIcons.Mic,
        R.drawable.ic_shortcut_listen_foreground,
        R.mipmap.ic_shortcut_listen,
        IconHue.ASSISTANT,
        R.string.icon_listen,
    ),
    TYPE(
        OzerIcons.Keyboard,
        R.drawable.ic_shortcut_type_foreground,
        R.mipmap.ic_shortcut_type,
        IconHue.ASSISTANT,
        R.string.icon_type,
    ),
    CREATE(
        OzerIcons.Create,
        R.drawable.ic_shortcut_create_foreground,
        R.mipmap.ic_shortcut_create,
        IconHue.ASSISTANT,
        R.string.icon_create,
    ),
    ASSISTANT(
        OzerIcons.Wand,
        R.drawable.ic_shortcut_assistant_foreground,
        R.mipmap.ic_shortcut_assistant,
        IconHue.ASSISTANT,
        R.string.icon_assistant,
    ),
    IDEAS(
        OzerIcons.Lightbulb,
        R.drawable.ic_shortcut_ideas_foreground,
        R.mipmap.ic_shortcut_ideas,
        IconHue.ASSISTANT,
        R.string.icon_ideas,
    ),
    NOTES(
        OzerIcons.Note,
        R.drawable.ic_shortcut_notes_foreground,
        R.mipmap.ic_shortcut_notes,
        IconHue.NOTES,
        R.string.icon_notes,
    ),
    NOTE(
        OzerIcons.NoteAdd,
        R.drawable.ic_shortcut_note_foreground,
        R.mipmap.ic_shortcut_note,
        IconHue.NOTES,
        R.string.icon_note,
    ),
    DICTATE(
        OzerIcons.Dictate,
        R.drawable.ic_shortcut_dictate_foreground,
        R.mipmap.ic_shortcut_dictate,
        IconHue.NOTES,
        R.string.icon_dictate,
    ),
    LISTS(
        OzerIcons.Checklist,
        R.drawable.ic_shortcut_lists_foreground,
        R.mipmap.ic_shortcut_lists,
        IconHue.LISTS,
        R.string.icon_lists,
    ),
    SHOPPING(
        OzerIcons.Cart,
        R.drawable.ic_shortcut_shopping_foreground,
        R.mipmap.ic_shortcut_shopping,
        IconHue.LISTS,
        R.string.icon_shopping,
    ),
    CALENDAR(
        OzerIcons.Month,
        R.drawable.ic_shortcut_calendar_foreground,
        R.mipmap.ic_shortcut_calendar,
        IconHue.CALENDAR,
        R.string.icon_calendar,
    ),
    EVENT(
        OzerIcons.EventAdd,
        R.drawable.ic_shortcut_event_foreground,
        R.mipmap.ic_shortcut_event,
        IconHue.CALENDAR,
        R.string.icon_event,
    ),
    AGENDA(
        OzerIcons.Agenda,
        R.drawable.ic_shortcut_agenda_foreground,
        R.mipmap.ic_shortcut_agenda,
        IconHue.CALENDAR,
        R.string.icon_agenda,
    ),
    ZMANIM(
        OzerIcons.Twilight,
        R.drawable.ic_shortcut_zmanim_foreground,
        R.mipmap.ic_shortcut_zmanim,
        IconHue.SKY,
        R.string.icon_zmanim,
    ),
    CANDLE(
        OzerIcons.Candle,
        R.drawable.ic_shortcut_candle_foreground,
        R.mipmap.ic_shortcut_candle,
        IconHue.SKY,
        R.string.icon_candle,
    ),
    REMINDERS(
        OzerIcons.Reminder,
        R.drawable.ic_shortcut_reminders_foreground,
        R.mipmap.ic_shortcut_reminders,
        IconHue.REMINDERS,
        R.string.icon_reminders,
    ),
    REMINDER(
        OzerIcons.ReminderAdd,
        R.drawable.ic_shortcut_reminder_foreground,
        R.mipmap.ic_shortcut_reminder,
        IconHue.REMINDERS,
        R.string.icon_reminder,
    ),
    ALARM(
        OzerIcons.Alarm,
        R.drawable.ic_shortcut_alarm_foreground,
        R.mipmap.ic_shortcut_alarm,
        IconHue.REMINDERS,
        R.string.icon_alarm,
    ),
    TIMER(
        OzerIcons.Timer,
        R.drawable.ic_shortcut_timer_foreground,
        R.mipmap.ic_shortcut_timer,
        IconHue.TIME,
        R.string.icon_timer,
    ),
    STOPWATCH(
        OzerIcons.Stopwatch,
        R.drawable.ic_shortcut_stopwatch_foreground,
        R.mipmap.ic_shortcut_stopwatch,
        IconHue.TIME,
        R.string.icon_stopwatch,
    ),
    AUTOMATION(
        OzerIcons.Bolt,
        R.drawable.ic_shortcut_automation_foreground,
        R.mipmap.ic_shortcut_automation,
        IconHue.AUTOMATION,
        R.string.icon_automation,
    ),
    HISTORY(
        OzerIcons.History,
        R.drawable.ic_shortcut_history_foreground,
        R.mipmap.ic_shortcut_history,
        IconHue.AUTOMATION,
        R.string.icon_history,
    ),
    TORCH(
        OzerIcons.Torch,
        R.drawable.ic_shortcut_torch_foreground,
        R.mipmap.ic_shortcut_torch,
        IconHue.LIGHT,
        R.string.icon_torch,
    ),
    CALL(
        OzerIcons.Call,
        R.drawable.ic_shortcut_call_foreground,
        R.mipmap.ic_shortcut_call,
        IconHue.LISTS,
        R.string.icon_call,
    ),
    MUSIC(
        OzerIcons.Music,
        R.drawable.ic_shortcut_music_foreground,
        R.mipmap.ic_shortcut_music,
        IconHue.MUSIC,
        R.string.icon_music,
    ),
    PLAY(
        OzerIcons.PlayCircle,
        R.drawable.ic_shortcut_play_foreground,
        R.mipmap.ic_shortcut_play,
        IconHue.MUSIC,
        R.string.icon_play,
    ),
    WIFI(
        OzerIcons.Wifi,
        R.drawable.ic_shortcut_wifi_foreground,
        R.mipmap.ic_shortcut_wifi,
        IconHue.PHONE,
        R.string.icon_wifi,
    ),
    BLUETOOTH(
        OzerIcons.Bluetooth,
        R.drawable.ic_shortcut_bluetooth_foreground,
        R.mipmap.ic_shortcut_bluetooth,
        IconHue.PHONE,
        R.string.icon_bluetooth,
    ),
    AIRPLANE(
        OzerIcons.Flight,
        R.drawable.ic_shortcut_airplane_foreground,
        R.mipmap.ic_shortcut_airplane,
        IconHue.PHONE,
        R.string.icon_airplane,
    ),
    BATTERY(
        OzerIcons.Battery,
        R.drawable.ic_shortcut_battery_foreground,
        R.mipmap.ic_shortcut_battery,
        IconHue.LISTS,
        R.string.icon_battery,
    ),
    SETTINGS(
        OzerIcons.Settings,
        R.drawable.ic_shortcut_settings_foreground,
        R.mipmap.ic_shortcut_settings,
        IconHue.PHONE,
        R.string.icon_settings,
    ),
    HOME(
        OzerIcons.Home,
        R.drawable.ic_shortcut_home_foreground,
        R.mipmap.ic_shortcut_home,
        IconHue.SKY,
        R.string.icon_home,
    ),
    WORK(
        OzerIcons.Work,
        R.drawable.ic_shortcut_work_foreground,
        R.mipmap.ic_shortcut_work,
        IconHue.NOTES,
        R.string.icon_work,
    ),
    SCHOOL(
        OzerIcons.Learn,
        R.drawable.ic_shortcut_school_foreground,
        R.mipmap.ic_shortcut_school,
        IconHue.CALENDAR,
        R.string.icon_school,
    ),
    SYNAGOGUE(
        OzerIcons.Synagogue,
        R.drawable.ic_shortcut_synagogue_foreground,
        R.mipmap.ic_shortcut_synagogue,
        IconHue.CALENDAR,
        R.string.icon_synagogue,
    ),
    BOOK(
        OzerIcons.Book,
        R.drawable.ic_shortcut_book_foreground,
        R.mipmap.ic_shortcut_book,
        IconHue.NOTES,
        R.string.icon_book,
    ),
    MOON(
        OzerIcons.Moon,
        R.drawable.ic_shortcut_moon_foreground,
        R.mipmap.ic_shortcut_moon,
        IconHue.ASSISTANT,
        R.string.icon_moon,
    ),
    SUN(
        OzerIcons.Sun,
        R.drawable.ic_shortcut_sun_foreground,
        R.mipmap.ic_shortcut_sun,
        IconHue.LIGHT,
        R.string.icon_sun,
    ),
    COFFEE(
        OzerIcons.Coffee,
        R.drawable.ic_shortcut_coffee_foreground,
        R.mipmap.ic_shortcut_coffee,
        IconHue.NOTES,
        R.string.icon_coffee,
    ),
    FOOD(
        OzerIcons.Food,
        R.drawable.ic_shortcut_food_foreground,
        R.mipmap.ic_shortcut_food,
        IconHue.SKY,
        R.string.icon_food,
    ),
    MEDICINE(
        OzerIcons.Medicine,
        R.drawable.ic_shortcut_medicine_foreground,
        R.mipmap.ic_shortcut_medicine,
        IconHue.REMINDERS,
        R.string.icon_medicine,
    ),
    SPORT(
        OzerIcons.Sport,
        R.drawable.ic_shortcut_sport_foreground,
        R.mipmap.ic_shortcut_sport,
        IconHue.TIME,
        R.string.icon_sport,
    ),
    HEART(
        OzerIcons.Heart,
        R.drawable.ic_shortcut_heart_foreground,
        R.mipmap.ic_shortcut_heart,
        IconHue.MUSIC,
        R.string.icon_heart,
    ),
    STAR(
        OzerIcons.Star,
        R.drawable.ic_shortcut_star_foreground,
        R.mipmap.ic_shortcut_star,
        IconHue.LIGHT,
        R.string.icon_star,
    ),
    CHILD(
        OzerIcons.Child,
        R.drawable.ic_shortcut_child_foreground,
        R.mipmap.ic_shortcut_child,
        IconHue.SKY,
        R.string.icon_child,
    ),
    PETS(
        OzerIcons.Pets,
        R.drawable.ic_shortcut_pets_foreground,
        R.mipmap.ic_shortcut_pets,
        IconHue.NOTES,
        R.string.icon_pets,
    ),
    LAUNDRY(
        OzerIcons.Laundry,
        R.drawable.ic_shortcut_laundry_foreground,
        R.mipmap.ic_shortcut_laundry,
        IconHue.PHONE,
        R.string.icon_laundry,
    ),
    CAR(
        OzerIcons.Car,
        R.drawable.ic_shortcut_car_foreground,
        R.mipmap.ic_shortcut_car,
        IconHue.REMINDERS,
        R.string.icon_car,
    ),
    BUS(
        OzerIcons.Bus,
        R.drawable.ic_shortcut_bus_foreground,
        R.mipmap.ic_shortcut_bus,
        IconHue.LISTS,
        R.string.icon_bus,
    ),
    WALK(
        OzerIcons.Walk,
        R.drawable.ic_shortcut_walk_foreground,
        R.mipmap.ic_shortcut_walk,
        IconHue.TIME,
        R.string.icon_walk,
    ),
    PLACE(
        OzerIcons.Place,
        R.drawable.ic_shortcut_place_foreground,
        R.mipmap.ic_shortcut_place,
        IconHue.REMINDERS,
        R.string.icon_place,
    ),
    NAVIGATE(
        OzerIcons.Navigation,
        R.drawable.ic_shortcut_navigate_foreground,
        R.mipmap.ic_shortcut_navigate,
        IconHue.ASSISTANT,
        R.string.icon_navigate,
    ),
    MESSAGE(
        OzerIcons.Chat,
        R.drawable.ic_shortcut_message_foreground,
        R.mipmap.ic_shortcut_message,
        IconHue.LISTS,
        R.string.icon_message,
    ),
    MAIL(
        OzerIcons.Mail,
        R.drawable.ic_shortcut_mail_foreground,
        R.mipmap.ic_shortcut_mail,
        IconHue.REMINDERS,
        R.string.icon_mail,
    ),
    CAMERA(
        OzerIcons.Camera,
        R.drawable.ic_shortcut_camera_foreground,
        R.mipmap.ic_shortcut_camera,
        IconHue.AUTOMATION,
        R.string.icon_camera,
    ),
    HEADPHONES(
        OzerIcons.Headphones,
        R.drawable.ic_shortcut_headphones_foreground,
        R.mipmap.ic_shortcut_headphones,
        IconHue.AUTOMATION,
        R.string.icon_headphones,
    ),
    SILENT(
        OzerIcons.Silent,
        R.drawable.ic_shortcut_silent_foreground,
        R.mipmap.ic_shortcut_silent,
        IconHue.AUTOMATION,
        R.string.icon_silent,
    ),
    QUIET(
        OzerIcons.DoNotDisturb,
        R.drawable.ic_shortcut_quiet_foreground,
        R.mipmap.ic_shortcut_quiet,
        IconHue.REMINDERS,
        R.string.icon_quiet,
    ),
    LOCK(
        OzerIcons.Lock,
        R.drawable.ic_shortcut_lock_foreground,
        R.mipmap.ic_shortcut_lock,
        IconHue.TIME,
        R.string.icon_lock,
    ),
    KEY(
        OzerIcons.Key,
        R.drawable.ic_shortcut_key_foreground,
        R.mipmap.ic_shortcut_key,
        IconHue.LIGHT,
        R.string.icon_key,
    ),
    MONEY(
        OzerIcons.Money,
        R.drawable.ic_shortcut_money_foreground,
        R.mipmap.ic_shortcut_money,
        IconHue.LISTS,
        R.string.icon_money,
    ),
    GIFT(
        OzerIcons.Gift,
        R.drawable.ic_shortcut_gift_foreground,
        R.mipmap.ic_shortcut_gift,
        IconHue.MUSIC,
        R.string.icon_gift,
    ),
    TV(
        OzerIcons.Tv,
        R.drawable.ic_shortcut_tv_foreground,
        R.mipmap.ic_shortcut_tv,
        IconHue.PHONE,
        R.string.icon_tv,
    ),
    WEB(
        OzerIcons.Web,
        R.drawable.ic_shortcut_web_foreground,
        R.mipmap.ic_shortcut_web,
        IconHue.PHONE,
        R.string.icon_web,
    ),
    ;

    /** What a saved action keeps. It never changes once shipped. */
    val id: String = name.lowercase()

    companion object {
        /** Names that saved actions, the catalog and tools have for some of them. */
        private val OTHER_NAMES = mapOf(
            "app" to ASSISTANT,
            "cart" to SHOPPING,
            "list" to LISTS,
            "mic" to DICTATE,
            "lightbulb" to IDEAS,
            "phone" to CALL,
            "automations" to AUTOMATION,
            "alarms" to ALARM,
            "timers" to TIMER,
        )

        private val byId = entries.associateBy { it.id }

        /** The icon [name] of a saved action, or of a tool id ("notes.create": the part before the dot); null if none. */
        fun byName(name: String?): ShortcutIcon? = name?.substringBefore('.')?.let { byId[it] ?: OTHER_NAMES[it] }
    }
}
