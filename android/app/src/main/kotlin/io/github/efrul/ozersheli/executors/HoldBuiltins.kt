package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.LaterSink
import io.github.efrul.ozersheli.engine.LaterSteps
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.platform.DeviceActions
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * What a hold changes, each through the builtin that changes it alone: `ringer` (`silent`, `vibrate`, `normal`), `dnd`,
 * `torch`, and the settings of `device.toggle` (`on`, `off`).
 */
class Holdable(
    private val ringer: Builtin,
    private val dnd: Builtin,
    private val torch: Builtin,
    private val toggle: Builtin,
) {
    /** Sets [what] to [value]; with [from], only while it is what was set then, where that can be read. */
    suspend fun set(what: String, value: String, from: String?, context: BuiltinContext): BuiltinResult {
        val left = if (from == null) emptyMap() else mapOf("from" to from)
        return when (what) {
            RINGER -> ringer.invoke(mapOf("mode" to value) + left, context)
            DND -> dnd.invoke(mapOf("state" to value) + left, context)
            TORCH -> torch.invoke(mapOf("state" to value), context)
            else -> toggle.invoke(mapOf("setting" to what, "on" to value), context)
        }
    }

    /** What [what] was before [result] set it to [value], or null when only a screen of the settings was opened. */
    fun before(what: String, value: String, result: BuiltinResult): String? = when (what) {
        RINGER -> result.restore?.args?.get("mode")?.toString()

        DND, TORCH -> result.restore?.args?.get("state")?.toString()

        else -> when (result.data["via"]) {
            "panel" -> null
            "none" -> value
            else -> opposite(what, value)
        }
    }

    companion object {
        const val RINGER = "ringer"
        const val DND = "dnd"
        const val TORCH = "torch"

        fun opposite(what: String, value: String): String = when {
            what == RINGER -> if (value == "normal") "silent" else "normal"
            value == "on" -> "off"
            else -> "on"
        }
    }
}

/** A `change.back` that waits for its time: [to] is put back in [what], which was set to [from]. */
data class WaitingBack(val id: String, val what: String, val to: String, val from: String) {
    companion object {
        /** The one that [plan] of a later run called [id] is, or null when it is of something else. */
        fun of(id: String, plan: Plan): WaitingBack? {
            val step = plan.steps.singleOrNull()?.takeIf { it.call == ChangeBack.ID } ?: return null
            fun arg(name: String) = (step.args[name] as? JsonPrimitive)?.contentOrNull
            return WaitingBack(id, arg("what") ?: return null, arg("to") ?: return null, arg("from") ?: return null)
        }
    }
}

/**
 * `change.hold { what, value, duration?, until? }`: "תשימו על שקט לשעה", "תדליקו נקודה חמה עד שמונה". Sets [Holdable] now, and
 * keeps a `change.back` for the end ([LaterSink], ADR-0027), so it is put back also after a restart → `text` ("העברתי את
 * הטלפון לשקט, עד 15:00."), `until`. What comes back is what was before, or what an earlier hold that still waits was to
 * put back, which this one replaces; when it was so already, the opposite, as that is what a time to end asks for. A
 * setting that only its screen can change is opened there, and nothing is kept. Undo takes back both, and
 * the earlier hold ends again at its own time.
 */
