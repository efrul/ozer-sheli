package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.engine.AutomationRun
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.FireOutcome
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/*
 * The saved automations by voice (docs/skills-system/builtins.md, "נתונים של העוזר"): the "pause all automations"
 * switch, what is saved, and running one now by its name, the manual trigger of docs/platform/automation.md §3.
 */

/**
 * `automations.pause` (with [pause]) and `automations.resume`: turn the "pause all automations" switch of the
 * automations screen and the quick settings tile on or off (docs/platform/automation.md §6) → `paused` (after),
 * `changed` (false when it already was so) and `text` ("השהיתי את כל האוטומציות."). Undo puts the switch back.
 */
class AutomationsPause(
    private val pause: Boolean,
    private val isPaused: suspend () -> Boolean,
    private val setPaused: suspend (Boolean) -> Unit,
) : Builtin {
    override val id = if (pause) "automations.pause" else "automations.resume"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val before = isPaused()
        val changed = before != pause
        val text = when {
            pause && changed -> "השהיתי את כל האוטומציות."
            pause -> "האוטומציות כבר מושהות."
            changed -> "חידשתי את כל האוטומציות."
            else -> "האוטומציות לא מושהות."
        }
        val data = mapOf("paused" to pause, "changed" to changed, "text" to text)
        if (context.dryRun || !changed) return BuiltinResult(data = data)
        setPaused(pause)
        return BuiltinResult(data = data, undo = { setPaused(before) })
    }
}

/**
 * `automations.list { commands }` → `count`, `active` (how many are on), `paused` (the switch), `items` (each one's
 * name, or the automation in words when it has none) and `text`: "יש 3 אוטומציות, 2 מהן פעילות: בוקר טוב; …", up to
 * five of them, the newest first, as on the automations screen. With `commands` it is about the user's own commands
 * instead, by the words that run them, and never `paused`: the switch is not theirs ([SaidCommands]).
 */
class AutomationsList(
    private val all: suspend () -> List<SavedAutomation>,
    private val isPaused: suspend () -> Boolean,
) : Builtin {
    override val id = "automations.list"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val commands = Args.bool(args, "commands") == true
        val automations = all().filter { SaidCommands.isCommand(it) == commands }
        val paused = !commands && isPaused()
        return BuiltinResult(
            data = mapOf(
                "count" to automations.size.toLong(),
                "active" to automations.count { it.enabled }.toLong(),
                "paused" to paused,
                "items" to automations.map(AutomationNames::label),
                "text" to if (commands) {
                    AutomationNames.commands(automations)
                } else {
                    AutomationNames.summary(automations, paused)
                },
            ),
        )
    }
}

/**
 * `automations.run { name }`: runs the steps of the saved automation called [name] now, without its trigger and
 * conditions, as "הרצה עכשיו" on its page does ([runNow], recorded as a manual run) → `id`, `name`, `ran` and `text`
 * ("הרצתי את האוטומציה "בוקר טוב". הדלקתי את הפנס."). Which automation [AutomationNames.find] decides.
 *
 * When several automations are called so it runs none and says which they are (`ran` false), so the user can say the
 * whole name. Fails with "automations.run: not_found" when none is, "automations.run: failed: <error>" when a step
 * failed, and "automations.run: nested" inside a run it started itself, so that an automation that runs itself, or
 * two that run each other, stop at once.
 */
class AutomationsRun(
    private val all: suspend () -> List<SavedAutomation>,
    private val runNow: suspend (String) -> AutomationRun?,
) : Builtin {
    override val id = "automations.run"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "name")?.trim().orEmpty()
        if (query.isEmpty()) return BuiltinResult.fail("missing name")
        val automation = when (val found = AutomationNames.find(query, all())) {
            AutomationNames.Found.None -> return BuiltinResult.fail("automations.run: not_found")

            is AutomationNames.Found.Many -> return BuiltinResult(
                data = mapOf(
                    "ran" to false,
                    "text" to
                        "יש כמה אוטומציות כאלה: ${found.labels.joinToString(
                            "; ",
                        )}. איזו להפעיל? אפשר לומר את השם המלא.",
                ),
            )

            is AutomationNames.Found.One -> found.automation
        }
        val label = AutomationNames.label(automation)
        val data = mapOf("id" to automation.id, "name" to label)
        if (context.dryRun) return BuiltinResult(data = data + ("ran" to false))
        if (coroutineContext[ManualRun] != null) return BuiltinResult.fail("automations.run: nested")
        val run = withContext(ManualRun()) { runNow(automation.id) }
            ?: return BuiltinResult.fail("automations.run: not_found")
        if (run.outcome !=
            FireOutcome.MANUAL
        ) {
            return BuiltinResult.fail("automations.run: failed: ${run.error.orEmpty()}")
        }
        val what = if (SaidCommands.isCommand(automation)) "הפקודה" else "האוטומציה"
        val text = "הרצתי את $what \"$label\"." + run.say.trim().let { if (it.isEmpty()) "" else " $it" }
        return BuiltinResult(data = data + mapOf("ran" to true, "text" to text))
    }

    /** Marks the coroutine of a run [AutomationsRun] started, for the "nested" check. */
    private class ManualRun : AbstractCoroutineContextElement(ManualRun) {
        companion object Key : CoroutineContext.Key<ManualRun>
    }
}

/**
 * `automations.delete { name }`: deletes the saved automation, or the user's own command, called [name] → `id`, `name`,
 * `deleted` and `text` ("מחקתי את הפקודה "לילה טוב"."). Which one [AutomationNames.find] decides; several called so are
 * all kept, and it says which they are. Undo puts it back as it was, without its history of runs. The tool always asks
 * first. Fails with "automations.delete: not_found".
 */
