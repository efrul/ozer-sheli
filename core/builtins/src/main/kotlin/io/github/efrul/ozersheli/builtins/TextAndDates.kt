package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.skills.ParamValues
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * `text.match { query, items[], limit }` → `matches[]` (best first), `best`, `found`. Fuzzy Hebrew matching: niqqud,
 * punctuation, final letters and a leading ה are ignored, a word may carry a prefix (ו, ב, ל, מ, ש, כ, ה), and small
 * spelling differences count less as the words get longer.
 */
class TextMatch : Builtin {
    override val id: String = "text.match"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val query = Args.requireText(args, "query")
        val items = Args.list(args, "items")
        val limit = Args.number(args, "limit")?.toInt()?.coerceAtLeast(1) ?: DEFAULT_LIMIT
        val matches = FuzzyMatch.rank(query, items).take(limit)
        BuiltinResult(
            data = mapOf(
                "matches" to matches.map { it.first },
                "scores" to matches.map { Numbers.value(it.second, decimals = 3) },
                "best" to matches.firstOrNull()?.first,
                "found" to matches.isNotEmpty(),
            ),
        )
    }

    private companion object {
        const val DEFAULT_LIMIT = 5
    }
}

/**
 * Whether a thing is the one that was said: "החתונה של דנה" is "חתונה של דנה ומיכאל", and "התור לרופא שיניים" is "רופא
 * שיניים". Every word that was said is in its name, with or without the letters before it, but for the words that only
 * link others.
 */
object SaidName {
    fun isIn(said: String, name: String): Boolean {
        val wanted = words(said).filterNot { it in LINKS }.ifEmpty { return false }
        val own = words(name)
        fun has(word: String) = own.any { same(word, it) }
        // "תור" and "פגישה" say what it is, and are often not written: "רופא שיניים".
        return wanted.all(::has) ||
            wanted.filterNot { stems(it).any(KINDS::contains) }.let { it.isNotEmpty() && it.all(::has) }
    }

    private fun words(text: String): List<String> = HebrewKeys.key(text).split(' ').filter { it.isNotEmpty() }

    private fun same(a: String, b: String): Boolean = stems(a).any { stem ->
        stems(b).any { it == stem || (min(it.length, stem.length) >= LONG && FuzzyMatch.similarity(it, stem) >= ALIKE) }
    }

    private fun stems(word: String): List<String> =
        if (word.length > 2 && word[0] in "הלבו") listOf(word, word.substring(1)) else listOf(word)

    private const val LONG = 4
    private const val ALIKE = 0.75

    private fun keys(vararg words: String): Set<String> = words.mapTo(HashSet(), HebrewKeys::key)

    private val LINKS = keys("של", "עם", "אצל", "את", "אל", "שלי", "שלנו", "לי", "לנו", "יש", "הוא", "היא")
    private val KINDS = keys("תור", "פגישה", "אירוע")
}

/** Fuzzy similarity of Hebrew texts, 0..1. */
object FuzzyMatch {
    /** Scores at or above this count as a match. */
    const val THRESHOLD = 0.6

    /** [items] that match [query], best first, with their scores. */
    fun rank(query: String, items: List<String>): List<Pair<String, Double>> = items
        .map { it to score(query, it) }
        .filter { it.second >= THRESHOLD }
        .sortedByDescending { it.second }

    /** How well [item] matches [query]: 1 for the same text, less for prefixes and spelling differences. */
    fun score(query: String, item: String): Double {
        val q = HebrewKeys.key(query)
        val t = HebrewKeys.key(item)
        if (q.isEmpty() || t.isEmpty()) return 0.0
        if (q == t) return 1.0
        if (withoutPrefixes(q) == withoutPrefixes(t)) return 0.95
        val words = similarity(q, t)
        // A query that is a whole word of a longer item ("חלב" in "חלב סויה") still matches well.
        val contained = if (t.split(' ').any { it == q || withoutPrefixes(it) == q }) 0.8 else 0.0
        return max(words, contained)
    }

    private fun withoutPrefixes(text: String): String = text.split(' ').joinToString(" ") { word ->
        if (word.length > 3 && word[0] in "ובלמשכה") word.substring(1) else word
    }

    internal fun similarity(a: String, b: String): Double {
        val distance = levenshtein(a, b)
        return 1.0 - distance.toDouble() / max(a.length, b.length)
    }

    private fun levenshtein(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = min(min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }
}

/**
 * `date.diff { from, to }` → `days` (to − from) and `text` ("עוד 12 ימים", "מחר", "לפני 3 ימים"). `from` defaults to
 * today.
 */
class DateDiff : Builtin {
    override val id: String = "date.diff"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val today = context.now.toLocalDate()
        val from = Args.date(args, "from", context.now) ?: today
        val to = Args.date(args, "to", context.now) ?: throw ArgumentException("'to' is missing")
        val days = ChronoUnit.DAYS.between(from, to)
        val weeks = days / 7
        BuiltinResult(
            data = mapOf(
                "days" to days,
                "weeks" to weeks,
                "text" to DayCounts.text(days),
                "date" to to.toString(),
            ),
        )
    }
}

