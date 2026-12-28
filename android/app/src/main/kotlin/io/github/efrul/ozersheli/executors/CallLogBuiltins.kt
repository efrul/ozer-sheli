package io.github.efrul.ozersheli.executors

import android.Manifest
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.CallEntry
import io.github.efrul.ozersheli.platform.CallHistory
import io.github.efrul.ozersheli.platform.CallKind
import io.github.efrul.ozersheli.platform.ContactsDirectory
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.platform.MissingAccess
import java.time.LocalDate

/**
 * `calllog.last`: `type` (`any` by default, `missed`, `incoming`, answered or not, `outgoing`) and `many` ("השיחות
 * האחרונות") → `found`, `name` (the contact, else the number), `number`, `callback` (what to call back: the contact,
 * else the number; none when withheld) and `callTo` ("לאמא"), `kind`, `time`, `day`, `count`, `items`, `rows`, `ask`
 * (whether to call one of them, [CallLines.ask]) and `text`. For `missed`, the missed calls of the last week, up to 3, a line each ("2 שיחות שלא נענו.", "מאמא, היום
 * ב-14:32."); with `many` the last ten of that kind; otherwise the last one ("השיחה האחרונה הייתה מאמא, היום ב-14:32 (3
 * דקות)."). `rows` are the calls when there may be several, as `calllog.find` gives them. Without `READ_CALL_LOG` it
 * fails with `permission android.permission.READ_CALL_LOG`.
 */
class CallLogLast(private val calls: CallHistory) : Builtin {
    override val id = "calllog.last"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CALL_LOG)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val type = Args.string(args, "type")?.lowercase() ?: "any"
        if (type !in TYPES) return BuiltinResult.fail("unknown type: $type")
        if (!calls.canRead()) return BuiltinResult.fail(MissingAccess.reason(Manifest.permission.READ_CALL_LOG))
        val many = Args.bool(args, "many") == true
        val today = context.now.toLocalDate()
        val recent = calls.recent(SCAN)
        if (type == "missed") {
            val weekAgo = today.minusDays(6)
            val missed = recent.filter { it.kind == CallKind.MISSED && !it.at.toLocalDate().isBefore(weekAgo) }
            val shown = missed.take(MAX_MISSED)
            val text = CallLines.missed(missed.size, shown, today)
            val all = missed.take(MAX_ROWS)
            val data = data(shown.firstOrNull(), missed.size, shown, today, text)
            return BuiltinResult(
                data = data + ("rows" to rows(all, "missed", today)) + ("ask" to CallLines.ask(all)),
            )
        }
        val found = recent.filter { it.kind in kinds(type) }
        val last = found.firstOrNull()
        if (many && found.size > 1) {
            val shown = found.take(MAX_ROWS)
            val text = CallFindLines.recent(shown.map { Shown(it, 1) }, FIND_TYPES.getValue(type), today)
            val data = data(last, shown.size, shown, today, text)
            return BuiltinResult(data = data + ("rows" to rows(shown, FIND_TYPES.getValue(type), today)))
        }
        val text = CallLines.last(last, type, today)
        return BuiltinResult(data = data(last, if (last == null) 0 else 1, listOfNotNull(last), today, text))
    }

    private fun kinds(type: String): Set<CallKind> = when (type) {
        // Who called last is also who was not answered.
        "incoming" -> setOf(CallKind.INCOMING, CallKind.MISSED, CallKind.REJECTED)

        "outgoing" -> setOf(CallKind.OUTGOING)

        else -> CallKind.entries.toSet()
    }

    private fun rows(calls: List<CallEntry>, type: String, today: LocalDate) =
        calls.map { CallFindLines.row(Shown(it, 1), type, withDay = true, today) }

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
        "saved" to (call?.name != null),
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
        "rows" to emptyList<Any>(),
        "ask" to CallLines.ask(items),
        "text" to text,
    )

    private companion object {
        val TYPES = setOf("any", "missed", "incoming", "outgoing")

        /** Enough of the log to find a week of missed calls among the others. */
        const val SCAN = 50
        const val MAX_MISSED = 3
        const val MAX_ROWS = 10

        /** The types by the names that `calllog.find` has for them. */
        val FIND_TYPES = mapOf("any" to "any", "incoming" to "from", "outgoing" to "to")
    }
}

/** The words of a call, as the card shows them and the assistant says them. */
internal object CallLines {
    private const val WITHHELD = "מספר חסוי"

    /** The contact's name, the number in groups ("050-123-4567"), or "מספר חסוי". */
    fun who(call: CallEntry): String = call.name ?: call.number?.let(::number) ?: WITHHELD

