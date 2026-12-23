package io.github.efrul.ozersheli.data.action

/**
 * The app's own actions (ADR-0019, "מאיפה באות הפעולות"): its screens, its switches and the starters of "הצעות חכמות".
 * Labels and texts are the UI copy, in Hebrew. An id never changes once shipped: pins, widgets and shortcuts keep it,
 * and before 0.5 the same ids named the suggested actions (`SuggestedAction`), so what was pinned stays pinned.
 */
object ActionCatalog {
    const val AGENDA = "agenda"
    const val ALARM = "alarm"
    const val BATTERY = "battery"
    const val CANDLES = "candles"
    const val MEDIA = "media"
    const val NOTE = "note"
    const val REMINDER = "reminder"
    const val SHABBAT = "shabbat"
    const val SHOPPING = "shopping"
    const val TIMER = "timer"
    const val TORCH = "torch"
    const val WIFI = "wifi"
    const val BLUETOOTH = "bluetooth"
    const val AIRPLANE = "airplane"
    const val NOTES = "notes"
    const val REMINDERS = "reminders"
    const val LISTS = "lists"
    const val AUTOMATIONS = "automations"
    const val HISTORY = "history"
    const val ZMANIM = "zmanim"
    const val CALENDAR = "calendar"
    const val STOPWATCH = "stopwatch"
    const val DICTATE = "dictate"
    const val DIAL = "dial"
    const val SONG = "song"

    val note = Action(NOTE, "פתק", "note", ActionDoes.OpenScreen(AppScreen.NEW_NOTE))
    val reminder = Action(REMINDER, "תזכורת", "reminder", ActionDoes.OpenScreen(AppScreen.NEW_REMINDER))
    val timer = Action(TIMER, "טיימר", "timer", ActionDoes.Type("טיימר ל"))
    val shopping = Action(SHOPPING, "קניות", "cart", ActionDoes.OpenScreen(AppScreen.SHOPPING_LIST))
    val torch = Action(TORCH, "פנס", "torch", ActionDoes.Toggle(Switch.TORCH))
    val battery = Action(BATTERY, "סוללה", "battery", ActionDoes.Say("כמה סוללה נשארה?"))
    val agenda = Action(AGENDA, "סדר היום", "agenda", ActionDoes.Say("מה יש לי לעשות היום?"))
    val alarm = Action(ALARM, "שעון מעורר", "alarm", ActionDoes.Type("שעון מעורר ל"))
    val media = Action(MEDIA, "מוזיקה", "play", ActionDoes.Say("המשך לנגן"))

    /** The zmanim screen (U23), which shows the coming candle lighting too. */
    val shabbat = Action(SHABBAT, "זמני שבת", "candle", ActionDoes.OpenScreen(AppScreen.ZMANIM))

    /** The zmanim of the day (U23). */
    val zmanim = Action(ZMANIM, "זמני היום", "zmanim", ActionDoes.OpenScreen(AppScreen.ZMANIM))
    val stopwatch = Action(STOPWATCH, "סטופר", "stopwatch", ActionDoes.OpenScreen(AppScreen.STOPWATCH))

    val wifi = Action(WIFI, "וויפי", "wifi", ActionDoes.Toggle(Switch.WIFI))
    val bluetooth = Action(BLUETOOTH, "בלוטות׳", "bluetooth", ActionDoes.Toggle(Switch.BLUETOOTH))
    val airplane = Action(AIRPLANE, "מצב טיסה", "airplane", ActionDoes.Toggle(Switch.AIRPLANE))

    val notes = Action(NOTES, "פתקים", "notes", ActionDoes.OpenScreen(AppScreen.NOTES))
    val reminders = Action(REMINDERS, "תזכורות", "reminders", ActionDoes.OpenScreen(AppScreen.REMINDERS))
    val lists = Action(LISTS, "רשימות", "list", ActionDoes.OpenScreen(AppScreen.LISTS))
    val automations = Action(AUTOMATIONS, "אוטומציות", "automation", ActionDoes.OpenScreen(AppScreen.AUTOMATIONS))
    val history = Action(HISTORY, "היסטוריה", "history", ActionDoes.OpenScreen(AppScreen.HISTORY))
    val calendar = Action(CALENDAR, "יומן", "calendar", ActionDoes.OpenScreen(AppScreen.CALENDAR))

    /** They listen for one tool (U35): what is said is the note, the contact or the song, and nothing else. */
    val dictate = Action(DICTATE, "הכתבה", "dictate", ActionDoes.Listen("notes.create"))
    val dial = Action(DIAL, "חיוג", "call", ActionDoes.Listen("phone.call"))
    val song = Action(SONG, "שיר", "music", ActionDoes.Listen("music.play"))

    /** Every action of the app, for an editor to pick from and for an id to be found by. */
    val all: List<Action> = listOf(
        note, reminder, timer, shopping, torch, battery, agenda, alarm, media, shabbat, zmanim, stopwatch,
        wifi, bluetooth, airplane, notes, reminders, lists, automations, history, calendar, dictate, dial, song,
    )

    /**
     * "גישה מהירה" until the user chooses (docs/design/screens.md §17): the tiles of the sketch `home-next` that the app
     * has. "שקט לשעה" comes with personal actions and "בסיום" (U17, U42).
     */
    val QUICK_DEFAULT: List<String> = listOf(TORCH, BLUETOOTH, NOTE, ZMANIM, STOPWATCH, REMINDER)

    /** How many actions "גישה מהירה" holds. */
    const val QUICK_MAX = 8

    private val byId = all.associateBy { it.id }

    /** The app's action [id], or null (a learned or a personal action, or one this version does not have). */
    fun find(id: String): Action? = byId[id]

    /** The reminder to light candles, offered only while candle lighting is a few hours away. */
    fun candles(reminderTime: String): Action =
        Action(CANDLES, "תזכורת לנרות", "candle", ActionDoes.Say("תזכורת להדליק נרות ב-$reminderTime"))
}
