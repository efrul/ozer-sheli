package io.github.efrul.ozersheli.ui.automations

import androidx.annotation.DrawableRes
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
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
    /** "רצה לאחרונה %1$s". */
    val lastRun: String = "רצה לאחרונה %1\$s",
    /** "בפעם הבאה: %1$s". */
    val nextRun: String = "בפעם הבאה: %1\$s",
    val notYet: String = "עוד לא רצה",
    val off: String = "כבויה",
) {
    /** "היום ב-18:42", "מחר ב-07:00", "ביום שישי ב-15:35" within a week either way, else "ב-12 בדצמבר ב-15:35". */
    fun moment(at: Instant, today: LocalDate, zone: ZoneId): String {
        val time = at.atZone(zone)
        val day = time.toLocalDate()
        val days = ChronoUnit.DAYS.between(today, day)
        val word = when {
            days == 0L -> this.today
            days == 1L -> tomorrow
            days == -1L -> yesterday
            days in -6..6 -> "ב" + HebrewDates.weekday(day)
            else -> "ב-" + HebrewDates.dayMonth(day)
        }
        return moment.format(word, HebrewDates.time(time.toLocalTime()))
    }
}

/** An automation as its card shows it (docs/design/screens.md §7). */
data class AutomationCard(
    val id: String,
    /** Its name, or when it fires when it has none. */
    val title: String,
    /** When it fires, shown as "כאשר" when [title] is its name; null when [title] already says it. */
    val whenText: String?,
    /** Its conditions ("אם"), null without any. */
    val ifText: String?,
    /** What it does ("אז"). */
    val thenText: String,
    @param:DrawableRes val icon: Int,
    val enabled: Boolean,
    /** "רצה לאחרונה אתמול ב-18:42", "בפעם הבאה: מחר ב-07:00", "עוד לא רצה" or "כבויה". */
    val status: String,
) {
    /**
     * The one line under [title] on the dashboard (the sketch's `.auto-card`): "כבויה" when it is off, else what the
     * title does not say: when it fires under a name, or what it does under when it fires.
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
data class AutomationsUiState(
    val cards: List<AutomationCard> = emptyList(),
    val paused: Boolean = false,
    val loading: Boolean = true,
) {
    val active: Int get() = cards.count { it.enabled }
    val off: Int get() = cards.size - active

    companion object {
        fun build(
            automations: List<SavedAutomation>,
            paused: Boolean,
            now: Instant,
            zone: ZoneId,
            strings: AutomationStrings,
        ): AutomationsUiState = AutomationsUiState(
            cards = automations.map { card(it, now, zone, strings) },
            paused = paused,
            loading = false,
        )

        fun card(automation: SavedAutomation, now: Instant, zone: ZoneId, strings: AutomationStrings): AutomationCard {
            val today = now.atZone(zone).toLocalDate()
            val name = automation.name
            val fires = automation.whenText
            val lastRun = automation.lastRunAt
            val next = automation.nextAt
            val status = when {
                !automation.enabled -> strings.off
                lastRun != null -> strings.lastRun.format(strings.moment(Instant.ofEpochMilli(lastRun), today, zone))
                next != null -> strings.nextRun.format(strings.moment(Instant.ofEpochMilli(next), today, zone))
                else -> strings.notYet
            }
            return AutomationCard(
                id = automation.id,
                title = name ?: fires ?: automation.title,
                whenText = fires.takeIf { name != null },
                ifText = automation.ifText,
                // An automation saved before its parts were kept says everything in its title.
                thenText = automation.thenText ?: if (fires == null && name != null) automation.title else "",
                icon = icon(automation),
                enabled = automation.enabled,
                status = status,
            )
        }

        /** The icon of an automation's trigger: a clock for a time, a candle for zmanim, a house for a place. */
        @DrawableRes
        fun icon(automation: SavedAutomation): Int {
            val tool = automation.triggerTool ?: return OzerIcons.Bolt
            return when {
                tool.startsWith("trigger.time") -> OzerIcons.Schedule
                tool.startsWith("trigger.zmanim") -> OzerIcons.Candle
                tool.startsWith("trigger.battery") || tool == "trigger.charging" -> OzerIcons.Battery
                tool == "trigger.headphones" -> OzerIcons.Volume
                tool == "trigger.car" -> OzerIcons.Navigation
                tool == "trigger.bluetooth" -> OzerIcons.Bluetooth
                tool == "trigger.wifi" -> OzerIcons.Wifi
                tool.startsWith("trigger.place") -> if (atWork(automation)) OzerIcons.Work else OzerIcons.Home
                else -> OzerIcons.Bolt
            }
        }

        /** Whether a place trigger waits for work rather than home, as its last answer says. */
        private fun atWork(automation: SavedAutomation): Boolean =
            automation.nextData?.contains("\"place\":\"work\"") == true
    }
}

