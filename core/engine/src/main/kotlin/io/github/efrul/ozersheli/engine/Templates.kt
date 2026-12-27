package io.github.efrul.ozersheli.engine

import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/** A template that could not be parsed. [position] is the 0-based offset in the text. */
class TemplateException(message: String, val position: Int) : Exception(message)

/**
 * A text with `{placeholders}` (docs/skills-system/pack-format.md §5.5): `{param}`, `{param.field}`,
 * `{result.field}`, `{step.field}` and filters, `{when|hm}`, `{result.summary|default:הרשימה ריקה.}`.
 * `{{` and `}}` are literal braces.
 *
 * A template that is exactly one placeholder keeps the value's type ([evaluate]): `"{duration}"` stays a number and
 * `"{c}"` a map. Inside text, values become text ([render]). Entity params are always their spoken text.
 */
class Template private constructor(val text: String, private val parts: List<Part>) {
    sealed interface Part

    data class Literal(val text: String) : Part

    data class Placeholder(val path: List<String>, val filters: List<FilterCall>) : Part {
        val root: String get() = path.first()
    }

    data class FilterCall(val name: String, val arg: String?)

    /** Every placeholder, in order. */
    val placeholders: List<Placeholder> get() = parts.filterIsInstance<Placeholder>()

    /** True when the template is a single placeholder with nothing around it. */
    val isWholeValue: Boolean get() = parts.size == 1 && parts[0] is Placeholder

    /**
     * The text with every placeholder replaced by its value as text. In [prose] (replies), a prefix letter written with
     * a maqaf before a placeholder keeps the maqaf only before digits and other non-Hebrew text, as Hebrew is written:
     * "ל-{duration}" renders "ל-10 דקות" and "לרבע שעה"; and an empty value leaves no space of its own, so that
     * "פתחתי ניווט {p.to|default:}." is "פתחתי ניווט." without one.
     */
    fun render(scope: Scope, filters: TemplateFilters = TemplateFilters.STANDARD, prose: Boolean = false): String =
        buildString {
            var gap = false
            for (part in parts) {
                when (part) {
                    is Literal -> {
                        if (prose && gap && lastOrNull() == ' ' && part.text.first() in AFTER_GAP) setLength(length - 1)
                        gap = false
                        append(part.text)
                    }

                    is Placeholder -> {
                        val text = Values.text(value(part, scope, filters))
                        gap = text.isEmpty()
                        if (prose && text.firstOrNull()?.let(::isHebrewLetter) == true && endsWithPrefixMaqaf()) {
                            setLength(length - 1)
                        }
                        append(text)
                    }
                }
            }
        }

    /**
     * Like [render], or null when a placeholder has no value (null, or empty text): for texts that make no sense with a
     * gap, such as follow-ups (pack-format.md §5.9). `|default:` gives a value to an empty one.
     */
    fun renderComplete(
        scope: Scope,
        filters: TemplateFilters = TemplateFilters.STANDARD,
        prose: Boolean = false,
    ): String? {
        val complete = placeholders.all { placeholder ->
            val value = value(placeholder, scope, filters)
            value != null && Values.text(value).isNotBlank()
        }
        return if (complete) render(scope, filters, prose) else null
    }

    /** The typed value of a whole-value template ([isWholeValue]); otherwise the rendered text. */
    fun evaluate(scope: Scope, filters: TemplateFilters = TemplateFilters.STANDARD): Any? {
        if (!isWholeValue) return render(scope, filters)
        val value = value(parts[0] as Placeholder, scope, filters)
        return if (value is EntityValue) value.query else value
    }

    private fun value(placeholder: Placeholder, scope: Scope, filters: TemplateFilters): Any? =
        placeholder.filters.fold(scope.lookup(placeholder.path)) { value, call ->
            filters.apply(call.name, value, call.arg, scope)
        }

    override fun toString(): String = text

