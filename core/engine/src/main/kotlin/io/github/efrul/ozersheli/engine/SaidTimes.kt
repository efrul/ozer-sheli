package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.skills.ParamSpec
import io.github.efrul.ozersheli.skills.ParamValues
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.LocalDateTime

/**
 * Times that a saved plan keeps in words, and reads when it runs as if they were said then. In a command or an
 * automation "בעוד שעה", "מחר בשמונה" and "היום" are of the moment it runs, not of the one it was saved at. In the plan
 * such a value is `{ "said": "בעוד שעה" }`, in place of a time, a date or a datetime (docs/skills-system/plan-ir.md §3).
 */
internal object SaidTimes {
    private const val SAID = "said"
    private val TIMES = setOf(SlotType.TIME, SlotType.DATE, SlotType.DATETIME)
    private val words = SimpleAnswerParser()

    /** The moments that words are read at to see whether what they mean depends on it: every hour, and later dates. */
    private val PROBES: List<(LocalDateTime) -> LocalDateTime> =
        (1L..23L).map { hours -> { now: LocalDateTime -> now.plusHours(hours) } } +
            listOf({ now -> now.plusDays(3) }, { now -> now.plusDays(400) })

    /** The words that [value] keeps for a param of [spec], or null when it is a value like any other. */
    fun of(spec: ParamSpec, value: Any?): String? =
        (value as? Map<*, *>)?.takeIf { spec.type.slotType in TIMES }?.get(SAID)?.let {
            Values.text(if (it is JsonElement) it.jsonPrimitive.content else it)
        }

    /** What [said] means at [now] for a param of [spec], as a plan writes it; null when it is no time. */
    fun read(said: String, spec: ParamSpec, now: LocalDateTime): String? =
        words.parse(said, spec, emptyList(), now)?.let { ParamValues.toJson(it).jsonPrimitive.content }

    /**
     * The values of [read], said at [now], that a plan which runs later keeps in words, by the names of their params:
     * those that would be others at another hour or day. What is not read again as it was said keeps its value.
     */
    fun kept(read: Interpretation, params: Map<String, ParamSpec>, now: LocalDateTime): Map<String, String> =
        read.params.mapNotNull { (name, value) ->
            val spec = params[name]?.takeIf { it.type.slotType in TIMES } ?: return@mapNotNull null
            val said = value.raw.trim().ifEmpty { return@mapNotNull null }
            val meant = ParamValues.toJson(value).jsonPrimitive.content
            val again = read(said, spec, now) == meant
            if (again && PROBES.any { read(said, spec, it(now)) != meant }) name to said else null
        }.toMap()

    fun toJson(said: String): JsonElement = buildJsonObject { put(SAID, said) }

    /** [read] as it is told when it runs later: what it [kept] in its own words. */
    fun told(read: Interpretation, kept: Map<String, String>): Interpretation =
        if (kept.isEmpty()) read else read.copy(params = read.params + kept.mapValues { SlotValue.Text(it.value) })
}
