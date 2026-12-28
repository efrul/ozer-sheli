package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.SaidCalendar
import io.github.efrul.ozersheli.nlu.SlotValue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Period
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * The plan-argument form of slot values (docs/skills-system/pack-format.md §5.1): time `HH:mm` (of an `as_said` param
 * that may be of the morning or of the evening, both: `08:00/20:00`), date `yyyy-MM-dd`,
 * datetime ISO-8601 local (of an `as_said` param: a day alone when no time was said, and the calendar it was said by as
 * the tag of RFC 9557, `2027-01-05[u-ca=hebrew]`), duration in seconds, weekdays as numbers (Sunday = 1), entities as `{query}` objects.
 * Also compares expected values of examples, tests and the benchmark with recognized values.
 */
object ParamValues {
    fun toJson(value: SlotValue): JsonElement = when (value) {
        is SlotValue.Text -> JsonPrimitive(value.value)
        is SlotValue.Number -> number(value.value)
        is SlotValue.Duration -> JsonPrimitive(value.seconds)
        is SlotValue.Time -> JsonPrimitive(formatTime(value.time) + value.other?.let { "/${formatTime(it)}" }.orEmpty())
        is SlotValue.Date -> JsonPrimitive(value.date.toString())
        is SlotValue.DateTime -> JsonPrimitive(formatSaid(value))
        is SlotValue.Weekdays -> JsonArray(value.days.map { weekdayNumber(it) }.sorted().map { JsonPrimitive(it) })
        is SlotValue.Bool -> JsonPrimitive(value.value)
        is SlotValue.Enum -> JsonPrimitive(value.id)
        is SlotValue.Entity -> buildJsonObject { put("query", value.query) }
    }

    fun toJson(params: Map<String, SlotValue>): Map<String, JsonElement> = params.mapValues { (_, v) -> toJson(v) }

    /** Whole numbers become integers (`3`, not `3.0`). */
    fun number(value: Double): JsonPrimitive =
        if (value == Math.rint(value) && abs(value) < 1e15) JsonPrimitive(value.toLong()) else JsonPrimitive(value)

    fun formatTime(time: LocalTime): String = if (time.second == 0 && time.nano == 0) {
        "%02d:%02d".format(time.hour, time.minute)
    } else {
        "%02d:%02d:%02d".format(time.hour, time.minute, time.second)
    }

    fun formatDateTime(dateTime: LocalDateTime): String =
        "${dateTime.toLocalDate()}T${formatTime(dateTime.toLocalTime())}"

    private fun formatSaid(value: SlotValue.DateTime): String {
        val at = if (value.dayOnly) value.dateTime.toLocalDate().toString() else formatDateTime(value.dateTime)
        return at + when (value.calendar) {
            SaidCalendar.HEBREW -> HEBREW_TAG
            SaidCalendar.GREGORIAN -> GREGORIAN_TAG
            null -> ""
        }
    }

    /** The calendar that the date in [text] was said by, or null when it does not say. */
    fun calendarOf(text: String): SaidCalendar? = when {
        text.endsWith(HEBREW_TAG) -> SaidCalendar.HEBREW
        text.endsWith(GREGORIAN_TAG) -> SaidCalendar.GREGORIAN
        else -> null
    }

    /** [text] without the tag of [calendarOf]. */
    fun withoutCalendar(text: String): String = text.removeSuffix(HEBREW_TAG).removeSuffix(GREGORIAN_TAG)

    private const val HEBREW_TAG = "[u-ca=hebrew]"
    private const val GREGORIAN_TAG = "[u-ca=gregory]"

    /** Sunday = 1 … Saturday = 7. */
    fun weekdayNumber(day: DayOfWeek): Int = day.value % 7 + 1

    fun weekdayOf(number: Int): DayOfWeek = DayOfWeek.of((number + 5) % 7 + 1)

    /** `HH:mm`, or the first of the two hours of an `as_said` param (`08:00/20:00`, [parseTimes]). */
    fun parseTime(text: String): LocalTime? = parseTimes(text).firstOrNull()

    /** The hours that a value of a time may be: two when an `as_said` param was said without a part of the day. */
    fun parseTimes(text: String): List<LocalTime> {
        val times = text.split('/').map(::oneTime)
        return if (times.size > 2 || null in times) emptyList() else times.filterNotNull()
    }

    private fun oneTime(text: String): LocalTime? {
        val m = Regex("^(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$").matchEntire(text.trim()) ?: return null
        val (h, min, s) = m.destructured
        return runCatching { LocalTime.of(h.toInt(), min.toInt(), s.ifEmpty { "0" }.toInt()) }.getOrNull()
    }

    /** ISO date, or relative to [now] (`+P1D`, `-P2D`). */
    fun parseDate(text: String, now: LocalDateTime): LocalDate? {
        val t = withoutCalendar(text.trim())
        relative(t)?.let { (sign, rest) ->
            return runCatching { now.toLocalDate().plus(Period.parse(rest).multipliedBy(sign)) }.getOrNull()
        }
        return runCatching { LocalDate.parse(t) }.getOrNull() ?: parseDateTime(t, now)?.toLocalDate()
    }

    /** ISO local date-time (with or without seconds), or relative to [now] (`+PT15M`, `+P1DT2H`). */
    fun parseDateTime(text: String, now: LocalDateTime): LocalDateTime? {
        val t = withoutCalendar(text.trim())
        relative(t)?.let { (sign, rest) -> return plusIso(now, rest, sign) }
        return try {
            LocalDateTime.parse(t)
        } catch (e: DateTimeParseException) {
            runCatching { java.time.OffsetDateTime.parse(t).toLocalDateTime() }.getOrNull()
        }
    }