/**
 * `assistant.say {}` → `nothing`: it changes nothing, so a card is not "בוצע" when this is what its action came to. A tool that only answers, with its `say`, runs it: "מה מזג האוויר" is
 * answered that the assistant has no internet, with a chip that searches the web (the use review, U74).
 */
class AssistantSay : Builtin {
    override val id: String = "assistant.say"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult =
        BuiltinResult(data = mapOf("nothing" to true, "text" to Args.text(args, "text")))
}

/**
 * `time.now {}` → `time` (`HH:mm`), `date` (`yyyy-MM-dd`), `datetime`, `weekday` ("רביעי") and `text` ("יום רביעי, 16
 * בדצמבר"). It is the request's own time ([BuiltinContext.now]), so a reply, a test and a dry run agree. With `city`
 * ("london", "לונדון") it is the time there, and `text` says it beside the time here ([WorldClock]).
 */
class TimeNow : Builtin {
    override val id: String = "time.now"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val place = Args.text(args, "city")?.let {
            WorldClock.find(it) ?: throw ArgumentException("unknown city '$it'")
        }
        val now = place?.let { WorldClock.at(it, context.now, context.zone) } ?: context.now
        val date = now.toLocalDate()
        val weekday = HebrewText.weekday(date)
        BuiltinResult(
            data = mapOf(
                "time" to Values.hm(now.toLocalTime()),
                "date" to date.toString(),
                "datetime" to ParamValues.formatDateTime(now),
                "weekday" to weekday,
                "text" to (
                    place?.let { WorldClock.text(it, context.now, now) }
                        ?: "יום $weekday, ${HebrewText.date(date)}"
                    ),
                "city" to place?.name.orEmpty(),
            ),
        )
    }
}

/**
 * `time.until { when, from, past }` → how long it is from now to [when][invoke] (a date and time, or an hour, which is its
 * next one): `minutes`, `length` ("10 שעות ו-35 דקות") and `text` ("עד 06:00: 10 שעות ו-35 דקות."). With `past` it is
 * how long ago that hour was last, and with `from`, an hour, how long it is between the two.
 */
class TimeUntil : Builtin {
    override val id: String = "time.until"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val now = context.now.truncatedTo(ChronoUnit.MINUTES)
        val said = Args.text(args, "when") ?: throw ArgumentException("'when' is missing")
        val from = Args.text(args, "from")?.let { Values.parseTime(it) ?: throw ArgumentException("bad 'from'") }
        val past = Values.truthy(args["past"])
        val hour = Values.parseTime(said)
        val at = hour?.let {
            val start = from?.let(now.toLocalDate()::atTime) ?: now
            val same = start.toLocalDate().atTime(it)
            when {
                past -> if (same.isAfter(start)) same.minusDays(1) else same
                same.isAfter(start) -> same
                else -> same.plusDays(1)
            }
        } ?: Values.parseDateTime(said) ?: throw ArgumentException("bad 'when'")
        val start =
            from?.let { at.toLocalDate().atTime(it).let { day -> if (day.isBefore(at)) day else day.minusDays(1) } }
                ?: now
        val minutes = kotlin.math.abs(ChronoUnit.MINUTES.between(start, at))
        val length = if (minutes == 0L) "עכשיו" else HebrewText.duration(minutes * SECONDS_IN_MINUTE)
        val day = at.toLocalDate().takeIf {
            from == null &&
                ChronoUnit.HOURS.between(now, at).let { h -> h >= 24 || h <= -24 }
        }
            ?.let { HebrewText.relativeDay(it, now.toLocalDate()) + " " }.orEmpty()
        val hm = Values.hm(at.toLocalTime())
        val words = when {
            from != null -> "מ-${Values.hm(from)} עד $hm"
            at.isAfter(now) -> if (day.isEmpty()) "עד $hm" else "עד ${day}ב-$hm"
            else -> if (day.isEmpty()) "מאז $hm" else "מאז ${day}ב-$hm"
        }
        BuiltinResult(data = mapOf("minutes" to minutes, "length" to length, "text" to "$words: $length."))
    }

    private companion object {
        const val SECONDS_IN_MINUTE = 60L
    }
}

/**
 * `time.change { which }` → when the clock moves next in the phone's zone, to `summer` or to `winter` time (`which`; the
 * nearer of them without it): `date`, `time`, `which` and `text` ("עוברים לשעון קיץ ביום שישי, 26 במרץ 2027, ב-02:00…").
 * It fails in a zone that has no summer time.
 */
