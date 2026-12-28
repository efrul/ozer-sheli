package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.skills.ParamValues
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeParseException

/**
 * Reading builtin arguments. Values arrive as plain Kotlin values (Contracts.kt): String, Long, Double, Boolean, List,
 * Map or null. Rendered templates are strings, so numbers and booleans are also accepted as text, and object
 * parameters (`list`, `app`, `contact`) as a map or as their name.
 */
internal object Args {
    fun string(args: Map<String, Any?>, key: String): String? = when (val v = args[key]) {
        null -> null

        is String -> v.trim().takeIf { it.isNotEmpty() }

        is Map<*, *> -> (v["name"] ?: v["label"] ?: v["query"] ?: v["text"])?.toString()?.trim()?.takeIf {
            it.isNotEmpty()
        }

        else -> v.toString().trim().takeIf { it.isNotEmpty() }
    }

    /** Weekday numbers, Sunday = 1, as a `weekdays` param holds them; empty without any. */
    fun weekdays(args: Map<String, Any?>, key: String): Set<Int> = (args[key] as? List<*>).orEmpty()
        .mapNotNull { it?.toString()?.toDoubleOrNull()?.toInt()?.takeIf { day -> day in 1..7 } }
        .toSortedSet()

    fun long(args: Map<String, Any?>, key: String): Long? = when (val v = args[key]) {
        is Number -> v.toLong()
        is String -> v.trim().removeSuffix("%").toDoubleOrNull()?.toLong()
        is Map<*, *> -> (v["id"] as? Number)?.toLong() ?: v["id"]?.toString()?.toLongOrNull()
        else -> null
    }

    fun int(args: Map<String, Any?>, key: String): Int? = long(args, key)?.toInt()

    fun double(args: Map<String, Any?>, key: String): Double? = when (val v = args[key]) {
        is Number -> v.toDouble()
        is String -> v.trim().removeSuffix("%").toDoubleOrNull()
        else -> null
    }

    fun bool(args: Map<String, Any?>, key: String): Boolean? = when (val v = args[key]) {
        is Boolean -> v

        is String -> when (v.trim().lowercase()) {
            "true", "yes", "on", "1", "כן" -> true
            "false", "no", "off", "0", "לא" -> false
            else -> null
        }

        is Number -> v.toInt() != 0

        else -> null
    }

    /** A map parameter's field (`list.id`, `app.package`). */
    fun field(args: Map<String, Any?>, key: String, field: String): Any? = (args[key] as? Map<*, *>)?.get(field)

    /** A list of strings: a real list, or one string split into items ("חלב, ביצים ולחם"). */
    fun items(args: Map<String, Any?>, key: String): List<String> = when (val v = args[key]) {
        null -> emptyList()
        is List<*> -> v.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
        else -> ItemSplitter.split(v.toString())
    }

    /**
     * A point in time: ISO-8601 local or offset date-time, `HH:mm` (today, or tomorrow if passed), `yyyy-MM-dd`
     * (09:00), epoch milliseconds, or a `datetime` object with `epochMillis`.
     */
    fun instant(args: Map<String, Any?>, key: String, now: LocalDateTime, zone: ZoneId): Instant? {
        val v = args[key] ?: return null
        if (v is Number) return Instant.ofEpochMilli(v.toLong())
        if (v is Map<*, *>) {
            (v["epochMillis"] as? Number)?.let { return Instant.ofEpochMilli(it.toLong()) }
            return v["iso"]?.toString()?.let { parseInstant(it, now, zone) }
        }
        return parseInstant(v.toString(), now, zone)
    }

    fun parseInstant(text: String, now: LocalDateTime, zone: ZoneId): Instant? {
        val s = ParamValues.withoutCalendar(text.trim())
        if (s.isEmpty()) return null
        s.toLongOrNull()?.takeIf { it > 100_000_000_000L }?.let { return Instant.ofEpochMilli(it) }
        return tryParse { OffsetDateTime.parse(s).toInstant() }
            ?: tryParse { ZonedDateTime.parse(s).toInstant() }
            ?: tryParse { Instant.parse(s) }
            ?: tryParse { LocalDateTime.parse(s).atZone(zone).toInstant() }
            ?: tryParse {
                val time = LocalTime.parse(s)
                val today = now.toLocalDate().atTime(time)
                (if (today.isAfter(now)) today else today.plusDays(1)).atZone(zone).toInstant()
            }
            ?: tryParse { LocalDate.parse(s).atTime(9, 0).atZone(zone).toInstant() }
    }

    private inline fun <T> tryParse(block: () -> T): T? = try {
        block()
    } catch (_: DateTimeParseException) {
        null
    }
}

/**
 * Splits spoken list items: "חלב, ביצים ולחם" → [חלב, ביצים, לחם] (docs/design/screens.md §6). Commas always split,
 * and so does a full stop after a word: the speech engine writes one where the voice rests ("גזר. חסה. לחם").
 * The conjunction ו splits too ("חלב ולחם", "ו-2 לחם"), except in words that start with ו ("וניל", "ופלים") and in
 * the half of a quantity ("קילו וחצי עגבניות").
 */
internal object ItemSplitter {
    private val WORDS_STARTING_WITH_VAV = setOf(
        "וניל", "ופל", "ופלים", "ורד", "ורדים", "ויטמין", "ויטמינים", "וודקה", "ויסקי", "וזלין", "ווקום", "וופל",
        "וופלים", "וריד", "ויילון", "וילון", "וילונות", "ועד", "וטרינר", "ווי", "וחצי", "ורבע",
    )

    /** Not of "1.5 ליטר חלב", "ק. מ." or "1. חלב". */
    private val REST = Regex("""(?<=\p{L}[\p{L}׳״'"])\.\s+""")

    fun split(text: String): List<String> = text
        .split(',', '،', '\n', ';')
        .flatMap { it.split(REST) }
        .flatMap(::splitConjunction)
        .map { it.trim().trim('.', '!', '?') }
        .filter { it.isNotEmpty() }
        .flatMap(KnownItems::split)

    private fun splitConjunction(part: String): List<String> {
        val words = part.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2) return listOf(part)
        val result = mutableListOf<MutableList<String>>(mutableListOf(words.first()))
        for (word in words.drop(1)) {
            val isConjunction = word.length > 2 && word.startsWith("ו") && word !in WORDS_STARTING_WITH_VAV &&
                !word.startsWith("וו")
            if (isConjunction) {
                // "ו-2 לחם": the hyphen after ו before a number or a foreign word is not part of the item.
                result += mutableListOf(word.removePrefix("ו").trimStart('-', '־'))
            } else {
                result.last() += word
            }
        }
        return result.map { it.joinToString(" ") }
    }
}

/** A prefix letter on a name: "לאמא", and "ל-050-123-4567" or "ל-David" for anything that is not a Hebrew word. */
internal fun hebrewPrefix(letter: String, word: String): String =
    if (word.firstOrNull()?.let { it in 'א'..'ת' } == true) letter + word else "$letter-$word"

/** Builds a Hebrew enumeration: "חלב", "חלב ולחם", "חלב, ביצים ולחם", and "חלב ו-10 פיתות" before a number. */
internal fun hebrewJoin(items: List<String>): String = when (items.size) {
    0 -> ""
    1 -> items[0]
    else -> items.dropLast(1).joinToString(", ") + " " + hebrewPrefix("ו", items.last())
}
