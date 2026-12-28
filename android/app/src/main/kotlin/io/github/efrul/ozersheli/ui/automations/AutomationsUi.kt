package io.github.efrul.ozersheli.ui.automations

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.platform.HebrewDates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** How the automation screens say times and states, from the app's strings. */
data class AutomationStrings(
    val today: String = "היום",
    val tomorrow: String = "מחר",
    val yesterday: String = "אתמול",
    /** "%1$s ב-%2$s": a day and a time, "אתמול ב-18:42". */
    val moment: String = "%1\$s ב-%2\$s",
    /** "רצה %1$s". */
    val lastRun: String = "רצה %1\$s",
    /** "תרוץ %1$s". */
    val nextRun: String = "תרוץ %1\$s",
    val notYet: String = "עוד לא רצה",
    val off: String = "כבויה",
) {
    /** "היום", "מחר", "ביום שישי" within a week either way, else "ב-12 בדצמבר". */
    fun day(date: LocalDate, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(today, date)
        return when {
            days == 0L -> this.today
            days == 1L -> tomorrow
            days == -1L -> yesterday
            days in -6..6 -> "ב" + HebrewDates.weekday(date)
            else -> "ב-" + HebrewDates.dayMonth(date)
        }
    }

    /** [day] and the time: "היום ב-18:42", "ביום שישי ב-15:35". */
    fun moment(at: Instant, today: LocalDate, zone: ZoneId): String {
        val time = at.atZone(zone)
        return moment.format(day(time.toLocalDate(), today), HebrewDates.time(time.toLocalTime()))
    }

    fun moment(atMillis: Long, now: Instant, zone: ZoneId): String =
        moment(Instant.ofEpochMilli(atMillis), now.atZone(zone).toLocalDate(), zone)

    /** Off, when it runs next, when it ran last, or that it has not run: the first of them that there is to say. */
    fun status(automation: SavedAutomation, paused: Boolean, now: Instant, zone: ZoneId): String {
        val next = automation.nextAt?.takeIf { !paused }
        val last = automation.lastRunAt
        return when {
            !automation.enabled -> off
            next != null -> nextRun.format(moment(next, now, zone))
            last != null -> lastRun.format(moment(last, now, zone))
            else -> notYet
        }
    }
}

/** An automation as a row of the list shows it (docs/design/screens.md §7), and its card on the dashboard. */
@Immutable
data class AutomationCard(
    val id: String,
    /** Its name, or when it fires when it has none; of a command, what is said. */
    val title: String,
    /** When it fires, when [title] is its name; null when [title] already says it. */
    val whenText: String?,
    /** What it does: "להדליק וויפי, תזכורת: לקחת כביסה". */
    val thenText: String,
    @param:DrawableRes val icon: Int,
    val enabled: Boolean,
    /** "תרוץ מחר ב-07:00", "רצה אתמול ב-18:42", "עוד לא רצה" or "כבויה". */
    val status: String,
    /** The first thing it needs that was not allowed: until then it does not run, or not all of it. */
    val missing: Access? = null,
    /** It is the one that runs next. */
    val next: Boolean = false,
) {
    /**
     * The one line under [title] on the dashboard: "כבויה" when it is off, else what the title does not say: when it
     * fires under a name, or what it does under when it fires.
     */
    val brief: String
        get() = when {
            !enabled -> status
            whenText != null -> whenText
            thenText.isNotEmpty() -> thenText
            else -> status
        }
}