class ChangeHold(
    private val holdable: Holdable,
    private val later: LaterSink,
    /** Those that wait now, and what takes one of them away and returns what brings it back. */
    private val waiting: () -> List<WaitingBack>,
    private val cancel: (String) -> () -> Unit,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) : Builtin {
    override val id = "change.hold"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val what = Args.string(args, "what") ?: return BuiltinResult.fail("change.hold: missing what")
        val value = Args.string(args, "value") ?: return BuiltinResult.fail("change.hold: missing value")
        val after = after(args, context) ?: return BuiltinResult.fail("change.hold: missing time")
        if (after <= Duration.ZERO || after > LONGEST) return BuiltinResult.fail(TOO_LONG)

        val result = holdable.set(what, value, from = null, context)
        if (!result.ok) return result
        val until = context.now.plus(after)
        val data = result.data + mapOf(
            "text" to "${result.data["text"].toString().removeSuffix(".")}, ${end(until, context.now)}",
            "until" to until.toString(),
        )
        if (context.dryRun) return BuiltinResult(data = data)
        val before = holdable.before(what, value, result) ?: return result

        val earlier = waiting().filter { it.what == what }
        val to = earlier.firstOrNull { it.from == before }?.to
            ?: before.takeIf { it != value }
            ?: Holdable.opposite(what, value)
        val bringBack = earlier.map { cancel(it.id) }
        val back = PlanStep(
            id = "s1",
            call = ChangeBack.ID,
            args = mapOf("what" to what, "to" to to, "from" to value).mapValues { JsonPrimitive(it.value) },
        )
        val takeBack = later.keep(LaterSteps(after, Plan(listOf(back))), label(what, to))
            ?: return result.copy(data = result.data + ("text" to "${result.data["text"]} לא הצלחתי לקבוע לזה סוף."))
        return result.copy(
            data = data,
            undo = {
                takeBack()
                result.undo?.invoke() ?: holdable.set(what, before, from = null, context)
                bringBack.forEach { it() }
            },
            // An automation that puts things back at its end has its own time for it.
            restore = null,
        )
    }

    private fun after(args: Map<String, Any?>, context: BuiltinContext): Duration? {
        Args.long(args, "duration")?.let { return Duration.ofSeconds(it) }
        val until = Args.instant(args, "until", context.now, zone()) ?: return null
        return Duration.between(context.now.atZone(zone()).toInstant(), until)
    }

    private fun end(until: LocalDateTime, now: LocalDateTime): String {
        val left = Duration.between(now, until)
        // "עד 11:32" at 11:32 says nothing.
        if (left < SHORT) return hebrewPrefix("ל", HebrewText.duration(left.seconds)) + "."
        return if (until.toLocalDate() == now.toLocalDate()) {
            "עד ${Values.hm(until.toLocalTime())}."
        } else {
            "עד ${HebrewText.dateTime(until, now)}."
        }
    }

    /** What the notification of the wait, and the one at its end, call it. */
    private fun label(what: String, to: String): String = when (what) {
        Holdable.RINGER -> when (to) {
            "silent" -> "חזרה לשקט"
            "vibrate" -> "חזרה לרטט"
            else -> "חזרה לצלצול"
        }

        Holdable.DND -> if (to == "on") "חזרה לנא לא להפריע" else "סיום של נא לא להפריע"

        Holdable.TORCH -> if (to == "on") "הדלקת הפנס" else "כיבוי הפנס"

        else -> (if (to == "on") "הפעלה: " else "כיבוי: ") + (DeviceActions.ALL[what]?.label ?: what)
    }

    companion object {
        /** A week: a quiet phone over a holiday next to Shabbat is a few days. */
        val LONGEST: Duration = Duration.ofDays(7)

        /** Less than these seconds is said by how long it is, and not by when it ends. */
        val SHORT: Duration = Duration.ofMinutes(5)
        const val TOO_LONG = "change.hold: too_long"
    }
}

/**
 * `change.back { what, to, from }`: the end of a `change.hold` → `text`. The ringer and "נא לא להפריע" stay as they are when
 * they are not [from][Holdable.set] any more: they were changed by hand since.
 */
class ChangeBack(private val holdable: Holdable) : Builtin {
    override val id = ID

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val what = Args.string(args, "what") ?: return BuiltinResult.fail("change.back: missing what")
        val to = Args.string(args, "to") ?: return BuiltinResult.fail("change.back: missing to")
        return holdable.set(what, to, Args.string(args, "from"), context)
    }

    companion object {
        const val ID = "change.back"
    }
}
