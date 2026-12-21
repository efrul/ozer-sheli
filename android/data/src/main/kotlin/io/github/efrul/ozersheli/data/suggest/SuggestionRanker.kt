package io.github.efrul.ozersheli.data.suggest

import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.data.repo.HebrewText
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Ranks suggested actions on the device (docs/design/screens.md §1, "הצעות חכמות"). The score of an action adds up:
 *
 * - a small prior from [SuggestionCatalog] (the order on a new install) and the time windows where it tends to help;
 * - frecency: every use in the last 60 days counts, halving every 14 days;
 * - habits: the share of uses near this hour and on this weekday, above what chance would give;
 * - [SuggestionSignals]: charging, headphones, a reminder due soon, no alarm for the morning, candle lighting.
 *
 * Pinned actions come first, in the order they were pinned. Requests that were said again and again (two times or
 * more) become actions of their own ("התקשר לאמא"), unless their tool creates or sends something new each time.
 * Pure and deterministic: the same history, pins, signals and time always give the same list.
 *
 * [labeler] names an action learned from history: the app passes the NLU's neutral names ("תתקשר לאמא" → "להתקשר
 * לאמא", docs/design/screens.md §1); by default the request as it was said.
 */
class SuggestionRanker(
    private val catalog: List<CatalogEntry> = SuggestionCatalog.entries,
    private val labeler: (String) -> String = { it },
) {
    /**
     * The name of suggestion [id] when it is not ranked, for the list of hidden ones: an action of the catalog, one of
     * [personal], or one learned from history. Null for an id this version does not know.
     */
    fun labelOf(id: String, personal: List<Action> = emptyList()): String? =
        catalog.firstOrNull { it.action.id == id }?.action?.label
            ?: personal.firstOrNull { it.id == id }?.label
            ?: ActionCatalog.find(id)?.label
            ?: ActionCatalog.candles("").label.takeIf { id == ActionCatalog.CANDLES }
            ?: id.takeIf { it.startsWith(LEARNED_PREFIX) }?.let { labeler(it.removePrefix(LEARNED_PREFIX)) }

    private val bySayText: Map<String, CatalogEntry> = catalog
        .mapNotNull { entry ->
            (entry.action.does as? ActionDoes.Say)?.let { HebrewText.normalize(it.text) to entry }
        }
        .toMap()
    private val byTool: Map<String, CatalogEntry> = buildMap {
        catalog.forEach { entry -> entry.toolIds.forEach { tool -> if (tool !in this) put(tool, entry) } }
    }

    fun rank(
        now: Instant,
        zone: ZoneId,
        history: List<HistoryEntry>,
        pinned: List<String> = emptyList(),
        signals: SuggestionSignals = SuggestionSignals(),
        /** The user's own actions: a pinned one is ranked first, as any pin; the others are not suggested yet. */
        personal: List<Action> = emptyList(),
    ): List<RankedSuggestion> {
        val local = LocalDateTime.ofInstant(now, zone)
        val uses = usesFrom(history, now)
        val builtInUses = mutableMapOf<String, MutableList<Use>>()
        val phrases = linkedMapOf<String, MutableList<Use>>()
        fun credit(entry: CatalogEntry?, use: Use) {
            if (entry != null) builtInUses.getOrPut(entry.action.id) { mutableListOf() } += use
        }
        for (use in uses) {
            val builtIn = bySayText[use.key]
            when {
                builtIn != null -> credit(builtIn, use)

                use.ownRequest && learnable(use) && !absorbed(use) -> phrases.getOrPut(use.key) { mutableListOf() } +=
                    use

                else -> credit(use.toolId?.let(byTool::get), use)
            }
        }

        val candidates = mutableListOf<Candidate>()
        val learnedTools = mutableSetOf<String>()
        for ((key, list) in phrases) {
            if (list.size < MIN_LEARNED_USES) {
                list.forEach { credit(it.toolId?.let(byTool::get), it) }
                continue
            }
            val tool = list.groupingBy { it.toolId.orEmpty() }.eachCount().entries
                .maxWith(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).key
            learnedTools += tool
            val latest = list.last()
            val action = Action(
                id = LEARNED_PREFIX + key,
                label = labeler(latest.text.trimEnd('?', '!', '.', ',', ' ')),
                icon = tool,
                does = ActionDoes.Say(latest.text),
            )
            candidates += Candidate(action, prior = 0.0, tools = setOf(tool), uses = list, order = catalog.size)
        }
        catalog.forEachIndexed { index, entry ->
            val replaced = entry.replacedByLearned && entry.toolIds.any { it in learnedTools }
            if (!replaced || entry.action.id in pinned) {
                candidates += Candidate(
                    action = entry.action,
                    prior = entry.prior,
                    tools = entry.toolIds,
                    uses = builtInUses[entry.action.id].orEmpty(),
                    order = index,
                    contexts = entry.contexts,
                )
            }
        }
        candlesCandidate(now, zone, signals)?.let(candidates::add)
        val own = personal.associateBy { it.id }
        for (id in pinned) {
            val mine = own[id]
            if (mine != null && candidates.none { it.action.id == id }) {
                candidates += Candidate(mine, prior = 0.0, tools = emptySet(), uses = emptyList(), order = catalog.size)
                continue
            }
            if (candidates.none { it.action.id == id } && id.startsWith(LEARNED_PREFIX)) {
                val text = id.removePrefix(LEARNED_PREFIX)
                val action = Action(id, labeler(text), icon = "", does = ActionDoes.Say(text))
                candidates +=
                    Candidate(action, prior = 0.0, tools = emptySet(), uses = emptyList(), order = catalog.size)
            }
        }

        val pinIndex = pinned.withIndex().associate { it.value to it.index }
        val boosts = signalBoosts(now, zone, signals)
        return candidates
            .map { candidate -> score(candidate, now, local, zone, boosts, pinned = candidate.action.id in pinIndex) }
            .sortedWith(
                compareBy<Pair<RankedSuggestion, Int>> { pinIndex[it.first.id] ?: Int.MAX_VALUE }
                    .thenByDescending { it.first.score }
                    .thenBy { it.second }
                    .thenBy { it.first.id },
            )
            .map { it.first }
    }

    private fun score(
        candidate: Candidate,
        now: Instant,
        local: LocalDateTime,
        zone: ZoneId,
        boosts: List<Boost>,
        pinned: Boolean,
    ): Pair<RankedSuggestion, Int> {
        var score = candidate.prior
        val reasons = mutableListOf<SuggestionReason>()
        fun add(kind: SuggestionReason.Kind, text: String, weight: Double, short: String = text) {
            score += weight
            reasons += SuggestionReason(kind, text, weight, short)
        }
        candidate.contexts.filter { it.matches(local) }.forEach { add(it.kind, it.text, it.boost) }
        candidate.extra?.let { add(it.kind, it.text, it.weight, it.short) }

        val uses = candidate.uses
        if (uses.isNotEmpty()) {
            val decayed = uses.sumOf { 0.5.pow(Duration.between(it.at, now).toMinutes() / HALF_LIFE_MINUTES) }
            val frecency = FRECENCY_WEIGHT * ln(1 + decayed)
            val lastMonth = uses.count { it.at >= now.minus(COUNT_WINDOW) }
            add(SuggestionReason.Kind.USED_OFTEN, usedText(lastMonth), frecency, usedShort(lastMonth))
            if (uses.size >= MIN_HABIT_USES) {
                val volume = min(1.0, uses.size / FULL_HABIT_USES)
                val nearHour =
                    uses.count { minutesApart(it.local(zone), local) <= HABIT_MINUTES }.toDouble() / uses.size
                val hour = HOUR_WEIGHT * max(0.0, nearHour - HOUR_CHANCE) / (1 - HOUR_CHANCE) * volume
                val sameDay = uses.count { it.local(zone).dayOfWeek == local.dayOfWeek }.toDouble() / uses.size
                val day = DAY_WEIGHT * max(0.0, sameDay - DAY_CHANCE) / (1 - DAY_CHANCE) * volume
                if (nearHour >=
                    HABIT_SHARE
                ) {
                    add(SuggestionReason.Kind.USUAL_HOUR, "בדרך כלל בשעה הזו", hour, "כרגיל בשעה הזו")
                } else {
                    score += hour
                }
                if (sameDay >= HABIT_SHARE) {
                    val days = weekdayPhrase(local.dayOfWeek)
                    add(SuggestionReason.Kind.USUAL_DAY, "בדרך כלל $days", day, "כרגיל $days")
                } else {
                    score += day
                }
            }
        }
        boosts.filter { boost -> boost.tools.any { it in candidate.tools } }
            .forEach { add(it.reason.kind, it.reason.text, it.reason.weight, it.reason.short) }
        if (reasons.isEmpty() && !pinned) {
            reasons += SuggestionReason(SuggestionReason.Kind.STARTER, STARTER_TEXT, 0.0, STARTER_SHORT)
        }

        val ordered = reasons.sortedWith(compareByDescending<SuggestionReason> { it.weight }.thenBy { it.kind.ordinal })
        val withPin = if (pinned) {
            listOf(
                SuggestionReason(SuggestionReason.Kind.PINNED, PINNED_TEXT, 0.0, PINNED_SHORT),
            ) + ordered
        } else {
            ordered
        }
        return RankedSuggestion(candidate.action, score, withPin, pinned) to candidate.order
    }

    private fun signalBoosts(now: Instant, zone: ZoneId, signals: SuggestionSignals): List<Boost> = buildList {
        val local = LocalDateTime.ofInstant(now, zone)
        if (signals.charging) {
            add(Boost(setOf("battery.status"), SuggestionReason(SuggestionReason.Kind.CHARGING, "הטלפון בטעינה", 1.0)))
        }
        if (signals.headphones) {
            add(
                Boost(
                    setOf("media.control"),
                    SuggestionReason(SuggestionReason.Kind.HEADPHONES, "אוזניות מחוברות", 2.0),
                ),
            )
        }
        signals.nextReminder?.let { reminder ->
            val minutes = ceil(Duration.between(now, reminder.at).seconds / 60.0).toLong()
            if (minutes in -5L..60L) {
                val text = "${inMinutes(minutes)}: ${clip(reminder.text)}"
                val short = if (minutes <= 0) "עכשיו" else "בעוד $minutes דק׳"
                val reason = SuggestionReason(SuggestionReason.Kind.REMINDER_SOON, text, 1.8, short)
                add(Boost(setOf("reminders.list"), reason))
            }
        }
        val evening = local.hour >= EVENING_HOUR || local.hour < NIGHT_END_HOUR
        val alarmSoon = signals.nextAlarm?.let { it.isAfter(now) && it <= now.plus(ALARM_HORIZON) } ?: false
        if (evening && !alarmSoon) {
            val reason = SuggestionReason(SuggestionReason.Kind.NO_ALARM, NO_ALARM_TEXT, 1.6, NO_ALARM_SHORT)
            add(Boost(setOf("alarm.set"), reason))
        }
        candleReason(now, zone, signals, weight = 1.0)?.let { add(Boost(setOf("zmanim.get"), it)) }
    }

    private fun candlesCandidate(now: Instant, zone: ZoneId, signals: SuggestionSignals): Candidate? {
        val candles = signals.candleLighting ?: return null
        val reminderAt = candles.minus(CANDLES_REMINDER_BEFORE)
        if (reminderAt < now.plus(CANDLES_MIN_LEAD)) return null
        val reason = candleReason(now, zone, signals, weight = 2.5) ?: return null
        val action = ActionCatalog.candles(LocalDateTime.ofInstant(reminderAt, zone).format(TIME))
        return Candidate(
            action,
            prior = 0.0,
            tools = emptySet(),
            uses = emptyList(),
            order = catalog.size,
            extra = reason,
        )
    }

    private fun candleReason(
        now: Instant,
        zone: ZoneId,
        signals: SuggestionSignals,
        weight: Double,
    ): SuggestionReason? {
        val candles = signals.candleLighting ?: return null
        if (!candles.isAfter(now) || candles > now.plus(CANDLES_HORIZON)) return null
        val at = LocalDateTime.ofInstant(candles, zone)
        val day = if (at.toLocalDate() == LocalDateTime.ofInstant(now, zone).toLocalDate()) "היום" else "מחר"
        val time = at.format(TIME)
        return SuggestionReason(
            SuggestionReason.Kind.CANDLE_LIGHTING,
            "הדלקת נרות $day ב-$time",
            weight,
            short = "נרות $day ב-$time",
        )
    }

    /** A use of a tool that an action does without words: it counts for that action ([CatalogEntry.absorbsLearned]). */
    private fun absorbed(use: Use): Boolean = use.toolId?.let(byTool::get)?.absorbsLearned == true

    private fun learnable(use: Use): Boolean {
        val tool = use.toolId ?: return false
        if (tool.substringBefore('.') == "assistant") return false
        if (tool.substringAfter('.', "") in ONE_OFF_VERBS) return false
        val words = use.key.split(' ').size
        return use.key.isNotBlank() && use.key.length <= MAX_LEARNED_LENGTH && words <= MAX_LEARNED_WORDS
    }

    private class Use(
        val text: String,
        val key: String,
        val toolId: String?,
        val at: Instant,
        val ownRequest: Boolean,
    ) {
        fun local(zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(at, zone)
    }

    private class Candidate(
        val action: Action,
        val prior: Double,
        val tools: Set<String>,
        val uses: List<Use>,
        val order: Int,
        val contexts: List<TimeContext> = emptyList(),
        val extra: SuggestionReason? = null,
    )

    private class Boost(val tools: Set<String>, val reason: SuggestionReason)

    companion object {
        /** Ids of actions learned from history: the prefix and the normalized request. */
        const val LEARNED_PREFIX = "say:"

        const val PINNED_TEXT = "הצמדתם את הפעולה הזו"
        const val STARTER_TEXT = "הצעה כללית, עד שאלמד את ההרגלים שלכם"
        const val NO_ALARM_TEXT = "אין שעון מעורר למחר בבוקר"
        const val PINNED_SHORT = "מוצמד"
        const val STARTER_SHORT = "הצעה כללית"
        const val NO_ALARM_SHORT = "אין שעון למחר"

        private val WINDOW = Duration.ofDays(60)
        private val COUNT_WINDOW = Duration.ofDays(30)
        private val FOLLOW_UP = Duration.ofMinutes(2)
        private val ALARM_HORIZON = Duration.ofHours(14)
        private val CANDLES_HORIZON = Duration.ofHours(8)
        private val CANDLES_REMINDER_BEFORE = Duration.ofMinutes(30)
        private val CANDLES_MIN_LEAD = Duration.ofMinutes(10)
        private const val HALF_LIFE_MINUTES = 14.0 * 24 * 60
        private const val FRECENCY_WEIGHT = 1.2
        private const val HOUR_WEIGHT = 1.5
        private const val DAY_WEIGHT = 1.0
        private const val HOUR_CHANCE = 1.0 / 12
        private const val DAY_CHANCE = 1.0 / 7
        private const val HABIT_SHARE = 0.5
        private const val HABIT_MINUTES = 60
        private const val MIN_HABIT_USES = 3
        private const val FULL_HABIT_USES = 6.0
        private const val MIN_LEARNED_USES = 2
        private const val MAX_LEARNED_LENGTH = 28
        private const val MAX_LEARNED_WORDS = 5
        private const val EVENING_HOUR = 19
        private const val NIGHT_END_HOUR = 2
        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /** Tool verbs that make something new each time: saying the same words again would duplicate it. */
        private val ONE_OFF_VERBS = setOf(
            "create", "add", "remove", "delete", "clear", "search", "open_search", "evaluate", "percent", "convert",
            "compose", "send",
        )
        private val ASKING = setOf("needs_input", "confirm")

        private fun usesFrom(history: List<HistoryEntry>, now: Instant): List<Use> {
            val from = now.minus(WINDOW).toEpochMilli()
            val to = now.toEpochMilli()
            val sorted = history
                .filter { it.createdAt in from..to }
                .sortedWith(compareBy<HistoryEntry> { it.createdAt }.thenBy { it.id })
            val uses = mutableListOf<Use>()
            var previous: HistoryEntry? = null
            for (entry in sorted) {
                val prev = previous
                previous = entry
                if (entry.outcome != "done" && entry.outcome != "confirm") continue
                val key = HebrewText.normalize(entry.text)
                val followUp = prev != null && prev.outcome in ASKING &&
                    entry.createdAt - prev.createdAt <= FOLLOW_UP.toMillis()
                // A confirmed request is recorded twice (asked, then done): count it once.
                if (followUp && prev?.outcome == "confirm" && HebrewText.normalize(prev.text) == key) continue
                uses += Use(entry.text.trim(), key, entry.toolId, Instant.ofEpochMilli(entry.createdAt), !followUp)
            }
            return uses
        }

        private fun minutesApart(a: LocalDateTime, b: LocalDateTime): Int {
            val diff = abs(a.hour * 60 + a.minute - (b.hour * 60 + b.minute))
            return min(diff, 24 * 60 - diff)
        }

        private fun usedText(lastMonth: Int): String = when (lastMonth) {
            0 -> "השתמשתם בזה בעבר"
            1 -> "השתמשתם בזה פעם אחת בחודש האחרון"
            2 -> "השתמשתם בזה פעמיים בחודש האחרון"
            else -> "השתמשתם בזה $lastMonth פעמים בחודש האחרון"
        }

        private fun usedShort(lastMonth: Int): String = when (lastMonth) {
            0 -> "השתמשתם בעבר"
            1 -> "פעם בחודש האחרון"
            2 -> "פעמיים בחודש"
            else -> "$lastMonth פעמים בחודש"
        }

        private fun weekdayPhrase(day: DayOfWeek): String = when (day) {
            DayOfWeek.SUNDAY -> "בימי ראשון"
            DayOfWeek.MONDAY -> "בימי שני"
            DayOfWeek.TUESDAY -> "בימי שלישי"
            DayOfWeek.WEDNESDAY -> "בימי רביעי"
            DayOfWeek.THURSDAY -> "בימי חמישי"
            DayOfWeek.FRIDAY -> "בימי שישי"
            DayOfWeek.SATURDAY -> "בשבת"
        }

        private fun inMinutes(minutes: Long): String = when {
            minutes <= 0 -> "תזכורת עכשיו"
            minutes == 1L -> "תזכורת בעוד דקה"
            else -> "תזכורת בעוד $minutes דקות"
        }

        private fun clip(text: String): String = text.trim().let {
            if (it.length <=
                24
            ) {
                it
            } else {
                it.take(23).trimEnd() + "…"
            }
        }
    }
}