    companion object {
        private val PATH = Regex("^[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*$")
        private val FILTER_NAME = Regex("^[a-z][a-zA-Z0-9_]*$")

        /** Parses [text]; throws [TemplateException] for an unclosed `{`, a stray `}` or a malformed placeholder. */
        fun parse(text: String): Template {
            val parts = mutableListOf<Part>()
            val literal = StringBuilder()
            var i = 0
            while (i < text.length) {
                val c = text[i]
                when {
                    c == '{' && text.startsWith("{{", i) -> literal.append('{').also { i += 2 }

                    c == '}' && text.startsWith("}}", i) -> literal.append('}').also { i += 2 }

                    c == '}' -> throw TemplateException("'}' without '{' (write '}}' for a brace)", i)

                    c == '{' -> {
                        val end = text.indexOf('}', i + 1)
                        if (end < 0) throw TemplateException("'{' is not closed", i)
                        if (literal.isNotEmpty()) parts += Literal(literal.toString()).also { literal.clear() }
                        parts += placeholder(text.substring(i + 1, end), i)
                        i = end + 1
                    }

                    else -> literal.append(c).also { i++ }
                }
            }
            if (literal.isNotEmpty()) parts += Literal(literal.toString())
            return Template(text, parts)
        }

        /** The problem with [text], or null when it parses. */
        fun check(text: String): TemplateException? = try {
            parse(text)
            null
        } catch (e: TemplateException) {
            e
        }

        /** [text] as a template that says just that, braces and all: for a value the app itself puts into a plan. */
        fun literal(text: String): String = text.replace("{", "{{").replace("}", "}}")

        /** What the template [text] says without anything to fill in; null when it has placeholders or is broken. */
        fun plain(text: String): String? = runCatching { parse(text) }.getOrNull()
            ?.takeIf { it.placeholders.isEmpty() }?.parts?.joinToString("") { (it as Literal).text }

        /** True when [text] has no placeholders, so rendering would return it unchanged (braces aside). */
        fun isPlain(text: String): Boolean = '{' !in text && '}' !in text

        private fun placeholder(body: String, position: Int): Placeholder {
            val sections = splitFilters(body)
            val path = sections.first().trim()
            if (!PATH.matches(path)) throw TemplateException("'{$body}' is not a placeholder such as {name}", position)
            val filters = sections.drop(1).map { section ->
                val name = section.substringBefore(':').trim()
                if (!FILTER_NAME.matches(name)) throw TemplateException("'$section' is not a filter", position)
                FilterCall(name, if (':' in section) section.substringAfter(':') else null)
            }
            return Placeholder(path.split('.'), filters)
        }

        /** `a|b:x|default:text` → the path and the filters. `default` takes the rest of the text, `|` included. */
        private fun splitFilters(body: String): List<String> {
            val raw = body.split('|')
            val out = mutableListOf<String>()
            for ((i, section) in raw.withIndex()) {
                if (i > 0 && section.trimStart().startsWith("default:")) {
                    out += raw.subList(i, raw.size).joinToString("|")
                    break
                }
                out += section
            }
            return out
        }
    }
}

/**
 * A template filter: `{value|name:arg}`. Gets the current value (any type) and returns the new one. Filters are pure
 * and must not throw for unexpected input; they return the value unchanged or an empty text instead.
 */
fun interface TemplateFilter {
    fun apply(value: Any?, arg: String?, scope: Scope): Any?
}

/**
 * The filters templates may use. [STANDARD] has `url`, `digits`, `upper`, `lower`, `hm`, `date`, `human` and
 * `default:TEXT`; core:builtins adds `hebdate` ([withHebrewDates]). Unknown filters leave the value unchanged at run
 * time and are reported by validation.
 */
class TemplateFilters(private val filters: Map<String, TemplateFilter>) {
    val names: Set<String> get() = filters.keys

    operator fun contains(name: String): Boolean = name in filters

    /** Applies the filter [name]; an unknown filter returns [value] unchanged. */
    fun apply(name: String, value: Any?, arg: String?, scope: Scope): Any? {
        val filter = filters[name] ?: return value
        return filter.apply(value, arg, scope)
    }

    /** These filters plus [extra] (which win on equal names). */
    fun plus(extra: Map<String, TemplateFilter>): TemplateFilters = TemplateFilters(filters + extra)

    /** These filters plus `hebdate`, which formats a date or date-time as a Hebrew calendar date. */
    fun withHebrewDates(formatter: HebrewDateFormatter): TemplateFilters = plus(
        mapOf(
            "hebdate" to TemplateFilter { value, arg, _ ->
                dateOf(value)?.let { formatter.format(it, withYear = arg == "year") } ?: Values.text(value)
            },
        ),
    )