    /** Seconds from a number, an ISO duration (`PT10M`, `P1D`) or a signed one (`+PT10M`). */
    fun parseDurationSeconds(element: JsonElement): Long? {
        val primitive = element as? JsonPrimitive ?: return null
        if (primitive is JsonNull) return null
        val text = primitive.content.trim()
        text.toDoubleOrNull()?.let { return it.toLong() }
        val (sign, iso) = relative(text) ?: (1 to text)
        runCatching { return Duration.parse(iso).seconds * sign }
        // Months and years have no fixed length; use their average (as java.time does).
        return runCatching {
            Period.parse(iso).let { (it.toTotalMonths() * 2_629_746L + it.days * 86_400L) * sign }
        }.getOrNull()
    }

    private fun relative(text: String): Pair<Int, String>? = when {
        text.startsWith("+P") -> 1 to text.substring(1)
        text.startsWith("-P") -> -1 to text.substring(1)
        else -> null
    }

    private fun plusIso(base: LocalDateTime, iso: String, sign: Int): LocalDateTime? {
        val t = iso.indexOf('T')
        return runCatching {
            if (t < 0) {
                base.plus(Period.parse(iso).multipliedBy(sign))
            } else {
                val datePart = iso.substring(0, t)
                val withPeriod = if (datePart == "P") base else base.plus(Period.parse(datePart).multipliedBy(sign))
                withPeriod.plus(Duration.parse("P" + iso.substring(t)).multipliedBy(sign.toLong()))
            }
        }.getOrNull()
    }

    /**
     * True when [actual] satisfies [expected]. Partial objects are fine; times, dates and durations are compared as
     * values (`"7:00"` = `"07:00"`, `600` = `"PT10M"`); relative expectations (`+PT15M`) are resolved against [now];
     * an entity `{query}` matches its query text.
     */
    fun matches(expected: JsonElement, actual: JsonElement?, type: ParamType?, now: LocalDateTime): Boolean {
        if (expected is JsonNull) return actual == null || actual is JsonNull
        if (actual == null || actual is JsonNull) return false
        if (expected is JsonObject) {
            val obj = actual as? JsonObject ?: return false
            return expected.all { (k, v) -> matches(v, obj[k], null, now) }
        }
        if (actual is JsonObject && expected is JsonPrimitive) {
            val query = (actual["query"] ?: actual["name"]) as? JsonPrimitive ?: return false
            return normalizeText(expected.content) == normalizeText(query.content)
        }
        if (expected is JsonArray) {
            val list = actual as? JsonArray ?: return false
            if (type == ParamType.WEEKDAYS) return contents(expected).toSet() == contents(list).toSet()
            return list.size == expected.size && expected.indices.all { matches(expected[it], list[it], null, now) }
        }
        val e = expected as JsonPrimitive
        val a = actual as? JsonPrimitive ?: return false
        return when (type) {
            ParamType.TIME -> sameOrText(parseTime(e.content), parseTime(a.content), e, a)

            ParamType.DATE -> sameOrText(parseDate(e.content, now), parseDate(a.content, now), e, a)

            // A day alone (`as_said`) is not the same as that day at some hour.
            ParamType.DATETIME -> if (isDay(e.content) || isDay(a.content)) {
                isDay(e.content) && isDay(a.content) && parseDate(e.content, now) == parseDate(a.content, now)
            } else {
                sameOrText(
                    parseDateTime(e.content, now)?.truncatedTo(ChronoUnit.MINUTES),
                    parseDateTime(a.content, now)?.truncatedTo(ChronoUnit.MINUTES),
                    e,
                    a,
                )
            }

            ParamType.DURATION -> sameOrText(parseDurationSeconds(e), parseDurationSeconds(a), e, a)

            ParamType.NUMBER, ParamType.INTEGER, ParamType.PERCENT -> numbersEqual(e, a)

            ParamType.BOOLEAN -> e.booleanOrNull != null && e.booleanOrNull == a.booleanOrNull

            null -> numbersEqual(e, a) || normalizeText(e.content) == normalizeText(a.content)

            else -> normalizeText(e.content) == normalizeText(a.content)
        }
    }

    private fun isDay(text: String): Boolean = runCatching { LocalDate.parse(withoutCalendar(text.trim())) }.isSuccess

    private fun contents(list: JsonArray): List<String> = list.mapNotNull { (it as? JsonPrimitive)?.content }

    private fun <T> sameOrText(expected: T?, actual: T?, e: JsonPrimitive, a: JsonPrimitive): Boolean {
        if (expected != null && actual != null) return expected == actual
        return normalizeText(e.content) == normalizeText(a.content)
    }

    private fun numbersEqual(e: JsonPrimitive, a: JsonPrimitive): Boolean {
        val x = e.content.trim().removeSuffix("%").toDoubleOrNull() ?: e.doubleOrNull ?: return false
        val y = a.content.trim().removeSuffix("%").toDoubleOrNull() ?: a.doubleOrNull ?: return false
        return abs(x - y) < 1e-9 * maxOf(1.0, abs(x))
    }

    /** Text comparison key: NFC, no niqqud or direction marks, unified quotes, single spaces, no edge punctuation. */
    fun normalizeText(text: String): String = Normalizer
        .normalize(text, Normalizer.Form.NFC)
        .replace(Regex("[\\u0591-\\u05C7\\u200E\\u200F\\u202A-\\u202E]"), "")
        .replace(Regex("[\"“”]"), "״")
        .replace(Regex("['’`´]"), "׳")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('.', ',', '!', '?', ':', ';')
        .trim()
        .lowercase()
}
