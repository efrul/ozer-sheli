package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import java.time.LocalDateTime

/** What `trigger.alarm` tells the app to follow: the phone's next alarm clock, whichever app set it. */
object AlarmWatch {
    /** The value of [CalendarWatch.FOLLOWS]: arm this trigger again when the next alarm clock is another one. */
    const val ALARM = "alarm"

    /** No alarm clock to wait for: armed again when one is set, and never an event by itself. */
    const val NONE_YET = "alarm.next"
}

/**
 * `trigger.alarm { before }`: the alarm clock of the phone rings, or [before][TriggerArgs.seconds] it. Android tells only
 * when the next one is, and not that it rang, was put off or was turned off; so this is a time trigger of that hour,
 * which is asked again when the next alarm changes. A snooze is one more alarm.
 *
 * Answers as [TriggerTimeAt] does, and `repeats`: "כשהשעון המעורר מצלצל" is a rule. Without an alarm to come it answers
 * what to watch instead. There is no "after": the phone forgets an alarm once it rang, and a wait is a step of its own.
 */
class TriggerAlarm(private val next: suspend (LocalDateTime) -> LocalDateTime? = { null }) : Builtin {
    override val id: String = "trigger.alarm"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val before = TriggerArgs.seconds(args, "before")
        if (before < 0) throw ArgumentException("before is how long before, not a negative time")
        val text = if (before == 0L) RINGS else "${HebrewText.duration(before)} לפני השעון המעורר"
        val follows = mapOf(CalendarWatch.FOLLOWS to AlarmWatch.ALARM, "repeats" to true)
        val at = next(context.now)?.minusSeconds(before)?.takeIf { it.isAfter(context.now) }
            ?: return@guarded BuiltinResult(data = mapOf("watch" to AlarmWatch.NONE_YET, "text" to text) + follows)
        TriggerArgs.answer(at.atZone(context.zoned.zone), context.now, text, follows)
    }

    private companion object {
        const val RINGS = "כשהשעון המעורר מצלצל"
    }
}