/** How a run of an automation ended, for its icon and color. */
enum class RunTone { RAN, MANUAL, FAILED, SKIPPED }

/** One run in an automation's history, or in the log of all of them. */
data class RunRow(
    val id: Long,
    /** The automation's name or title, in the log of all of them; null in its own history. */
    val automation: String?,
    /** The outcome key ("ran", "conditions_not_met"), which the screen says in words. */
    val outcome: String,
    val tone: RunTone,
    /** "היום ב-07:00". */
    val time: String,
    /** What the steps or the condition that stopped it said ("הדלקתי את הפנס"). */
    val said: String?,
)

/** One automation, its parts as blocks (docs/design/screens.md §7), and its runs. */
data class AutomationDetailUiState(
    val id: String = "",
    val name: String? = null,
    /** When it fires ("כאשר"); null for an automation saved before its parts were kept. */
    val whenText: String? = null,
    /** Its conditions ("אם"), as they were said together. */
    val ifText: String? = null,
    /** Its steps ("אז"), in order. */
    val steps: List<String> = emptyList(),
    /** All of it in one line, for an automation saved before its parts were kept. */
    val title: String = "",
    @param:DrawableRes val icon: Int = OzerIcons.Bolt,
    val enabled: Boolean = true,
    /** "רצה לאחרונה אתמול ב-18:42"; null before its first run. */
    val lastRun: String? = null,
    /** "בפעם הבאה: מחר ב-07:00"; null when it waits for an event or is off. */
    val nextRun: String? = null,
    /** When it waits for an event, which one: "כשמחברים אוזניות". */
    val waitsFor: String? = null,
    val runs: List<RunRow> = emptyList(),
    val loading: Boolean = true,
    /** It was deleted, here or elsewhere. */
    val gone: Boolean = false,
    /** The launcher takes a shortcut that runs it ("הוספה למסך הבית"). */
    val canPin: Boolean = false,
) {
    companion object {
        /** The separator of the steps in [SavedAutomation.thenText], as the engine joins them. */
        private const val THEN = ", ואז "

        fun build(
            automation: SavedAutomation?,
            runs: List<AutomationRunEntry>,
            now: Instant,
            zone: ZoneId,
            strings: AutomationStrings,
        ): AutomationDetailUiState {
            automation ?: return AutomationDetailUiState(loading = false, gone = true)
            val today = now.atZone(zone).toLocalDate()
            return AutomationDetailUiState(
                id = automation.id,
                name = automation.name,
                whenText = automation.whenText,
                ifText = automation.ifText,
                steps = automation.thenText?.split(THEN)?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                title = automation.title,
                icon = AutomationsUiState.icon(automation),
                enabled = automation.enabled,
                lastRun = automation.lastRunAt?.let {
                    strings.lastRun.format(strings.moment(Instant.ofEpochMilli(it), today, zone))
                },
                nextRun = automation.nextAt?.takeIf { automation.enabled }?.let {
                    strings.nextRun.format(strings.moment(Instant.ofEpochMilli(it), today, zone))
                },
                waitsFor = automation.nextText?.takeIf { automation.enabled && automation.nextAt == null },
                runs = runs.map { row(it, null, today, zone, strings) },
                loading = false,
            )
        }

        fun row(
            run: AutomationRunEntry,
            automation: String?,
            today: LocalDate,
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
            time = strings.moment(Instant.ofEpochMilli(run.firedAt), today, zone),
            said = run.say?.ifBlank { null },
        )
    }
}

/** The log of the latest runs of every automation (the history button on the automations screen). */
data class AutomationRunsUiState(val runs: List<RunRow> = emptyList(), val loading: Boolean = true) {
    companion object {
        fun build(
            runs: List<AutomationRunEntry>,
            automations: List<SavedAutomation>,
            now: Instant,
            zone: ZoneId,
            strings: AutomationStrings,
        ): AutomationRunsUiState {
            val today = now.atZone(zone).toLocalDate()
            val titles = automations.associate { it.id to (it.name ?: it.whenText ?: it.title) }
            return AutomationRunsUiState(
                runs = runs.map { AutomationDetailUiState.row(it, titles[it.automationId], today, zone, strings) },
                loading = false,
            )
        }
    }
}
