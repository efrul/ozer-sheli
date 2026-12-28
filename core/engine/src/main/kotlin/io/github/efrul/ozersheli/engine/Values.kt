package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.skills.JsonValues
import io.github.efrul.ozersheli.skills.ParamValues
import kotlinx.serialization.json.JsonElement
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.floor

/** The current time as a value: `{now.time}`, `{now.date}`, `{now.hour}`, `{now.hebdate}`. */
data class NowValue(val dateTime: LocalDateTime)

/**
 * The value of a contact, app, place or list param: the words that were said ([query]), plus any [fields] a resolver
 * added. `{x}` gives the spoken text, and so does `{x.query}`, unless the resolver knows what to look for in its place
 * ([WHERE]): "סבתא" is a place the user saved, and a map app is asked for its address. Builtins receive the text.
 */
data class EntityValue(val query: String, val fields: Map<String, Any?> = emptyMap()) {
    /** What `{x.query}` gives: [WHERE] when a resolver found it. */
    val searched: String get() = fields[WHERE]?.toString()?.takeIf { it.isNotBlank() } ?: query

    companion object {
        /** The field with what other apps look for in place of the spoken text: the address of a saved place. */
        const val WHERE = "where"
    }
}

/** Formats dates of the Hebrew calendar (core:builtins provides it): `ו׳ בטבת תשפ״ז`, or `ו׳ בטבת` without the year. */
fun interface HebrewDateFormatter {
    fun format(date: LocalDate, withYear: Boolean): String
}

/**
 * Named values visible to templates and expressions: params, step results (by id and `as` name), `trigger`, `now`.
 * Lookups follow dotted paths; fields of times, dates, durations and entities are computed (see [ValueFields]).
 */
class Scope(private val values: Map<String, Any?>, private val fields: ValueFields = ValueFields()) {
    /** True when [name] is defined (even with a null value). */
    operator fun contains(name: String): Boolean = name in values

    val names: Set<String> get() = values.keys

    /** The value at [path], or null when any part is missing. */
    fun lookup(path: List<String>): Any? {
        if (path.isEmpty()) return null
        var current: Any? = values[path[0]] ?: return null
        for (part in path.drop(1)) {
            current = fields.field(current, part) ?: return null
        }
        return current
    }

    /** A scope with [extra] values added (or replaced). */
    fun with(extra: Map<String, Any?>): Scope = Scope(values + extra, fields)

    fun with(name: String, value: Any?): Scope = with(mapOf(name to value))

    companion object {
        /** A scope with `now` and the given values. */
        fun of(values: Map<String, Any?>, now: LocalDateTime, fields: ValueFields = ValueFields()): Scope =
            Scope(values + ("now" to NowValue(now)), fields)
    }
}

/**
 * Field access on runtime values. Maps and lists are read directly; strings that look like a time (`07:30`), a date
 * (`2026-12-17`) or a date-time get computed fields; numbers have duration fields (they are seconds).
 *
 * | value | fields |
 * |---|---|
 * | time | `hour`, `minute`, `second`, `hm` |
 * | date | `year`, `month`, `day`, `weekday` (Sunday = 1), `weekdayName`, `hebrew` (with the year), `hebdate` |
 * | date-time | the date and time fields, `time`, `date`, `epochMillis`, `epochSeconds` |
 * | number (seconds) | `seconds`, `minutes`, `hours`, `days`, `human` |
 * | entity | `query` (the spoken text, or the address of a saved place), and fields a resolver added |
 * | contact map | `name`, `phone`, `phoneDigits`, `intl` (computed from `phone` when missing), `found` |
 * | list | `size`, `first`, `last`, an index |
 *
 * @param hebrewDates formats Hebrew calendar dates; null leaves `hebrew` and `hebdate` empty.
 * @param zone the time zone `epochMillis` and `epochSeconds` are read in, asked at each reading: the device's as it is
 *   then by default, since a phone that moves to another time zone keeps its process.
 */
class ValueFields(val hebrewDates: HebrewDateFormatter? = null, zone: () -> ZoneId = { ZoneId.systemDefault() }) {
    /** With the fixed time zone [zone], as in tests and the CLI. */
    constructor(hebrewDates: HebrewDateFormatter? = null, zone: ZoneId) : this(hebrewDates, { zone })

    private val zoneNow = zone

    /** The time zone `epochMillis` and `epochSeconds` are read in now. */
    val zone: ZoneId get() = zoneNow()

    /** These fields with [hebrewDates] instead, in the same time zone. */
    fun withHebrewDates(hebrewDates: HebrewDateFormatter?): ValueFields = ValueFields(hebrewDates, zoneNow)