/** The automations screen: every automation, the newest first, and whether all of them are paused. */
@Immutable
data class AutomationsUiState(
    val cards: List<AutomationCard> = emptyList(),
    /** The user's own commands ("כשאני אומר…", [SaidCommands]), apart from what comes by itself. Nothing pauses them. */
    val commands: List<AutomationCard> = emptyList(),
    val paused: Boolean = false,
    /** The triggers of the automations and commands there are: an idea for one of them is not offered. */
    val triggers: Set<String> = emptySet(),
    val loading: Boolean = true,
) {
    companion object {
        /** [allowed] says whether the phone gave an access; the dashboard, which does not show it, does not ask. */
        fun build(
            automations: List<SavedAutomation>,
            paused: Boolean,
            now: Instant,
            zone: ZoneId,
            strings: AutomationStrings,
            pieces: AutomationPieces,
            allowed: (Access) -> Boolean = { true },
        ): AutomationsUiState {
            val (commands, others) = automations.partition(SaidCommands::isCommand)
            val first = others.filter { it.enabled && !paused }
                .mapNotNull { saved -> saved.nextAt?.takeIf { it > now.toEpochMilli() }?.let { it to saved.id } }
                .minByOrNull { it.first }?.second
            return AutomationsUiState(
                cards = others.map { saved ->
                    card(saved, paused, now, zone, strings, pieces, allowed).copy(next = saved.id == first)
                },
                commands = commands.map { card(it, paused = false, now, zone, strings, pieces, allowed) },
                paused = paused,
                triggers = automations.mapNotNullTo(mutableSetOf()) { it.triggerTool },
                loading = false,
            )
        }

        fun card(
            automation: SavedAutomation,
            paused: Boolean,
            now: Instant,
            zone: ZoneId,
            strings: AutomationStrings,
            pieces: AutomationPieces,
            allowed: (Access) -> Boolean = { true },
        ): AutomationCard {
            val name = automation.name
            val fires = AutomationPieces.fires(automation)
            val parts = pieces.of(automation)
            // The question before it runs is a notification; a command asks in the assistant.
            val asks = Access.NOTIFICATIONS.takeIf { automation.askFirst && !SaidCommands.isCommand(automation) }
            return AutomationCard(
                id = automation.id,
                title = name ?: SaidCommands.phrases(automation).firstOrNull() ?: fires ?: automation.title,
                whenText = fires.takeIf { name != null },
                // An automation saved before its parts were kept says everything in its title.
                thenText = parts.steps.joinToString(", ") { it.text }
                    .ifEmpty { automation.title.takeIf { fires == null && name != null }.orEmpty() },
                icon = parts.icon,
                enabled = automation.enabled,
                status = strings.status(automation, paused, now, zone),
                missing = (parts.access + listOfNotNull(asks)).firstOrNull { !allowed(it) }
                    .takeIf { automation.enabled },
            )
        }
    }
}

/** How a run of an automation ended, for its icon and color. */
enum class RunTone { RAN, MANUAL, FAILED, SKIPPED }

/** One run in an automation's history, or in the log of all of them. */
@Immutable
data class RunRow(
    val id: Long,
    /** The automation's name, or when it fires, in the log of all of them; null in its own history. */
    val automation: String?,
    /** The outcome key ("ran", "conditions_not_met"), which the screen says in words. */
    val outcome: String,
    val tone: RunTone,
    /** "היום ב-07:00". */
    val time: String,
    /** "07:00". */
    val hour: String,
    /** What the steps or the condition that stopped it said ("הדלקתי את הפנס"). */
    val said: String?,
) {
    companion object {
        fun of(
            run: AutomationRunEntry,
            automation: String?,
            now: Instant,
            zone: ZoneId,
            strings: AutomationStrings,
        ): RunRow = RunRow(
            id = run.id,
            automation = automation,
            outcome = run.outcome,
            tone = when (run.outcome) {
                "ran", "restored" -> RunTone.RAN
                "manual" -> RunTone.MANUAL
                "failed", "conditions_failed", "manual_failed", "restore_failed" -> RunTone.FAILED
                else -> RunTone.SKIPPED
            },
            time = strings.moment(run.firedAt, now, zone),
            hour = HebrewDates.time(Instant.ofEpochMilli(run.firedAt).atZone(zone).toLocalTime()),
            said = run.say?.ifBlank { null },
        )
    }
}

/** The runs of one day in the log, the newest first. */
@Immutable
data class RunDay(val title: String, val runs: List<RunRow>) {
    companion object {
        /** The latest runs of every automation, by day ("מה רץ לאחרונה"). */
        fun of(
            runs: List<AutomationRunEntry>,
            automations: List<SavedAutomation>,
            now: Instant,
            zone: ZoneId,
            strings: AutomationStrings,
        ): List<RunDay> {
            val today = now.atZone(zone).toLocalDate()
            val names = automations.associate { it.id to (it.name ?: AutomationPieces.fires(it) ?: it.title) }
            return runs.groupBy { Instant.ofEpochMilli(it.firedAt).atZone(zone).toLocalDate() }.map { (date, ofDay) ->
                RunDay(
                    title = strings.day(date, today),
                    runs = ofDay.map { RunRow.of(it, names[it.automationId], now, zone, strings) },
                )
            }
        }
    }
}
