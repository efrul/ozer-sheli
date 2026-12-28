package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.match.HebrewFuzzy
import java.time.LocalDateTime
import kotlin.math.floor

/** A typed slot value and its fuzzy penalty (0 unless an enum synonym matched fuzzily). */
internal class ParsedSlot(
    val value: SlotValue,
    val penalty: Double = 0.0,
    /** The name of a list that there may not be yet: "סידורים" of "תוסיפו לרשימה סידורים: לקנות נורה". */
    val isNewName: Boolean = false,
)

/**
 * Dispatches a span of words to the parser of a slot type (docs/nlu/stage1-rules.md §4).
 *
 * Free-text and entity slots ([SlotType.TEXT], [SlotType.CONTACT], [SlotType.APP], [SlotType.PLACE],
 * [SlotType.LIST]) are not parsed here: the matcher captures them as text.
 */
internal class SlotParsers(private val lexicon: Lexicon, private val fuzzy: HebrewFuzzy) {
    private val enumMatchers = HashMap<String, EnumMatcher?>()
    private val onWords: Set<String> = verbKeys("turn_on")
    private val offWords: Set<String> = verbKeys("turn_off")

    /**
     * Adds to [out] the keys of the words the typed parsers understand because of this lexicon (enum synonyms, "on" and
     * "off" verbs), besides [VOCABULARY].
     */
    fun addVocabulary(out: MutableSet<String>) {
        out += onWords
        out += offWords
        for (name in lexicon.lists.keys) enumMatcher(name)?.let { out += it.vocabulary }
    }

    /** The enum matcher for list [name], or null when the lexicon has no such list. */
    fun enumMatcher(name: String?): EnumMatcher? {
        if (name == null) return null
        return enumMatchers.getOrPut(name) { lexicon.lists[name]?.let { EnumMatcher(it, fuzzy) } }
    }

    /** Extra "on"/"off" words from the lexicon verbs `turn_on` / `turn_off`. */
    val booleanWords: Set<String> get() = onWords + offWords