    /** The field [name] of [value], or null when it has none. */
    fun field(value: Any?, name: String): Any? = when (value) {
        null -> null
        is NowValue -> dateTimeField(value.dateTime, name)
        is EntityValue -> if (name == "query") value.searched else value.fields[name] ?: entityAlias(value, name)
        is Map<*, *> -> mapField(value, name)
        is List<*> -> listField(value, name)
        is String -> stringField(value, name)
        is Number -> durationField(value.toDouble(), name)
        else -> null
    }

    private fun entityAlias(entity: EntityValue, name: String): Any? =
        if (name == "name" || name == "label" || name == "text") entity.query else null

    private fun mapField(map: Map<*, *>, name: String): Any? {
        if (map.containsKey(name)) return map[name]
        val phone = map["phone"]?.toString()
        return when (name) {
            "name" -> map["label"] ?: map["query"]
            "label" -> map["name"] ?: map["query"]
            "query" -> map["name"] ?: map["label"]
            "phoneDigits" -> phone?.let { Phones.digits(it) }
            "intl" -> phone?.let { Phones.international(it) }
            "found" -> map.isNotEmpty()
            else -> null
        }
    }

    private fun listField(list: List<*>, name: String): Any? = when (name) {
        "size", "count", "length" -> list.size.toLong()
        "first" -> list.firstOrNull()
        "last" -> list.lastOrNull()
        else -> name.toIntOrNull()?.let { list.getOrNull(it) }
    }

    private fun stringField(text: String, name: String): Any? {
        Values.parseTime(text)?.let { return timeField(it, name) }
        Values.parseDate(text)?.let { return dateField(it, name) }
        Values.parseDateTime(text)?.let { return dateTimeField(it, name) }
        return when (name) {
            "length" -> text.length.toLong()
            else -> null
        }
    }

    private fun timeField(time: LocalTime, name: String): Any? = when (name) {
        "hour" -> time.hour.toLong()
        "minute" -> time.minute.toLong()
        "second" -> time.second.toLong()
        "hm", "time" -> Values.hm(time)
        else -> null
    }

    private fun dateField(date: LocalDate, name: String): Any? = when (name) {
        "dayOnly" -> true

        // A day alone is its noon, which falls on the same day also in an app that reads it in UTC.
        "epochMillis" -> date.atTime(LocalTime.NOON).atZone(zone).toInstant().toEpochMilli()

        "year" -> date.year.toLong()

        "month" -> date.monthValue.toLong()

        "day" -> date.dayOfMonth.toLong()

        "weekday" -> ParamValues.weekdayNumber(date.dayOfWeek).toLong()

        "weekdayName" -> HebrewText.weekday(date)

        "hebrew" -> hebrewDates?.format(date, withYear = true)

        "hebdate" -> hebrewDates?.format(date, withYear = false)

        "date" -> date.toString()

        else -> null
    }

    private fun dateTimeField(dateTime: LocalDateTime, name: String): Any? = when (name) {
        "dayOnly" -> false
        "time" -> Values.hm(dateTime.toLocalTime())
        "datetime" -> ParamValues.formatDateTime(dateTime)
        "epochMillis" -> dateTime.atZone(zone).toInstant().toEpochMilli()
        "epochSeconds" -> dateTime.atZone(zone).toEpochSecond()
        "hour", "minute", "second", "hm" -> timeField(dateTime.toLocalTime(), name)
        else -> dateField(dateTime.toLocalDate(), name)
    }

    private fun durationField(seconds: Double, name: String): Any? = when (name) {
        "seconds" -> Values.number(seconds)
        "minutes" -> floor(seconds / 60).toLong()
        "hours" -> floor(seconds / 3600).toLong()
        "days" -> floor(seconds / 86_400).toLong()
        "human" -> HebrewText.duration(seconds.toLong())
        else -> null
    }
}

/** Conversions and display of runtime values. */
object Values {
    // With the calendar a date was said by, or without it (`ParamValues.calendarOf`).
    private val dateTimePattern =
        Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?(\\[u-ca=[a-z]+])?$")
    private val datePattern = Regex("^\\d{4}-\\d{2}-\\d{2}(\\[u-ca=[a-z]+])?$")

    /** The letters of "08:00/20:00", an hour of an `as_said` param. */
    private const val MOST_IN_TIME = 11

    /** An hour, or the first of two ("08:00/20:00"). */
    fun parseTime(text: String): LocalTime? = if (text.length in 4..MOST_IN_TIME) ParamValues.parseTime(text) else null