    /** An Israeli number in the groups people read it in; others as dialed. */
    fun number(raw: String): String = grouped(raw) ?: raw.trim()

    /**
     * [number] as a request that dials it says it. Any but an Israeli one goes without spaces: in "+1 212-555-1234" the
     * "+" is no part of the number, and another number is dialed. What comes after a pause of the dialer is left out.
     */
    fun dialed(raw: String): String {
        val main = main(raw)
        val keys = main.filter { it.isDigit() || it in "+*#" }
        return grouped(main) ?: if (keys.startsWith("00")) "+" + keys.drop(2) else keys
    }

    /** [raw] without what is dialed after a pause, such as an extension: "03-5551234" of "03-5551234,,12". */
    fun main(raw: String): String = raw.substringBefore(',').substringBefore(';')

    private fun grouped(raw: String): String? {
        val digits = raw.filter(Char::isDigit)
        val local = when {
            raw.trim().startsWith("+972") -> "0" + digits.removePrefix("972")
            else -> digits
        }
        return when {
            local.length == 10 && local.startsWith("05") -> "${local.take(3)}-${local.substring(3, 6)}-${local.drop(6)}"
            local.length == 9 && local.startsWith("0") -> "${local.take(2)}-${local.substring(2, 5)}-${local.drop(5)}"
            else -> null
        }
    }

    /** "מאמא", "מ-050-123-4567". */
    fun from(call: CallEntry): String = hebrewPrefix("מ", who(call))

    fun to(call: CallEntry): String = hebrewPrefix("ל", who(call))