    companion object {
        /** The filters of docs/skills-system/pack-format.md §5.5, without `hebdate`. */
        val STANDARD = TemplateFilters(
            mapOf(
                "url" to TemplateFilter { value, _, _ -> encodeUrl(Values.text(value)) },
                "digits" to TemplateFilter { value, _, _ -> Values.text(value).filter { it in '0'..'9' } },
                "intl" to TemplateFilter { value, _, _ -> international(Values.text(value)) },
                "upper" to TemplateFilter { value, _, _ -> Values.text(value).uppercase(Locale.ROOT) },
                "lower" to TemplateFilter { value, _, _ -> Values.text(value).lowercase(Locale.ROOT) },
                "hm" to TemplateFilter { value, _, _ -> hm(value) },
                "date" to TemplateFilter { value, _, scope ->
                    dateOf(value)?.let { HebrewText.date(it, today(scope)) } ?: Values.text(value)
                },
                "relative" to TemplateFilter { value, _, scope -> relative(value, scope) },
                "day" to TemplateFilter { value, _, scope -> day(value, scope) },
                "human" to TemplateFilter { value, _, _ ->
                    Values.toNumber(value)?.let { HebrewText.duration(it.toLong()) } ?: Values.text(value)
                },
                "days" to TemplateFilter { value, _, _ ->
                    (value as? Collection<*>)?.mapNotNull { Values.toNumber(it)?.toInt() }
                        ?.let { HebrewText.everyDays(it.toSet()) }
                        ?: Values.text(value)
                },
                "default" to TemplateFilter { value, arg, _ -> if (isEmpty(value)) arg.orEmpty() else value },
            ),
        )

        /**
         * A phone number with its country and only digits, as links such as `wa.me` take it: "0541234567" and
         * "+972 54-123-4567" are "972541234567". A number without a leading zero or plus stays as it is.
         */
        fun international(number: String): String {
            val digits = number.filter { it in '0'..'9' }
            return when {
                number.trim().startsWith("+") -> digits
                digits.startsWith("00") -> digits.drop(2)
                digits.startsWith("0") -> ISRAEL + digits.drop(1)
                else -> digits
            }
        }

        private const val ISRAEL = "972"

        /** Percent-encodes everything but the RFC 3986 unreserved characters; a space becomes `%20`. */
        fun encodeUrl(text: String): String = buildString {
            for (byte in text.toByteArray(StandardCharsets.UTF_8)) {
                val b = byte.toInt() and 0xFF
                val c = b.toChar()
                if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "-_.~") {
                    append(c)
                } else {
                    append('%').append("0123456789ABCDEF"[b shr 4]).append("0123456789ABCDEF"[b and 0xF])
                }
            }
        }

        private fun isEmpty(value: Any?): Boolean = when (value) {
            null -> true
            is String -> value.isBlank()
            is EntityValue -> value.query.isBlank()
            is Collection<*> -> value.isEmpty()
            is Map<*, *> -> value.isEmpty()
            else -> false
        }

        private fun hm(value: Any?): String = when (value) {
            is NowValue -> Values.hm(value.dateTime.toLocalTime())

            else -> {
                val text = Values.text(value)
                Values.parseTime(text)?.let { Values.hm(it) }
                    ?: Values.parseDateTime(text)?.let { Values.hm(it.toLocalTime()) }
                    ?: text
            }
        }

        private fun today(scope: Scope): LocalDate? =
            (scope.lookup(listOf("now")) as? NowValue)?.dateTime?.toLocalDate()

        /** `מחר ב-08:00` for a date-time, `מחר` or `ביום שישי` for a date, relative to `now` (else like `date`). */
        private fun relative(value: Any?, scope: Scope): String {
            val now = (scope.lookup(listOf("now")) as? NowValue)?.dateTime
            val dateTime = when (value) {
                is NowValue -> value.dateTime
                is LocalDateTime -> value
                is LocalDate, null -> null
                else -> Values.parseDateTime(Values.text(value))
            }
            if (now != null && dateTime != null) return HebrewText.dateTime(dateTime, now)
            val date = dateOf(value) ?: return Values.text(value)
            return if (now != null) HebrewText.relativeDay(date, now.toLocalDate()) else HebrewText.date(date)
        }

        /** The day alone, relative to `now`: `היום`, `מחר`, `ביום שישי`, `ב-17 בדצמבר` (else like `date`). */
        private fun day(value: Any?, scope: Scope): String {
            val date = dateOf(value) ?: return Values.text(value)
            val today = today(scope) ?: return HebrewText.date(date)
            return HebrewText.relativeDay(date, today)
        }

        internal fun dateOf(value: Any?): LocalDate? = when (value) {
            is NowValue -> value.dateTime.toLocalDate()

            is LocalDate -> value

            is LocalDateTime -> value.toLocalDate()

            null -> null

            else -> {
                val text = Values.text(value)
                Values.parseDate(text) ?: Values.parseDateTime(text)?.toLocalDate()
            }
        }
    }
}

private const val PREFIX_LETTERS = "בכלמהוש"

/** What takes the space before an empty value away: another space, or the end of the sentence or of its part. */
private const val AFTER_GAP = " .,!?:;"

private fun isHebrewLetter(c: Char): Boolean = c in '\u05D0'..'\u05EA'

/** True when the text ends with one to three prefix letters as a word of their own and a maqaf: "ל-", "וב-". */
private fun StringBuilder.endsWithPrefixMaqaf(): Boolean {
    if (isEmpty() || this[length - 1] !in "-\u05BE") return false
    var i = length - 2
    while (i >= 0 && this[i] in PREFIX_LETTERS) i--
    val letters = length - 2 - i
    return letters in 1..3 && (i < 0 || !this[i].isLetter())
}
