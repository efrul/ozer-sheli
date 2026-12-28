package io.github.efrul.ozersheli.automations

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.efrul.ozersheli.engine.LaterSteps
import io.github.efrul.ozersheli.engine.PlanFormatException
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.Restore
import io.github.efrul.ozersheli.engine.Values
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Duration

/**
 * Steps that wait for their time ([later], ADR-0027): of automation [automationId], or of a request when it is null,
 * which [title] says in words. They run at [at] (milliseconds), by the alarm called [id].
 *
 * The steps of an automation that asks before it runs ([FireOutcome.ASKED][io.github.efrul.ozersheli.engine.FireOutcome])
 * are kept as one too, with an id of [ask]: they wait for an answer and have no alarm, and after [at] it is too late.
 */
data class LaterRun(
    val id: String,
    val automationId: String?,
    val title: String,
    val at: Long,
    val later: LaterSteps,
) {
    companion object {
        /** What the ids start with, among those of the automations' alarms. */
        const val PREFIX = "later-"

        fun isLater(id: String): Boolean = id.startsWith(PREFIX)

        private const val ASK = "ask-"

        /** The id of the question about automation [automationId]: one at a time, the newest. */
        fun ask(automationId: String): String = ASK + automationId

        fun isAsk(id: String): Boolean = id.startsWith(ASK)
    }
}

/** Where [LaterRun]s are kept until their time: a wait outlives the process, and a reboot. */
interface LaterRuns {
    fun all(): List<LaterRun>

    fun add(run: LaterRun)

    /** Takes the one with [id] out and returns it, or null when it is not there any more. */
    fun take(id: String): LaterRun?

    companion object {
        /** Keeps nothing. */
        val NONE: LaterRuns = object : LaterRuns {
            override fun all(): List<LaterRun> = emptyList()

            override fun add(run: LaterRun) = Unit

            override fun take(id: String): LaterRun? = null
        }
    }
}

/** [LaterRuns] in preferences, each as JSON under its id. Written at once, before the alarm is set. */
class PrefsLaterRuns(private val prefs: SharedPreferences) : LaterRuns {
    @Synchronized
    override fun all(): List<LaterRun> = prefs.all.mapNotNull { (id, text) -> parse(id, text.toString()) }

    @Synchronized
    override fun add(run: LaterRun) = prefs.edit(commit = true) {
        val json = buildJsonObject {
            run.automationId?.let { put(AUTOMATION, it) }
            put(TITLE, run.title)
            put(AT, run.at)
            put(PLAN, PlanJson.encode(run.later.plan))
            put(VALUES, Values.toJson(run.later.values))
            run.later.trigger?.let { put(TRIGGER, Values.toJson(it)) }
            put(CHANGED, Values.toJson(run.later.changed.map { mapOf(BUILTIN to it.builtin, ARGS to it.args) }))
        }
        putString(run.id, json.toString())
    }

    @Synchronized
    override fun take(id: String): LaterRun? {
        val text = prefs.getString(id, null) ?: return null
        prefs.edit(commit = true) { remove(id) }
        return parse(id, text)
    }

    /** Null for one that does not read, as after an update that changed the format of plans. */
    private fun parse(id: String, text: String): LaterRun? = try {
        val fields = AutomationManager.data(text).orEmpty()

        @Suppress("UNCHECKED_CAST")
        LaterRun(
            id = id,
            automationId = fields[AUTOMATION]?.toString(),
            title = fields[TITLE]?.toString().orEmpty(),
            at = (fields[AT] as Number).toLong(),
            later = LaterSteps(
                after = Duration.ZERO,
                plan = PlanJson.parse(fields[PLAN].toString()),
                values = fields[VALUES] as? Map<String, Any?> ?: emptyMap(),
                trigger = fields[TRIGGER] as? Map<String, Any?>,
                changed = (fields[CHANGED] as? List<Map<String, Any?>>).orEmpty().map {
                    Restore(it[BUILTIN].toString(), it[ARGS] as? Map<String, Any?> ?: emptyMap())
                },
            ),
        )
    } catch (_: PlanFormatException) {
        null
    } catch (_: SerializationException) {
        null
    } catch (_: ClassCastException) {
        null
    } catch (_: NullPointerException) {
        null
    }

    private companion object {
        const val AUTOMATION = "automation"
        const val TITLE = "title"
        const val AT = "at"
        const val PLAN = "plan"
        const val VALUES = "values"
        const val TRIGGER = "trigger"
        const val CHANGED = "changed"
        const val BUILTIN = "builtin"
        const val ARGS = "args"
    }
}