    /**
     * What an answer about [calls] asks at its end: "להתקשר לאמא?" when they are all with one, or else whether to call one
     * of them. Null when there is nobody to call, as after a withheld number.
     */
    fun ask(calls: List<CallEntry>): String? {
        val whom = calls.filter { it.name != null || it.number != null }.map(::to).distinct()
        return if (whom.size > 1) "לחייג לאחת מהן?" else whom.singleOrNull()?.let { "להתקשר $it?" }
    }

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

/**
 * `calllog.find` (docs/design/screens.md §18, U32): questions about calls.
 *
 * - `contact` (optional): the calls with someone, by the name the dialer cached, ranked like [ContactsDirectory.rank]
 *   ("יעל" is "יעל כהן" when no contact is called just "יעל").
 * - `type`: `any` (default), `from` (incoming, missed and rejected), `to` (outgoing), `missed`, or `unreturned`: the
 *   numbers whose latest call in the last week was missed or rejected, so nothing came after it, a line each with how
 *   many times they called.
 * - `day`: `any` (default), `today` or `yesterday`.
 *
 * → `found`, `count`, `name` (the full name of the newest call, else the number), `number`, `callback`, `callTo`,
 * `kind`, `time`, `day`, `items` (`name`, `number`, `kind`, `time`, `day`, `calls`, `callTo`; newest first, up to 20,
 * what the answer's rows will show), `ask` ([CallLines.ask]) and `text` (a head line, up to 3 lines and "ועוד N.").
 * Nothing found is not a failure. Without `READ_CALL_LOG` it fails like `calllog.last`.
 */
class CallLogFind(private val calls: CallHistory) : Builtin {
    override val id = "calllog.find"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CALL_LOG)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val type = Args.string(args, "type")?.lowercase() ?: "any"
        if (type !in TYPES) return BuiltinResult.fail("unknown type: $type")
        val dayArg = Args.string(args, "day")?.lowercase() ?: "any"
        if (dayArg !in DAYS) return BuiltinResult.fail("unknown day: $dayArg")
        val contact = Args.string(args, "contact")?.trim()?.takeIf { it.isNotEmpty() }
        if (!calls.canRead()) return BuiltinResult.fail(MissingAccess.reason(Manifest.permission.READ_CALL_LOG))
        val today = context.now.toLocalDate()
        val day = when (dayArg) {
            "today" -> today
            "yesterday" -> today.minusDays(1)
            else -> null
        }
        var found = calls.recent(SCAN)
        if (day != null) found = found.filter { it.at.toLocalDate() == day }
        if (contact != null) found = byName(found, contact)
        val shown: List<Shown> = if (type == "unreturned") {
            unreturned(found.filter { !it.at.toLocalDate().isBefore(today.minusDays(6)) })
        } else {
            found.filter { it.kind in kinds(type) }.map { Shown(it, 1) }
        }
        val names = shown.map { CallLines.who(it.call) }.distinct()
        val text = CallFindLines.text(shown, type, day, contact, names, today)
        val first = shown.firstOrNull()?.call
        return BuiltinResult(
            data = mapOf(
                "found" to (first != null),
                "count" to shown.size,
                "name" to first?.let { CallLines.who(it) },
                "number" to first?.number,
                "callback" to first?.let { it.name ?: it.number?.let(CallLines::number) },
                "callTo" to first?.takeIf { it.name != null || it.number != null }?.let(CallLines::to),
                "kind" to first?.kind?.name?.lowercase(),
                "time" to first?.let { HebrewDates.time(it.at.toLocalTime()) },
                "day" to first?.let { Agenda.dayLabel(it.at.toLocalDate(), today) },
                "items" to shown.take(MAX_ITEMS).map { CallFindLines.row(it, type, withDay = day == null, today) },
                "ask" to CallLines.ask(shown.take(MAX_ITEMS).map { it.call }),
                "text" to text,
            ),
        )
    }

    /** The calls whose cached name ranks best for [query]: all of them when several contacts share that rank. */
    private fun byName(calls: List<CallEntry>, query: String): List<CallEntry> {
        val key = ContactsDirectory.normalize(query)
        val keys = ContactsDirectory.alike(key)
        val scored = calls.mapNotNull { call ->
            val name = call.name ?: return@mapNotNull null
            val score = keys.maxOf { ContactsDirectory.rank(it, name) }
            if (score >= ContactsDirectory.MIN_SCORE) call to score else null
        }
        val best = scored.maxOfOrNull { it.second } ?: return emptyList()
        return scored.filter { it.second >= best - EPSILON }.map { it.first }
    }

    /** Per number, newest first: its latest call, when that one was missed or rejected, and how many such in a row. */
    private fun unreturned(calls: List<CallEntry>): List<Shown> = calls
        .filter { it.number != null }
        .groupBy { it.number.orEmpty().filter(Char::isDigit).takeLast(PHONE_TAIL) }
        .values
        .mapNotNull { ofNumber ->
            val waiting = ofNumber.takeWhile { it.kind == CallKind.MISSED || it.kind == CallKind.REJECTED }
            waiting.firstOrNull()?.let { Shown(it, waiting.size) }
        }
        .sortedByDescending { it.call.at }

    private fun kinds(type: String): Set<CallKind> = when (type) {
        "from" -> setOf(CallKind.INCOMING, CallKind.MISSED, CallKind.REJECTED)
        "to" -> setOf(CallKind.OUTGOING)
        "missed" -> setOf(CallKind.MISSED)
        else -> CallKind.entries.toSet() - CallKind.BLOCKED
    }

    private companion object {
        val TYPES = setOf("any", "from", "to", "missed", "unreturned")
        val DAYS = setOf("any", "today", "yesterday")

        /** Enough of the log for a week, or for the last few calls with one person. */
        const val SCAN = 300
        const val MAX_ITEMS = 20
        const val EPSILON = 1e-6

        /** "054-1234567" and "+972541234567" are the same number: compare the last 9 digits. */
        const val PHONE_TAIL = 9
    }
}

/** A call as one line of the answer, with how many calls it stands for (unreturned calls of one number). */
internal data class Shown(val call: CallEntry, val times: Int)

/** The words of `calllog.find`'s answer. */
internal object CallFindLines {
    private const val MAX_LINES = 3

    fun text(
        shown: List<Shown>,
        type: String,
        day: LocalDate?,
        contact: String?,
        names: List<String>,
        today: LocalDate,
    ): String {
        val dayLabel = day?.let { Agenda.dayLabel(it, today) }
        // One person: the head says who, and the lines only when and how.
        val one = names.singleOrNull()?.takeIf { contact != null }
        if (shown.isEmpty()) return none(type, dayLabel, contact)
        val head = head(type, dayLabel, one, shown.size)
        val lines = shown.take(MAX_LINES).map { line(it, type, withName = one == null, withDay = day == null, today) }
        val more = shown.size - lines.size
        val tail = if (more > 0) listOf(if (more == 1) "ועוד אחת." else "ועוד $more.") else emptyList()
        return (listOf(head) + lines + tail).joinToString("\n")
    }