    /**
     * Parses [words] (normalized word texts of the span, punctuation removed) as a value of [spec]'s type.
     * [raw] is the original text of the span. Returns null when the span is not a value of that type.
     */
    fun parse(spec: SlotSpec, words: List<String>, raw: String, now: LocalDateTime): ParsedSlot? {
        if (words.isEmpty()) return null
        return when (spec.type) {
            SlotType.NUMBER -> HebrewNumbers.parseSignedWords(words)?.let { ParsedSlot(SlotValue.Number(it, raw)) }

            // An integer can be a position said as an ordinal ("בעשירי לחודש" → 10), a day of a Hebrew month in
            // letters ("כ״ג" → 23), or a code said one digit at a time ("תחנה 2, 4, 6, 8" → 2468).
            SlotType.INTEGER -> (
                HebrewNumbers.parseWords(words)?.takeIf { it == floor(it) }
                    ?: words.singleOrNull()?.let(HebrewNumbers::ordinal)?.toDouble()
                    ?: words.singleOrNull()?.let(HebrewNumbers::gematria)?.toDouble()
                    ?: PhoneNumbers.digitByDigit(words)?.takeIf { it.length <= 9 }?.toDouble()
                )?.let { ParsedSlot(SlotValue.Number(it, raw)) }
                ?: PhoneNumbers.inParts(words)?.let { ParsedSlot(SlotValue.Number(it.toDouble(), raw), IN_PARTS) }

            SlotType.PERCENT -> HebrewNumbers.parsePercentWords(words)?.let { ParsedSlot(SlotValue.Number(it, raw)) }

            SlotType.DURATION -> HebrewDurations.parseWords(words)?.let { ParsedSlot(SlotValue.Duration(it, raw)) }
                ?: HebrewDurations.minutesAlone(words)?.let { ParsedSlot(SlotValue.Duration(it, raw), NO_UNIT) }

            SlotType.TIME -> HebrewTimes.parseWords(words, now, spec.prefer)?.let { time ->
                val clock = if (spec.asSaid) HebrewTimes.parseClock(words, 0, words.size) else null
                val other = clock?.takeIf { it.ambiguous }?.let(HebrewTimes::candidates)?.firstOrNull { it != time }
                ParsedSlot(SlotValue.Time(time, raw, other))
            }

            SlotType.DATE -> HebrewDates.parseWords(words, now.toLocalDate())
                ?.takeIf { it.calendar || spec.prefer != TimePreference.CALENDAR }
                ?.let { ParsedSlot(SlotValue.Date(it.date, raw)) }

            SlotType.DATETIME -> (
                if (spec.dayAlone) {
                    HebrewDateTimes.dayWords(words, now)
                } else {
                    HebrewDateTimes.saidWords(words, now, spec.prefer)
                }
                )?.let { ParsedSlot(it.value(raw, spec.asSaid)) }

            // As they were said: "בימי שני ורביעי" is every week, and "ביום שני ורביעי" does not say so.
            SlotType.WEEKDAYS -> HebrewWeekdays.parseWords(words)
                ?.takeIf { !spec.asSaid || !HebrewWeekdays.saysRepeat(words) }
                ?.let { ParsedSlot(SlotValue.Weekdays(it, raw)) }

            SlotType.BOOLEAN -> HebrewBooleans.parseWords(words, onWords, offWords)
                ?.let { ParsedSlot(SlotValue.Bool(it, raw)) }

            SlotType.ENUM -> enumMatcher(spec.list)?.match(words)
                ?.let { ParsedSlot(SlotValue.Enum(it.id, raw), it.penalty) }

            SlotType.PHONE -> PhoneNumbers.parseWords(words)?.let { ParsedSlot(SlotValue.Text(it, raw)) }

            SlotType.URL -> Urls.parseWords(words)?.let { ParsedSlot(SlotValue.Text(it, raw)) }

            SlotType.EXPRESSION -> HebrewExpressions.parse(raw, fuzzy)
                ?.let { ParsedSlot(SlotValue.Text(it.text, raw), it.penalty) }

            SlotType.TEXT, SlotType.CONTACT, SlotType.APP, SlotType.PLACE, SlotType.LIST -> null
        }
    }

    private fun verbKeys(name: String): Set<String> =
        lexicon.verbs[name]?.all?.mapTo(HashSet()) { SlotWords.key(it) } ?: emptySet()

    companion object {
        /** Keys of the words the typed parsers understand with any lexicon (numbers, units, dates…). */
        val VOCABULARY: Set<String> by lazy {
            val out = HashSet<String>()
            out += HebrewNumbers.vocabulary
            out += HebrewDurations.vocabulary
            out += HebrewTimes.vocabulary
            out += HebrewDates.vocabulary
            out += HebrewDateTimes.vocabulary
            out += HebrewWeekdays.vocabulary
            out += HebrewBooleans.vocabulary
            out += HebrewExpressions.vocabulary
            out
        }

        /** The penalty of a length of time without its unit ("טיימר 15"): any reading that knows the unit is better. */
        private const val NO_UNIT = 0.1

        /** The penalty of a number in two groups of digits ("2 186"): two numbers, where a template has two, are better. */
        private const val IN_PARTS = 0.1

        /** True for the typed slots whose values depend on the lexicon of the pack; the others read the same in all of them. */
        fun usesLexicon(type: SlotType): Boolean = type == SlotType.ENUM || type == SlotType.BOOLEAN

        /** True for slot types whose value is captured as text rather than parsed. */
        fun isFreeText(type: SlotType): Boolean = type == SlotType.TEXT || type.isEntity

        /** Most words an entity slot may capture. */
        fun maxEntityWords(type: SlotType): Int = when (type) {
            SlotType.PLACE -> 6
            SlotType.CONTACT -> 4
            else -> 3
        }

        /** Most words a typed slot may span (a phone number said digit by digit is long, and so is arithmetic). */
        fun maxTypedWords(type: SlotType): Int = when (type) {
            SlotType.PHONE -> 14
            SlotType.EXPRESSION -> 16
            else -> 8
        }
    }
}
