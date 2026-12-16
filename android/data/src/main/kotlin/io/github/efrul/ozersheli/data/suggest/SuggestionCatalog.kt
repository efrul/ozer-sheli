package io.github.efrul.ozersheli.data.suggest

import java.time.DayOfWeek
import java.time.LocalDateTime

/**
 * A built-in action and what the ranker knows about it before any history: a small [prior] (the order on a new
 * install), the tools whose use counts for it, and when in the day or week it tends to help.
 */
class CatalogEntry(
    val action: SuggestedAction,
    val prior: Double,
    val toolIds: Set<String>,
    /** Any phrasing of these tools does the same, so a phrasing learned from history replaces this action. */
    val replacedByLearned: Boolean = false,
    val contexts: List<TimeContext> = emptyList(),
)

/** A time window in which an action tends to help: local [hours] (start inclusive, may wrap midnight) and [days]. */
class TimeContext(
    val boost: Double,
    val text: String,
    val kind: SuggestionReason.Kind,
    val hours: IntRange? = null,
    val days: Set<DayOfWeek>? = null,
) {
    fun matches(time: LocalDateTime): Boolean {
        val hourOk = hours?.let { range ->
            val h = time.hour
            if (range.first <= range.last) h in range else h >= range.first || h <= range.last
        } ?: true
        val dayOk = days?.contains(time.dayOfWeek) ?: true
        return hourOk && dayOk
    }
}

/** The starter actions (docs/design/screens.md §1). Labels and texts are the UI copy, in Hebrew. */
object SuggestionCatalog {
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

    val entries: List<CatalogEntry> = listOf(
        CatalogEntry(
            SuggestedAction(NOTE, "פתק", "note", SuggestionRun.Type("פתק: "), SuggestionScreen.NEW_NOTE),
            prior = 0.50,
            toolIds = setOf("notes.create"),
        ),
        CatalogEntry(
            SuggestedAction(
                REMINDER,
                "תזכורת",
                "reminder",
                SuggestionRun.Type("תזכורת "),
                SuggestionScreen.NEW_REMINDER,
            ),
            prior = 0.48,
            toolIds = setOf("reminders.create"),
        ),
        CatalogEntry(
            SuggestedAction(TIMER, "טיימר", "timer", SuggestionRun.Type("טיימר ל")),
            prior = 0.46,
            toolIds = setOf("timer.set"),
        ),
        CatalogEntry(
            SuggestedAction(
                SHOPPING,
                "קניות",
                "cart",
                SuggestionRun.Say("מה ברשימת הקניות?"),
                SuggestionScreen.SHOPPING_LIST,
            ),
            prior = 0.44,
            toolIds = setOf("lists.show", "lists.add"),
            contexts = listOf(
                TimeContext(
                    boost = 0.6,
                    text = "לקראת סוף השבוע",
                    kind = SuggestionReason.Kind.DAY_OF_WEEK,
                    days = setOf(DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
                ),
            ),
        ),
        CatalogEntry(
            SuggestedAction(TORCH, "פנס", "torch", SuggestionRun.Say("להדליק את הפנס")),
            prior = 0.42,
            toolIds = setOf("torch.set"),
            replacedByLearned = true,
            contexts = listOf(
                TimeContext(0.5, "שעות החשכה", SuggestionReason.Kind.TIME_OF_DAY, hours = 19..5),
            ),
        ),
        CatalogEntry(
            SuggestedAction(BATTERY, "סוללה", "battery", SuggestionRun.Say("כמה סוללה נשארה?")),
            prior = 0.40,
            toolIds = setOf("battery.status"),
            replacedByLearned = true,
        ),
        CatalogEntry(
            SuggestedAction(AGENDA, "סדר היום", "agenda", SuggestionRun.Say("מה יש לי לעשות היום?")),
            prior = 0.38,
            toolIds = setOf("reminders.list"),
            replacedByLearned = true,
            contexts = listOf(
                TimeContext(0.8, "שעות הבוקר", SuggestionReason.Kind.TIME_OF_DAY, hours = 5..10),
            ),
        ),
        CatalogEntry(
            SuggestedAction(ALARM, "שעון מעורר", "alarm", SuggestionRun.Type("שעון מעורר ל")),
            prior = 0.36,
            toolIds = setOf("alarm.set", "alarms.show"),
            contexts = listOf(
                TimeContext(0.5, "שעות הערב", SuggestionReason.Kind.TIME_OF_DAY, hours = 20..23),
            ),
        ),
        CatalogEntry(
            SuggestedAction(MEDIA, "מוזיקה", "music", SuggestionRun.Say("המשך לנגן")),
            prior = 0.20,
            toolIds = setOf("media.control"),
            replacedByLearned = true,
        ),
        CatalogEntry(
            SuggestedAction(SHABBAT, "זמני שבת", "candle", SuggestionRun.Say("מתי כניסת שבת?")),
            prior = 0.18,
            toolIds = setOf("zmanim.get", "hebcal.parsha"),
            contexts = listOf(
                TimeContext(
                    boost = 0.9,
                    text = "היום יום שישי",
                    kind = SuggestionReason.Kind.DAY_OF_WEEK,
                    days = setOf(DayOfWeek.FRIDAY),
                ),
            ),
        ),
    )

    /** The reminder to light candles, offered only while candle lighting is a few hours away. */
    fun candlesAction(reminderTime: String): SuggestedAction = SuggestedAction(
        id = CANDLES,
        label = "תזכורת לנרות",
        icon = "candle",
        run = SuggestionRun.Say("תזכורת להדליק נרות ב-$reminderTime"),
    )
}