    fun parseDate(text: String): LocalDate? = ParamValues.withoutCalendar(text).takeIf { datePattern.matches(text) }
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    fun parseDateTime(text: String): LocalDateTime? =
        ParamValues.withoutCalendar(text).takeIf { dateTimePattern.matches(text) }
            ?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }

    fun hm(time: LocalTime): String = "%02d:%02d".format(time.hour, time.minute)

    /** Whole numbers as Long, others as Double. */
    fun number(value: Double): Any = if (value == floor(value) && abs(value) < 1e15) value.toLong() else value

    fun toNumber(value: Any?): Double? = when (value) {
        is Number -> value.toDouble()
        is String -> value.trim().removeSuffix("%").toDoubleOrNull()
        else -> null
    }

    /** Plain Kotlin value of a JSON value. */
    fun fromJson(element: JsonElement?): Any? = JsonValues.toKotlin(element)

    /** JSON of a runtime value, for reports and plans. Entities become `{query, …}`, `now` an ISO date-time. */
    fun toJson(value: Any?): JsonElement = JsonValues.fromKotlin(plain(value, keepEntities = true))

    /**
     * The plain Kotlin value that builtins receive (String, Long, Double, Boolean, List, Map or null): entities become
     * their text (or a `{query, …}` map with [keepEntities]), `now` an ISO date-time, nested values likewise.
     */
    fun plain(value: Any?, keepEntities: Boolean = false): Any? = when (value) {
        is EntityValue -> if (keepEntities) mapOf("query" to value.query) + value.fields else value.query
        is NowValue -> ParamValues.formatDateTime(value.dateTime.truncatedTo(ChronoUnit.MINUTES))
        is Int -> value.toLong()
        is Float -> value.toDouble()
        is Map<*, *> -> value.entries.associate { (k, v) -> k.toString() to plain(v, keepEntities) }
        is Collection<*> -> value.map { plain(it, keepEntities) }
        else -> value
    }

    /** Truthiness of conditions: null, false, 0, "" and empty collections are false. */
    fun truthy(value: Any?): Boolean = when (value) {
        null -> false
        is Boolean -> value
        is Number -> value.toDouble() != 0.0
        is String -> value.isNotEmpty() && value != "false"
        is EntityValue -> value.query.isNotEmpty()
        is Collection<*> -> value.isNotEmpty()
        is Map<*, *> -> value.isNotEmpty()
        else -> true
    }

    /** Text of a value inside a sentence: numbers without `.0`, lists joined, entities as said, maps by name. */
    fun text(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is EntityValue -> value.query
        is Double -> if (value == floor(value) && abs(value) < 1e15) value.toLong().toString() else value.toString()
        is Float -> text(value.toDouble())
        is Number -> value.toString()
        is NowValue -> ParamValues.formatDateTime(value.dateTime.truncatedTo(ChronoUnit.MINUTES))
        is Map<*, *> -> TEXT_KEYS.firstNotNullOfOrNull { value[it] }?.let { text(it) }.orEmpty()
        is Collection<*> -> value.joinToString(", ") { text(it) }
        else -> value.toString()
    }

    private val TEXT_KEYS = listOf("name", "label", "title", "text", "query", "summary")

    /** Loose equality of conditions: numbers by value (also numeric strings), other values structurally. */
    fun equal(a: Any?, b: Any?): Boolean {
        if (a == null || b == null) return a == null && b == null
        if (a is Boolean || b is Boolean) return a == b || a.toString() == b.toString()
        val x = toNumber(a)
        val y = toNumber(b)
        if (x != null && y != null && (a is Number || b is Number)) return x == y
        if (a is Number && b is Number) return a.toDouble() == b.toDouble()
        return when {
            a is String && b is String -> a == b
            a is Map<*, *> || b is Map<*, *> || a is EntityValue || b is EntityValue -> text(a) == text(b)
            else -> a == b
        }
    }

    /** Order of two values for `<`, or null when they cannot be ordered. Strings compare as text (times, dates). */
    fun compare(a: Any?, b: Any?): Int? {
        val x = toNumber(a)
        val y = toNumber(b)
        if (x != null && y != null) return x.compareTo(y)
        if (a is String && b is String) return a.compareTo(b)
        return null
    }
}

/** Phone number helpers for computed contact fields. */
object Phones {
    fun digits(phone: String): String = phone.filter { it.isDigit() }

    /** E.164 digits without `+` for Israeli numbers (`0501234567` → `972501234567`), else the digits as they are. */
    fun international(phone: String): String {
        val trimmed = phone.trim()
        val digits = digits(trimmed)
        return when {
            trimmed.startsWith("+") -> digits
            digits.startsWith("00") -> digits.drop(2)
            digits.startsWith("0") && digits.length in 9..10 -> "972" + digits.drop(1)
            else -> digits
        }
    }
}