    private fun none(type: String, dayLabel: String?, contact: String?): String {
        if (type == "unreturned") {
            val who = contact?.let { " " + hebrewPrefix("מ", it) }.orEmpty()
            return "אין שיחה$who שמחכה לשיחה חוזרת מהשבוע האחרון."
        }
        val calls = when (type) {
            "from" -> "שיחות נכנסות"
            "to" -> "שיחות יוצאות"
            "missed" -> "שיחות שלא נענו"
            else -> "שיחות"
        }
        val who = contact?.let {
            " " + when (type) {
                "from", "missed" -> hebrewPrefix("מ", it)
                "to" -> hebrewPrefix("ל", it)
                else -> "עם $it"
            }
        }.orEmpty()
        return if (dayLabel != null) "$dayLabel לא היו $calls$who." else "לא מצאתי ביומן השיחות $calls$who."
    }

    private fun head(type: String, dayLabel: String?, one: String?, count: Int): String {
        if (type == "unreturned") {
            return if (count == 1) "אחד מחכה לשיחה חוזרת:" else "$count מחכים לשיחה חוזרת:"
        }
        val calls = when (type) {
            "from" -> if (count == 1) "שיחה נכנסת" else "שיחות נכנסות"
            "to" -> if (count == 1) "שיחה יוצאת" else "שיחות יוצאות"
            "missed" -> if (count == 1) "שיחה שלא נענתה" else "שיחות שלא נענו"
            else -> if (count == 1) "שיחה" else "שיחות"
        }
        val who = one?.let {
            " " + when (type) {
                "from", "missed" -> hebrewPrefix("מ", it)
                "to" -> hebrewPrefix("ל", it)
                else -> "עם $it"
            }
        }.orEmpty()
        val counted = if (count == 1) "$calls אחת" else "$count $calls"
        return listOfNotNull(dayLabel, counted + who).joinToString(" ") + ":"
    }

    /** "השיחות האחרונות:" and the first of them, without how many there are: the log has no end. */
    fun recent(shown: List<Shown>, type: String, today: LocalDate): String {
        val head = when (type) {
            "from" -> "השיחות הנכנסות האחרונות:"
            "to" -> "השיחות היוצאות האחרונות:"
            else -> "השיחות האחרונות:"
        }
        val lines = shown.take(MAX_LINES).map { line(it, type, withName = true, withDay = true, today) }
        return (listOf(head) + lines).joinToString("\n")
    }

    /** What an answer's row has of a call ([detail] under the name), and what a tap on it asks: to call back. */
    fun row(shown: Shown, type: String, withDay: Boolean, today: LocalDate): Map<String, Any?> {
        val (call, times) = shown
        val callTo = call.takeIf { it.name != null || it.number != null }?.let(CallLines::to)
        return mapOf(
            "name" to CallLines.who(call),
            "number" to call.number,
            "kind" to call.kind.name.lowercase(),
            "time" to HebrewDates.time(call.at.toLocalTime()),
            "day" to Agenda.dayLabel(call.at.toLocalDate(), today),
            "calls" to times,
            "callTo" to callTo,
            // The row under the name (pack-format.md §5.10): "היום ב-14:32 · לא נענתה".
            "detail" to detail(shown, type, withDay, today),
            // For a row that calls back when tapped (since 0.5).
            "icon" to "call",
            "request" to callTo?.let { "להתקשר $it" },
        )
    }

    /** "יעל כהן, היום ב-14:32, לא נענתה." The direction only when the question did not already say it. */
    private fun line(shown: Shown, type: String, withName: Boolean, withDay: Boolean, today: LocalDate): String {
        val parts = listOfNotNull(CallLines.who(shown.call).takeIf { withName }) + parts(shown, type, withDay, today)
        return parts.joinToString(", ") + "."
    }

    /** A row's line under the name: "היום ב-14:32 · לא נענתה". */
    fun detail(shown: Shown, type: String, withDay: Boolean, today: LocalDate): String =
        parts(shown, type, withDay, today).joinToString(" · ")

    private fun parts(shown: Shown, type: String, withDay: Boolean, today: LocalDate): List<String> {
        val call = shown.call
        val at = if (withDay) CallLines.whenSaid(call, today) else "ב-" + HebrewDates.time(call.at.toLocalTime())
        val how = when {
            type == "unreturned" -> if (shown.times > 1) "${shown.times} שיחות" else null
            call.kind == CallKind.MISSED -> "לא נענתה"
            call.kind == CallKind.REJECTED -> "נדחתה"
            type == "any" && call.kind == CallKind.OUTGOING -> "יוצאת" + duration(call)
            type == "any" && call.kind == CallKind.INCOMING -> "נכנסת" + duration(call)
            else -> CallLines.duration(call.durationSeconds)
        }
        return listOfNotNull(at, how)
    }

    private fun duration(call: CallEntry): String = CallLines.duration(call.durationSeconds)?.let { ", $it" }.orEmpty()
}
