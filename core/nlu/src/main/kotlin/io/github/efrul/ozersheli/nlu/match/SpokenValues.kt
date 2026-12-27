package io.github.efrul.ozersheli.nlu.match

import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.Known
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.ToolGuesser
import io.github.efrul.ozersheli.nlu.ValueSpan
import io.github.efrul.ozersheli.nlu.learned.ValueLine
import io.github.efrul.ozersheli.nlu.slots.MeaningfulWords
import io.github.efrul.ozersheli.nlu.slots.SlotParsers
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.TokenType

/**
 * The values of a tool that a request says, wherever they stand in it (docs/nlu/learned-layer.md §5). It serves a tool
 * that was guessed: none of its sentences reads the request, so nothing says where a value is ("מחר אני חייבת לקום בשש
 * וחצי" says when to wake up).
 *
 * Only what is a value by itself is taken: a time, a date, a number, an item of a list in the list's own words, and a
 * name that the device knows. A value that may be another is not: two numbers said, or two slots of the same kind. A text, a
 * contact or a place is where the learned layer finds it, in what is left. What is not taken, the assistant asks for.
 *
 * @param known the names the device knows, by kind ([Known]), without the apps.
 */
internal class SpokenValues(
    private val context: MatchContext,
    private val scope: Int,
    private val known: Map<String, InstalledApps> = emptyMap(),
) {
    private val lattice = context.lattice
    private val tokens = lattice.tokens

    /** Words from token [first] to token [last] that read as [value]; [from] and [to] are their lattice nodes. */
    private class Said(
        val first: Int,
        val last: Int,
        val from: Int,
        val to: Int,
        val words: Int,
        val value: SlotValue,
    ) {
        fun overlaps(other: Said) = first < other.last && other.first < last
    }

    /** What a slot reads: two slots of one kind would read the same words. */
    private data class Kind(val type: SlotType, val list: String?, val known: String?)

    /** Where a text or a name is: [ToolGuesser.locate] of the tool, over words without punctuation. */
    fun interface Locator {
        fun locate(type: SlotType, words: List<String>, taken: Set<Int>, most: Int): ValueSpan?
    }

    fun of(slots: Map<String, SlotSpec>, locator: Locator): Map<String, SlotValue> {
        val found = HashMap<String, SlotValue>()
        val taken = ArrayList<Said>()
        // The kinds that ask more of their words go first, and what they took is no value of another: the "שבע" of
        // "בשבע בבוקר" is an hour, and no number.
        val kinds = slots.entries.groupBy { (_, spec) -> Kind(kind(spec.type), spec.list, spec.known) }.entries
        for ((_, same) in kinds.sortedBy { (kind, _) -> ORDER.indexOf(kind.type) }) {
            // Two slots of a kind ("קו 4 בתחנה 20014") do not say which is which.
            val (name, spec) = same.singleOrNull()?.toPair() ?: continue
            val said = longest(said(spec)).filter { one -> taken.none { it.overlaps(one) } }
            val value = said.map { it.value }.distinctBy { plain(it) }.singleOrNull() ?: joined(spec, said) ?: continue
            found[name] = value
            taken += said
        }
        for ((type, name) in ValueLine.slots(slots)) {
            if (name !in found) located(type, taken, locator)?.let { found[name] = it }
        }
        return slots.keys.filter { it in found }.associateWith { found.getValue(it) }
    }

    /** The free text of [type], in the words that are not [taken] by another value. Takes them. */
    private fun located(type: SlotType, taken: MutableList<Said>, locator: Locator): SlotValue? {
        val words = tokens.indices.filter { tokens[it].type != TokenType.PUNCT }
        val others = words.indices.filterTo(HashSet()) { i -> taken.any { words[i] in it.first until it.last } }
        val most = if (type.isEntity) SlotParsers.maxEntityWords(type) else words.size
        val span = locator.locate(type, words.map { tokens[it].text }, others, most) ?: return null
        val first = words[span.words.first]
        val last = words[span.words.last] + 1
        val from = lattice.boundaryNode(first)
        val to = lattice.boundaryNode(last)
        // The letter before the value ("לסבתא"), unless it is all there is.
        val letters = if (span.afterLetter && tokens[first].text.length > MIN_WORD) 1 else 0
        val raw = lattice.spanRaw(from, to).drop(letters).trimStart('-', ' ')
        val text = lattice.spanText(from, to).drop(letters).trimStart('-', ' ')
        if (text.isBlank()) return null
        val value = if (type.isEntity) SlotValue.Entity(type, text, raw) else SlotValue.Text(raw, raw)
        taken += Said(first, last, from, to, span.words.count(), value)
        return value
    }

    /** Every span that reads as a value of [spec]. */
    private fun said(spec: SlotSpec): List<Said> = buildList {
        val names = spec.known?.let { known[it] }
        for (from in 0 until lattice.end) {
            val first = lattice.tokenOf(from)
            if (tokens[first].type == TokenType.PUNCT) continue
            var words = 0
            for (last in first + 1..tokens.size) {
                if (tokens[last - 1].type == TokenType.PUNCT) continue
                if (++words > SlotParsers.maxTypedWords(spec.type)) break
                val to = lattice.boundaryNode(last)
                if (!lattice.hasContent(from, to)) continue
                val value = when {
                    names != null -> named(names, from, to)
                    spec.type == SlotType.APP -> app(from, to)
                    else -> typed(spec, from, to)
                } ?: continue
                add(Said(first, last, from, to, words, value))
            }
        }
    }

    private fun typed(spec: SlotSpec, from: Int, to: Int): SlotValue? {
        if (SlotParsers.isFreeText(spec.type)) return null
        if (context.weekdayAsNumber(spec.type, from) || context.numberBeforeUnit(spec.type, to)) return null
        val list = spec.type == SlotType.ENUM || spec.type == SlotType.BOOLEAN
        // "אל תדליק" does not say "תדליק".
        if (list && context.afterNegation(from)) return null
        if (!list && MeaningfulWords.isWeak(lattice.spanWords(from, to), spec.type)) return null
        return context.parseTyped(scope, from, to, spec)?.takeIf { it.penalty == 0.0 }?.value
    }

    private fun app(from: Int, to: Int): SlotValue? = context.knownName(Known.APPS, from, to)?.takeIf { it == 0.0 }
        ?.let { SlotValue.Entity(SlotType.APP, lattice.spanText(from, to), lattice.spanRaw(from, to)) }

    private fun named(names: InstalledApps, from: Int, to: Int): SlotValue? =
        names.distance(lattice.spanWords(from, to))?.takeIf { it == 0.0 }
            ?.let { SlotValue.Text(lattice.spanText(from, to), lattice.spanRaw(from, to)) }

    /** The longest of [said] in each place, and of the same words, those that start where a word starts. */
    private fun longest(said: List<Said>): List<Said> {
        val kept = ArrayList<Said>()
        val order = compareByDescending<Said> { it.words }.thenByDescending { lattice.isBoundary(it.from) }
        for (one in said.sortedWith(order)) if (kept.none { it.overlaps(one) }) kept += one
        return kept.sortedBy { it.first }
    }

    /** A day and an hour said apart ("תזכירי לי מחר על הפגישה בשמונה") are one date and time. */
    private fun joined(spec: SlotSpec, said: List<Said>): SlotValue? {
        if (spec.type != SlotType.DATETIME || said.size != 2) return null
        val (day, hour) = said
        val words = said.flatMap { lattice.spanWords(it.from, it.to) }
        return context.parse(scope, spec, words, "${day.value.raw} ${hour.value.raw}")?.value
    }

    private companion object {
        /** A word this short has no letter to spare. */
        const val MIN_WORD = 2

        /** The types that share words with others, those that ask the most of them first. The others go before them all. */
        val ORDER = listOf(
            SlotType.EXPRESSION,
            SlotType.DATETIME,
            SlotType.TIME,
            SlotType.DURATION,
            SlotType.WEEKDAYS,
            SlotType.DATE,
            SlotType.PERCENT,
            SlotType.NUMBER,
        )

        /** Whole numbers and others are one kind: "4" reads as both. */
        fun kind(type: SlotType): SlotType = if (type == SlotType.INTEGER) SlotType.NUMBER else type

        /** [value] without the words that said it. */
        fun plain(value: SlotValue): Any = when (value) {
            is SlotValue.Text -> value.value
            is SlotValue.Entity -> HebrewNormalizer.key(value.query)
            is SlotValue.Number -> value.value
            is SlotValue.Duration -> value.seconds
            is SlotValue.Time -> value.time
            is SlotValue.Date -> value.date
            is SlotValue.DateTime -> value.dateTime
            is SlotValue.Weekdays -> value.days
            is SlotValue.Bool -> value.value
            is SlotValue.Enum -> value.id
        }
    }
}
