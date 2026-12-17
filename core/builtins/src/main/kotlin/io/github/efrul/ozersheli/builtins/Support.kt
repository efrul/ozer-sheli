package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.skills.ParamValues
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.round

/** A builtin argument that is missing or has the wrong shape; the builtin fails with this message. */
internal class ArgumentException(message: String) : Exception(message)

/** Reading builtin arguments (plain values: String, Long, Double, Boolean, List, Map, null). */
internal object Args {
    fun text(args: Map<String, Any?>, name: String): String? =
        args[name]?.let { Values.text(it).trim() }?.takeIf { it.isNotEmpty() }

    fun requireText(args: Map<String, Any?>, name: String): String =
        text(args, name) ?: throw ArgumentException("'$name' is missing")

    fun number(args: Map<String, Any?>, name: String, words: (String) -> Double? = { null }): Double? {
        val value = args[name] ?: return null
        Values.toNumber(value)?.let { return it }
        val text = Values.text(value).trim()
        if (text.isEmpty()) return null
        return HebrewNumberWords.parseNumber(text, words)
            ?: throw ArgumentException("'$name' is not a number: '$text'")
    }

    fun requireNumber(args: Map<String, Any?>, name: String, words: (String) -> Double? = { null }): Double =
        number(args, name, words) ?: throw ArgumentException("'$name' is missing")

    /** A date: `yyyy-MM-dd`, a date-time, or relative to [now] (`+P1D`). Empty means none. */
    fun date(args: Map<String, Any?>, name: String, now: LocalDateTime): LocalDate? {
        val text = text(args, name) ?: return null
        return Values.parseDate(text)
            ?: Values.parseDateTime(text)?.toLocalDate()
            ?: ParamValues.parseDate(text, now)
            ?: throw ArgumentException("'$name' is not a date: '$text'")
    }

    fun list(args: Map<String, Any?>, name: String): List<String> = when (val value = args[name]) {
        null -> emptyList()
        is List<*> -> value.mapNotNull { item -> item?.let { Values.text(it).trim() }?.takeIf { it.isNotEmpty() } }
        else -> Values.text(value).split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
    }
}

/** Numbers as the assistant says them: no `.0`, at most [decimals] decimals, no grouping. */
internal object Numbers {
    fun format(value: Double, decimals: Int = 4): String {
        if (value.isNaN() || value.isInfinite()) return value.toString()
        if (abs(value - round(value)) < 1e-9 && abs(value) < 1e15) return round(value).toLong().toString()
        val rounded = BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros()
        return rounded.toPlainString()
    }

    /** The value for result data: a whole number as Long, else a Double rounded to [decimals]. */
    fun value(value: Double, decimals: Int = 10): Any {
        if (abs(value - round(value)) < 1e-9 && abs(value) < 1e15) return round(value).toLong()
        return BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).toDouble()
    }
}

/** Hebrew text normalization for matching: no niqqud, no punctuation, final letters as regular ones. */
internal object HebrewKeys {
    private val FINALS = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ')

    fun normalize(text: String): String = ParamValues.normalizeText(text.replace('\u05BE', ' '))
        .lowercase()
        .map { FINALS[it] ?: it }
        .joinToString("")
        // Geresh and gershayim belong inside abbreviations (ל״ג, ט״ו): drop them rather than split the word.
        .replace(Regex("[\"'׳״`]"), "")
        .replace(Regex("[.,!?:;()\\[\\]-]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    /** [normalize] without a leading ה (the definite article) on each word. */
    fun key(text: String): String = normalize(text).split(' ').joinToString(" ") { word ->
        if (word.length > 2 && word.startsWith("ה")) word.substring(1) else word
    }
}