class TimeChange : Builtin {
    override val id: String = "time.change"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val which = Args.text(args, "which")
        val rules = context.zone.rules
        val change = generateSequence(rules.nextTransition(context.now.atZone(context.zone).toInstant())) {
            rules.nextTransition(it.instant)
        }.take(2).firstOrNull { which == null || (which == SUMMER) == it.isGap }
            ?: return@guarded BuiltinResult.fail("no summer time in ${context.zone}")
        val at = change.dateTimeBefore
        val date = at.toLocalDate()
        val days = ChronoUnit.DAYS.between(context.now.toLocalDate(), date)
        val name = if (change.isGap) "קיץ" else "חורף"
        val way = if (change.isGap) "קדימה" else "אחורה"
        BuiltinResult(
            data = mapOf(
                "date" to date.toString(),
                "time" to Values.hm(at.toLocalTime()),
                "which" to if (change.isGap) SUMMER else "winter",
                "days" to days,
                "text" to
                    "עוברים לשעון $name ביום ${HebrewText.weekday(date)}, ${HebrewText.date(date)} ${date.year}, " +
                    "ב-${Values.hm(at.toLocalTime())}: השעון זז $way. ${DayCounts.text(days)}.",
            ),
        )
    }

    private companion object {
        const val SUMMER = "summer"
    }
}

/**
 * `date.add { date, duration, past }` → `date` (`yyyy-MM-dd`), and `datetime` when [date] has a time. `duration` is in
 * seconds, or ISO-8601 (`P3D`, `PT2H`, `-P1W`); `date` defaults to now. With `past: true` a [date] after today is the
 * last one before it, for a question about what was (U76): a weekday a week earlier ("כמה צעדים עשיתי ביום ראשון",
 * said on Monday, is yesterday), any other date a year earlier.
 */
class DateAdd : Builtin {
    override val id: String = "date.add"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val text = Args.text(args, "date")
        val start: LocalDateTime = when {
            text == null -> context.now
            else -> Values.parseDateTime(text) ?: Args.date(args, "date", context.now)!!.atStartOfDay()
        }.let { if (Values.truthy(args["past"])) lastBefore(it, context.now.toLocalDate()) else it }
        val hasTime = text == null || Values.parseDateTime(text) != null
        val result = add(start, args["duration"] ?: throw ArgumentException("'duration' is missing"))
        val data = mutableMapOf<String, Any?>("date" to result.toLocalDate().toString())
        if (hasTime) data["datetime"] = ParamValues.formatDateTime(result)
        data["text"] = HebrewText.relativeDay(
            result.toLocalDate(),
            context.now.toLocalDate(),
        )
        BuiltinResult(data = data)
    }

    /** [at] when it is not after [today], else the last time before today that it could mean. */
    private fun lastBefore(at: LocalDateTime, today: java.time.LocalDate): LocalDateTime = when {
        !at.toLocalDate().isAfter(today) -> at
        at.toLocalDate().isBefore(today.plusDays(DAYS_IN_WEEK)) -> at.minusWeeks(1)
        else -> at.minusYears(1)
    }

    private fun add(start: LocalDateTime, duration: Any): LocalDateTime {
        Values.toNumber(duration)?.let { return start.plusSeconds(it.toLong()) }
        val text = Values.text(duration).trim()
        val negative = text.startsWith("-")
        val iso = text.removePrefix("-").removePrefix("+").uppercase()
        val (datePart, timePart) = if ('T' in
            iso
        ) {
            iso.substringBefore('T') to "PT" + iso.substringAfter('T')
        } else {
            iso to null
        }
        return try {
            var result = start
            if (datePart.length > 1) {
                val period = Period.parse(datePart)
                result = if (negative) result.minus(period) else result.plus(period)
            }
            if (timePart != null) {
                val time = Duration.parse(timePart)
                result = if (negative) result.minus(time) else result.plus(time)
            }
            result
        } catch (e: java.time.format.DateTimeParseException) {
            throw ArgumentException("'duration' is not seconds or an ISO-8601 duration: '$text'")
        }
    }

    private companion object {
        const val DAYS_IN_WEEK = 7L
    }
}

/** Hebrew phrases for a number of days from today. */
internal object DayCounts {
    fun text(days: Long): String = when {
        days == 0L -> "היום"
        days == 1L -> "מחר"
        days == 2L -> "מחרתיים"
        days == -1L -> "אתמול"
        days > 0 -> "עוד ${count(days)}"
        else -> "לפני ${count(abs(days))}"
    }

    fun count(days: Long): String = when (days) {
        1L -> "יום אחד"
        2L -> "יומיים"
        else -> "$days ימים"
    }

    /** "בעוד שבוע", "עוד 3 ימים" for [date] seen from [today]. */
    fun until(date: LocalDate, today: LocalDate): String = text(ChronoUnit.DAYS.between(today, date))
}
