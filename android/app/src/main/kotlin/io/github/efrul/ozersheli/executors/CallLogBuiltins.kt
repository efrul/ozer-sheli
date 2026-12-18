package io.github.efrul.ozersheli.executors

import android.Manifest
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.CallEntry
import io.github.efrul.ozersheli.platform.CallHistory
import io.github.efrul.ozersheli.platform.CallKind
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.platform.MissingAccess
import java.time.LocalDate

/**
 * `calllog.last`: `type` (`any` by default, `missed`, `incoming`, `outgoing`) → `found`, `name` (the contact, else the
 * number), `number`, `callback` (what to call back: the contact, else the number; none when withheld) and `callTo`
 * ("לאמא"), `kind`, `time`,
 * `day`, `count`, `items` and `text`. For `missed`, the missed calls of the last week, up to 3, a line each ("2 שיחות
 * שלא נענו.", "מאמא, היום ב-14:32."); otherwise the last call of that kind ("השיחה האחרונה הייתה מאמא, היום ב-14:32
 * (3 דקות)."). Without `READ_CALL_LOG` it fails with `permission android.permission.READ_CALL_LOG`.
 */
class CallLogLast(private val calls: CallHistory) : Builtin {
    override val id = "calllog.last"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CALL_LOG)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val type = Args.string(args, "type")?.lowercase() ?: "any"
        if (type !in TYPES) return BuiltinResult.fail("unknown type: $type")
        if (!calls.canRead()) return BuiltinResult.fail(MissingAccess.reason(Manifest.permission.READ_CALL_LOG))
        val today = context.now.toLocalDate()
        val recent = calls.recent(SCAN)
        if (type == "missed") {
            val weekAgo = today.minusDays(6)
            val missed = recent.filter { it.kind == CallKind.MISSED && !it.at.toLocalDate().isBefore(weekAgo) }
            val shown = missed.take(MAX_MISSED)
            val text = CallLines.missed(missed.size, shown, today)
            return BuiltinResult(data = data(shown.firstOrNull(), missed.size, shown, today, text))
        }
        val wanted = when (type) {
            "incoming" -> setOf(CallKind.INCOMING)
            "outgoing" -> setOf(CallKind.OUTGOING)
            else -> CallKind.entries.toSet()
        }
        val last = recent.firstOrNull { it.kind in wanted }
        val text = CallLines.last(last, type, today)
        return BuiltinResult(data = data(last, if (last == null) 0 else 1, listOfNotNull(last), today, text))
    }

    private fun data(
        call: CallEntry?,
        count: Int,
        items: List<CallEntry>,
        today: LocalDate,
        text: String,
    ): Map<String, Any?> = mapOf(
        "found" to (call != null),
        "name" to call?.let { CallLines.who(it) },
        "number" to call?.number,
        "callback" to call?.let { it.name ?: it.number?.let(CallLines::number) },
        // "לאמא", "ל-050-123-4567": the call-back chip's request ("להתקשר {result.callTo}").
        "callTo" to call?.takeIf { it.name != null || it.number != null }?.let(CallLines::to),
        "kind" to call?.kind?.name?.lowercase(),
        "time" to call?.let { HebrewDates.time(it.at.toLocalTime()) },
        "day" to call?.let { Agenda.dayLabel(it.at.toLocalDate(), today) },
        "count" to count,
        "items" to items.map {
            mapOf("name" to CallLines.who(it), "number" to it.number, "kind" to it.kind.name.lowercase())
        },
        "text" to text,
    )

    private companion object {
        val TYPES = setOf("any", "missed", "incoming", "outgoing")

        /** Enough of the log to find a week of missed calls among the others. */
        const val SCAN = 50
        const val MAX_MISSED = 3
    }
}

/** The words of a call, as the card shows them and the assistant says them. */
internal object CallLines {
    private const val WITHHELD = "מספר חסוי"

    /** The contact's name, the number in groups ("050-123-4567"), or "מספר חסוי". */
    fun who(call: CallEntry): String = call.name ?: call.number?.let(::number) ?: WITHHELD

    /** An Israeli number in the groups people read it in; others as dialed. */
    fun number(raw: String): String {
        val digits = raw.filter(Char::isDigit)
        val local = when {
            raw.trim().startsWith("+972") -> "0" + digits.removePrefix("972")
            else -> digits
        }
        return when {
            local.length == 10 && local.startsWith("05") -> "${local.take(3)}-${local.substring(3, 6)}-${local.drop(6)}"
            local.length == 9 && local.startsWith("0") -> "${local.take(2)}-${local.substring(2, 5)}-${local.drop(5)}"
            else -> raw.trim()
        }
    }

    /** "מאמא", "מ-050-123-4567": a Hebrew word takes the letter, anything else a hyphen. */
    fun from(call: CallEntry): String = prefixed("מ", who(call))

    fun to(call: CallEntry): String = prefixed("ל", who(call))

    private fun prefixed(letter: String, word: String): String =
        if (word.firstOrNull()?.let { it in 'א'..'ת' } == true) letter + word else "$letter-$word"

    /** "היום ב-14:32", "אתמול ב-09:10", "ביום שלישי ב-20:05". */
    fun whenSaid(call: CallEntry, today: LocalDate): String =
        Agenda.dayLabel(call.at.toLocalDate(), today) + " ב-" + HebrewDates.time(call.at.toLocalTime())

    /** "3 דקות", "דקה", "פחות מדקה", for a call that was answered. */
    fun duration(seconds: Long): String? = when {
        seconds <= 0 -> null
        seconds < 60 -> "פחות מדקה"
        seconds < 120 -> "דקה"
        else -> "${seconds / 60} דקות"
    }

    fun last(call: CallEntry?, type: String, today: LocalDate): String {
        if (call == null) {
            return when (type) {
                "incoming" -> "אין ביומן השיחות שיחות נכנסות."
                "outgoing" -> "אין ביומן השיחות שיחות יוצאות."
                else -> "יומן השיחות ריק."
            }
        }
        val at = whenSaid(call, today)
        val length = duration(call.durationSeconds)?.let { " ($it)" }.orEmpty()
        val head = when (type) {
            "incoming" -> "השיחה הנכנסת האחרונה"
            "outgoing" -> "השיחה היוצאת האחרונה"
            else -> "השיחה האחרונה"
        }
        return when (call.kind) {
            CallKind.INCOMING -> "$head הייתה ${from(call)}, $at$length."
            CallKind.OUTGOING -> "$head הייתה ${to(call)}, $at$length."
            CallKind.MISSED -> "$head לא נענתה: ${from(call)}, $at."
            CallKind.REJECTED -> "$head נדחתה: ${from(call)}, $at."
            CallKind.BLOCKED -> "$head נחסמה: ${from(call)}, $at."
        }
    }

    fun missed(count: Int, shown: List<CallEntry>, today: LocalDate): String {
        val head = when (count) {
            0 -> return "אין שיחות שלא נענו בשבוע האחרון."
            1 -> "שיחה אחת שלא נענתה."
            else -> "$count שיחות שלא נענו."
        }
        val lines = shown.map { "${from(it)}, ${whenSaid(it, today)}." }
        val more = count - shown.size
        val tail = if (more > 0) listOf(if (more == 1) "ועוד אחת." else "ועוד $more.") else emptyList()
        return (listOf(head) + lines + tail).joinToString("\n")
    }
}