class AutomationsDelete(
    private val all: suspend () -> List<SavedAutomation>,
    private val delete: suspend (String) -> Unit,
    private val restore: suspend (SavedAutomation) -> Unit,
) : Builtin {
    override val id = "automations.delete"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "name")?.trim().orEmpty()
        if (query.isEmpty()) return BuiltinResult.fail("missing name")
        val automation = when (val found = AutomationNames.find(query, all())) {
            AutomationNames.Found.None -> return BuiltinResult.fail("automations.delete: not_found")

            is AutomationNames.Found.Many -> {
                val labels = found.labels.joinToString("; ")
                val text = "יש כמה כאלה: $labels. איזו למחוק? אפשר לומר את השם המלא."
                return BuiltinResult(data = mapOf("deleted" to false, "text" to text))
            }

            is AutomationNames.Found.One -> found.automation
        }
        val label = AutomationNames.label(automation)
        val what = if (SaidCommands.isCommand(automation)) "הפקודה" else "האוטומציה"
        val data = mapOf(
            "id" to automation.id,
            "name" to label,
            "deleted" to !context.dryRun,
            "text" to "מחקתי את $what \"$label\".",
        )
        if (context.dryRun) return BuiltinResult(data = data)
        delete(automation.id)
        return BuiltinResult(data = data, undo = { restore(automation) })
    }
}

/** How automations are named in speech: their label, a summary of all of them, and which one a name means. */
object AutomationNames {
    /**
     * Words that say "automation" or "now" rather than which one: "תפעיל עכשיו את האוטומציה בשם בוקר טוב" → בוקר,
     * טוב.
     */
    private val notName = setOf(
        "אוטומציה", "אוטומציות", "פקודה", "פקודות", "בשם", "שנקראת", "שנקרא", "שקוראים", "לה", "לו", "כלל", "הכלל",
        "עכשיו", "שוב", "מיד",
    )

    /** The automation's name, else the words that run it when it is a command, else the automation in words. */
    fun label(automation: SavedAutomation): String = automation.name?.trim()?.ifEmpty { null }
        ?: SaidCommands.phrases(automation).firstOrNull()
        ?: automation.title

    /** "יש 3 אוטומציות, 2 מהן פעילות: …", "יש אוטומציה אחת, והיא פעילה: …", or that there are none. */
    fun summary(automations: List<SavedAutomation>, paused: Boolean): String {
        if (automations.isEmpty()) return "אין עדיין אוטומציות שמורות."
        return summary(automations, "אוטומציה", "אוטומציות", paused)
    }

    /** "יש שתי פקודות, וכולן פעילות: לילה טוב; יוצאים.", or how to add the first. */
    fun commands(commands: List<SavedAutomation>): String {
        if (commands.isEmpty()) return "אין עדיין פקודות. אפשר לומר למשל: \"כשאני אומר לילה טוב תכבו את הפנס\"."
        return summary(commands, "פקודה", "פקודות", paused = false)
    }

    private fun summary(automations: List<SavedAutomation>, noun: String, nouns: String, paused: Boolean): String {
        val one = automations.size == 1
        val count = when (automations.size) {
            1 -> "$noun אחת"
            2 -> "שתי $nouns"
            else -> "${automations.size} $nouns"
        }
        val active = automations.count { it.enabled }
        val state = when {
            paused -> if (one) "והיא מושהית עכשיו" else "וכולן מושהות עכשיו"
            active == automations.size -> if (one) "והיא פעילה" else "וכולן פעילות"
            active == 0 -> if (one) "והיא כבויה" else "וכולן כבויות"
            active == 1 -> "אחת מהן פעילה"
            else -> "$active מהן פעילות"
        }
        val shown = automations.take(SHOWN).joinToString("; ") { label(it) }
        val more = automations.size - SHOWN
        val rest = when {
            more <= 0 -> ""
            more == 1 -> "; ועוד אחת"
            else -> "; ועוד $more"
        }
        return "יש $count, $state: $shown$rest."
    }

    /** Which automation [query] names. */
    sealed interface Found {
        data object None : Found

        data class One(val automation: SavedAutomation) : Found

        data class Many(val labels: List<String>) : Found
    }

    /**
     * The automation [query] names among [automations]: a name with the same words ("בוקר טוב", without "ה" and
     * without "האוטומציה"), or a command's words, else a name that says all of the query's words ("הבוקר" → "בוקר
     * טוב"), else an automation whose words say all of them ("של הפנס" → "כל יום ב-07:00: פנס: תדליק"). Several at the
     * same step are [Found.Many], so the user can say which.
     */
    fun find(query: String, automations: List<SavedAutomation>): Found {
        val words = HebrewText.contentWords(query).filter { it !in notName }
        if (words.isEmpty()) return Found.None
        val names = automations.associateWith { listOfNotNull(it.name?.ifBlank { null }) + SaidCommands.phrases(it) }
        fun called(match: (String) -> Boolean) = automations.filter { names.getValue(it).any(match) }
        val exact = called { HebrewText.contentWords(it) == words }
        if (exact.isNotEmpty()) return found(exact)
        val byName = called { says(it, words) }
        if (byName.isNotEmpty()) return found(byName)
        return found(automations.filter { says(it.title, words) })
    }

    private fun says(text: String, words: List<String>): Boolean {
        val own = HebrewText.contentWords(text)
        return words.all { word -> own.any { HebrewText.saysWord(it, word) } }
    }

    private fun found(matches: List<SavedAutomation>): Found = when (matches.size) {
        0 -> Found.None
        1 -> Found.One(matches.single())
        else -> Found.Many(matches.map(::label))
    }

    private const val SHOWN = 5
}
