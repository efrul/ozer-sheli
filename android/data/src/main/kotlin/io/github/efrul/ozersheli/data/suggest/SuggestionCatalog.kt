package io.github.efrul.ozersheli.data.suggest

import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import java.time.DayOfWeek
import java.time.LocalDateTime

/**
 * A built-in action and what the ranker knows about it before any history: a small [prior] (the order on a new
 * install), the tools whose use counts for it, and when in the day or week it tends to help.
 */
class CatalogEntry(
    val action: Action,
    val prior: Double,
    val toolIds: Set<String>,
    /** Any phrasing of these tools does the same, so a phrasing learned from history replaces this action. */
    val replacedByLearned: Boolean = false,
    /**
     * The action does what these tools do without words (a switch, a screen): a request to them said again and again
     * counts as a use of this action, and is not learned as an action of its own.
     */
    val absorbsLearned: Boolean = false,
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

/**
 * What the ranker knows of the starter actions (docs/design/screens.md §1) before any history. The actions themselves
 * are in [ActionCatalog]; their ids, and so what was pinned, are the same as before 0.5.
 */
object SuggestionCatalog {
    val entries: List<CatalogEntry> = listOf(
        CatalogEntry(ActionCatalog.note, prior = 0.50, toolIds = setOf("notes.create")),
        CatalogEntry(ActionCatalog.reminder, prior = 0.48, toolIds = setOf("reminders.create")),
        CatalogEntry(ActionCatalog.timer, prior = 0.46, toolIds = setOf("timer.set")),
        CatalogEntry(
            ActionCatalog.shopping,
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
        // A tap switches it over, so "תדליק את הפנס" said again and again counts for this tile instead of a new one.
        CatalogEntry(
            ActionCatalog.torch,
            prior = 0.42,
            toolIds = setOf("torch.set", "torch.toggle"),
            absorbsLearned = true,
            contexts = listOf(
                TimeContext(0.5, "שעות החשכה", SuggestionReason.Kind.TIME_OF_DAY, hours = 19..5),
            ),
        ),
        CatalogEntry(
            ActionCatalog.battery,
            prior = 0.40,
            toolIds = setOf("battery.status"),
            replacedByLearned = true,
        ),
        CatalogEntry(
            ActionCatalog.agenda,
            prior = 0.38,
            // "מה יש לי היום" is answered by the day's agenda, and "אילו תזכורות יש" by the reminders alone.
            toolIds = setOf("calendar.events", "reminders.list"),
            replacedByLearned = true,
            contexts = listOf(
                TimeContext(0.8, "שעות הבוקר", SuggestionReason.Kind.TIME_OF_DAY, hours = 5..10),
            ),
        ),
        CatalogEntry(
            ActionCatalog.alarm,
            prior = 0.36,
            toolIds = setOf("alarm.set", "alarms.show"),
            contexts = listOf(
                TimeContext(0.5, "שעות הערב", SuggestionReason.Kind.TIME_OF_DAY, hours = 20..23),
            ),
        ),
        CatalogEntry(ActionCatalog.media, prior = 0.20, toolIds = setOf("media.control"), replacedByLearned = true),
        CatalogEntry(
            ActionCatalog.shabbat,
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
}