/** Hebrew wording of dates, times and durations, gender-neutral. */
object HebrewText {
    val MONTHS = listOf(
        "ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי", "אוגוסט", "ספטמבר", "אוקטובר", "נובמבר", "דצמבר",
    )

    /** Weekday names, Sunday first. */
    val WEEKDAYS = listOf("ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת")

    fun weekday(date: LocalDate): String = WEEKDAYS[ParamValues.weekdayNumber(date.dayOfWeek) - 1]

    /**
     * When something repeats on [days] (numbers 1–7, Sunday = 1, as a `weekdays` param holds them): `כל יום`,
     * `בימי חול` (Sunday to Thursday), `בסופי שבוע`, `כל יום ראשון`, `כל שבת`, `בימי ראשון ושלישי`.
     */
    fun everyDays(days: Set<Int>): String {
        val sorted = days.filter { it in 1..7 }.sorted()
        val names = sorted.map { WEEKDAYS[it - 1] }
        return when {
            sorted.isEmpty() -> ""
            sorted.size == 7 -> "כל יום"
            sorted == listOf(1, 2, 3, 4, 5) -> "בימי חול"
            sorted == listOf(6, 7) -> "בסופי שבוע"
            sorted == listOf(7) -> "כל שבת"
            sorted.size == 1 -> "כל יום ${names[0]}"
            else -> "בימי " + names.dropLast(1).joinToString(", ") + " ו" + names.last()
        }
    }

    /** `16 בדצמבר`, with the year when it is not [today]'s year. */
    fun date(date: LocalDate, today: LocalDate? = null): String {
        val base = "${date.dayOfMonth} ב${MONTHS[date.monthValue - 1]}"
        return if (today != null && today.year != date.year) "$base ${date.year}" else base
    }

    /** `היום`, `מחר`, `מחרתיים`, `אתמול`, `ביום שישי`, `בשבת`, or `ב-17 בדצמבר`. */
    fun relativeDay(date: LocalDate, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(today, date)
        return when (days) {
            0L -> "היום"
            1L -> "מחר"
            2L -> "מחרתיים"
            -1L -> "אתמול"
            -2L -> "שלשום"
            in 3L..6L -> if (weekday(date) == "שבת") "בשבת" else "ביום ${weekday(date)}"
            else -> "ב-${date(date, today)}"
        }
    }

    /** `מחר ב-08:00`, `היום ב-20:30`, `ביום שישי ב-07:00`. */
    fun dateTime(dateTime: LocalDateTime, now: LocalDateTime): String =
        "${relativeDay(dateTime.toLocalDate(), now.toLocalDate())} ב-${Values.hm(dateTime.toLocalTime())}"

    /** Durations: `דקה`, `שתי דקות`, `10 דקות`, `רבע שעה`, `שעה וחצי`, `שעתיים ו-5 דקות`, `3 ימים`. */
    fun duration(totalSeconds: Long): String {
        if (totalSeconds <= 0) return "0 שניות"
        val days = totalSeconds / 86_400
        val hours = totalSeconds % 86_400 / 3600
        val minutes = totalSeconds % 3600 / 60
        val seconds = totalSeconds % 60
        if (days == 0L && seconds == 0L) {
            when {
                hours == 0L && minutes == 15L -> return "רבע שעה"
                hours == 0L && minutes == 30L -> return "חצי שעה"
                hours > 0L && minutes == 30L -> return "${unit(hours, "שעה", "שעתיים", "שעות")} וחצי"
            }
        }
        val parts =
            listOfNotNull(
                days.takeIf { it > 0 }?.let { unit(it, "יום", "יומיים", "ימים") },
                hours.takeIf { it > 0 }?.let { unit(it, "שעה", "שעתיים", "שעות") },
                minutes.takeIf { it > 0 }?.let { unit(it, "דקה", "שתי דקות", "דקות") },
                seconds.takeIf { it > 0 }?.let { unit(it, "שנייה", "שתי שניות", "שניות") },
            )
        return join(parts)
    }

    /** Joins with "ו": `א, ב ו-ג`. A part that starts with a digit gets `ו-`. */
    fun join(parts: List<String>): String = when (parts.size) {
        0 -> ""
        1 -> parts[0]
        else -> parts.dropLast(1).joinToString(", ") + " " + and(parts.last())
    }

    private fun and(word: String): String = if (word.first().isDigit()) "ו-$word" else "ו$word"

    private fun unit(n: Long, one: String, two: String, many: String): String = when (n) {
        1L -> one
        2L -> two
        else -> "$n $many"
    }
}
