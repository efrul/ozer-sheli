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
    val media = Action(MEDIA, "מוזיקה", "music", ActionDoes.Say("המשך לנגן"))

    /** Until the zmanim screen (U23) it asks, and the card answers. */
    val shabbat = Action(SHABBAT, "זמני שבת", "candle", ActionDoes.Say("מתי כניסת שבת?"))

    val wifi = Action(WIFI, "וויפי", "wifi", ActionDoes.Toggle(Switch.WIFI))
    val bluetooth = Action(BLUETOOTH, "בלוטות׳", "bluetooth", ActionDoes.Toggle(Switch.BLUETOOTH))
    val airplane = Action(AIRPLANE, "מצב טיסה", "airplane", ActionDoes.Toggle(Switch.AIRPLANE))

    val notes = Action(NOTES, "פתקים", "note", ActionDoes.OpenScreen(AppScreen.NOTES))
    val reminders = Action(REMINDERS, "תזכורות", "reminder", ActionDoes.OpenScreen(AppScreen.REMINDERS))
    val lists = Action(LISTS, "רשימות", "list", ActionDoes.OpenScreen(AppScreen.LISTS))
    val automations = Action(AUTOMATIONS, "אוטומציות", "automation", ActionDoes.OpenScreen(AppScreen.AUTOMATIONS))
    val history = Action(HISTORY, "היסטוריה", "history", ActionDoes.OpenScreen(AppScreen.HISTORY))

    /** They listen for one tool (U35): what is said is the note, the contact or the song, and nothing else. */
    val dictate = Action(DICTATE, "הכתבה", "mic", ActionDoes.Listen("notes.create"))
    val dial = Action(DIAL, "חיוג", "call", ActionDoes.Listen("phone.call"))
    val song = Action(SONG, "שיר", "music", ActionDoes.Listen("music.play"))

    /** Every action of the app, for an editor to pick from and for an id to be found by. */
    val all: List<Action> = listOf(
        note, reminder, timer, shopping, torch, battery, agenda, alarm, media, shabbat,
        wifi, bluetooth, airplane, notes, reminders, lists, automations, history, dictate, dial, song,
    )

    private val byId = all.associateBy { it.id }

    /** The app's action [id], or null (a learned or a personal action, or one this version does not have). */
    fun find(id: String): Action? = byId[id]

    /** The reminder to light candles, offered only while candle lighting is a few hours away. */
    fun candles(reminderTime: String): Action =
        Action(CANDLES, "תזכורת לנרות", "candle", ActionDoes.Say("תזכורת להדליק נרות ב-$reminderTime"))
}
