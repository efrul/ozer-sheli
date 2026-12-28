package io.github.efrul.ozersheli.nlu.match

import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.Known
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.Zmanim
import io.github.efrul.ozersheli.nlu.lattice.Lattice
import io.github.efrul.ozersheli.nlu.lattice.LatticeUnit
import io.github.efrul.ozersheli.nlu.lattice.UnitKind
import io.github.efrul.ozersheli.nlu.slots.HebrewCalendarDates
import io.github.efrul.ozersheli.nlu.slots.HebrewDateTimes
import io.github.efrul.ozersheli.nlu.slots.HebrewDurations
import io.github.efrul.ozersheli.nlu.slots.HebrewNumbers
import io.github.efrul.ozersheli.nlu.slots.HebrewTimes
import io.github.efrul.ozersheli.nlu.slots.HebrewWeekdays
import io.github.efrul.ozersheli.nlu.slots.HolyDayEve
import io.github.efrul.ozersheli.nlu.slots.MeaningfulWords
import io.github.efrul.ozersheli.nlu.slots.MonthEdge
import io.github.efrul.ozersheli.nlu.slots.ParsedSlot
import io.github.efrul.ozersheli.nlu.slots.QuestionWords
import io.github.efrul.ozersheli.nlu.slots.SaidDateTime
import io.github.efrul.ozersheli.nlu.slots.SlotParsers
import io.github.efrul.ozersheli.nlu.slots.SlotWords
import io.github.efrul.ozersheli.nlu.slots.WhenWords
import io.github.efrul.ozersheli.nlu.slots.ZmanTimes
import io.github.efrul.ozersheli.nlu.template.CompiledTemplate
import io.github.efrul.ozersheli.nlu.template.NodeKind
import io.github.efrul.ozersheli.nlu.template.NodeWords
import io.github.efrul.ozersheli.nlu.template.PlaceRole
import io.github.efrul.ozersheli.nlu.template.TemplateNode
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.TokenType
import java.time.LocalDateTime

/** A value captured for a slot. [free] is true for free-text and entity slots. */
internal class SlotCapture(
    val name: String,
    val value: SlotValue,
    val free: Boolean,
    val words: Int,
    /** [ParsedSlot.isNewName] */
    val isNewName: Boolean = false,
    /** A free text that starts with a word that the template gives: "{text:to_do}". */
    val headed: Boolean = false,
)

/** The best reading of the input by one template. */
internal class TemplateMatch(
    val template: CompiledTemplate,
    val score: Double,
    val captures: List<SlotCapture>,
    val userCoverage: Double,
    val refCoverage: Double,
    val typedSlots: Int,
    val freeWords: Int,
    val literalWords: Int,
    /** Runs of input the reading skipped (words and proclitics, not fillers), each as its words, left to right. */
    val skipped: List<List<String>> = emptyList(),
    /** Values that are names the device knows ([io.github.efrul.ozersheli.nlu.SlotSpec.known]). */
    val knownNames: Int = 0,
    /** Everything that the template must have was said: no word, letter or slot of it is missing. */
    val whole: Boolean = false,
    /** Values that are no name of their kind, of those the device knows: an app that is not installed. */
    val unknownNames: Int = 0,
    /** The runs of [skipped] that come after the first word that was read: what is said of the request, and no lead-in. */
    val skippedInside: List<List<String>> = emptyList(),
) {
    /** The same reading with another [score], and the count of the names in it that the device knows and does not. */
    fun withScore(score: Double, known: Int = knownNames, unknown: Int = unknownNames) = TemplateMatch(
        template, score, captures, userCoverage, refCoverage, typedSlots, freeWords, literalWords, skipped, known,
        whole, unknown, skippedInside,
    )
}

/**
 * Per-input state shared by all templates: the lattice, the reference time and caches of slot parses and fuzzy
 * comparisons. [parsers] has one [SlotParsers] per lexicon scope (the global lexicon with one pack overlaid).
 */
internal class MatchContext(
    val lattice: Lattice,
    val now: LocalDateTime,
    val parsers: List<SlotParsers>,
    val fuzzy: HebrewFuzzy,
    /** Future and imperative verb forms (keys): an entity never holds one ("ווליום ותכוון שעון"). */
    val commandForms: Set<String> = emptySet(),
    /** Keys of the words that say something in the negative ("לא", "אל"): see [negatesCommand]. */
    private val negations: Set<String> = emptySet(),
    /** The names the device knows, by kind ([Known]), for a slot that takes nothing else ([knownName], [exactNames]). */
    private val names: (kind: String) -> InstalledApps? = { null },
    /** The verbs that each verb form is of (keys): see [isOtherVerb]. */
    private val verbsOf: Map<String, Set<String>> = emptyMap(),
    private val places: PlaceNames = PlaceNames.NONE,
    zmanim: Zmanim? = null,
) {
    /** When the zmanim are, in a request that says a time by one ("שעה לפני הזריחה"). */
    private val zmanim: Zmanim? = zmanim?.takeIf { ZmanTimes.areIn(lattice.tokens.map { it.text }) }

    /** Which "חצות" the request is about when it names a prayer: there it is no 00:00 ([ZmanTimes.midnight]). */
    private val midnight: String? = this.zmanim?.let { ZmanTimes.midnight(lattice.tokens.map { it.text }) }

    private val typedCache = HashMap<TypedKey, Any>()
    private val valueWords = HashMap<String, Boolean>()

    /** Whether the input word [text] carries a value on its own ("אתמול", "לעשרים", "15"): see [MeaningfulWords]. */
    fun isValueWord(text: String): Boolean = valueWords.getOrPut(text) { MeaningfulWords.isValue(text) }
    private val nameCache = HashMap<String, HashMap<Long, Double>>()
    private val apps = names(Known.APPS) ?: InstalledApps.NONE

    /** Words in the longest name of [kind]. */
    fun maxWords(kind: String): Int = names(kind)?.maxWords ?: 0

    /**
     * How far the span is from a name of [kind] that the device knows ([InstalledApps.distance]), or null when it is
     * none. The span must also be a plausible name ([plausibleCapture]): no number, no command verb.
     */
    fun knownName(kind: String, start: Int, end: Int): Double? {
        val key = (start.toLong() shl 20) or end.toLong()
        val cached = nameCache.getOrPut(kind) { HashMap() }.getOrPut(key) {
            val plausible = plausibleCapture(typeOf(kind), start, end)
            (if (plausible) names(kind)?.distance(lattice.spanWords(start, end)) else null) ?: NO_NAME
        }
        return cached.takeIf { it >= 0.0 }
    }

    /** The names that [spec] takes and nothing else ([SlotSpec.knownOnly]), or null when any words do. */
    fun exactNames(spec: SlotSpec): InstalledApps? =
        spec.known?.takeIf { spec.knownOnly }?.let { names(it) ?: InstalledApps.NONE }

    /**
     * The token of the colon after the name of a list that starts at [start], right after "לרשימה" or "לרשימת": what is
     * before a colon is the whole name, also of a list that there is not yet ("תוסיפו לרשימה סידורים: לקנות נורה").
     * Null without a colon, with nothing after it, or when the words before it name no list ("לרשימה את הדברים
     * הבאים: …").
     */
    fun colonAfterList(start: Int): Int? {
        val tokens = lattice.tokens
        val first = lattice.tokenOf(start)
        if (!lattice.isBoundary(start) || first == 0 || tokens[first - 1].key !in INTO_LIST) return null
        val colon = (first until tokens.size).firstOrNull { tokens[it].type == TokenType.PUNCT } ?: return null
        val isName = tokens[colon].text == COLON && colon - first in 1..MAX_LIST_NAME &&
            tokens[first].key !in NO_LIST_NAME && tokens[colon - 1].key !in OURS &&
            (colon + 1 until tokens.size).any { tokens[it].type != TokenType.PUNCT }
        return colon.takeIf { isName && plausibleCapture(SlotType.LIST, start, lattice.boundaryNode(colon)) }
    }

    /**
     * What a name of [kind] is like, among the types of slots: "דוד" is a boiler to open, and also someone to call. A note
     * and an artist are like a list, which may be named for a day ("קניות לשבת") and not for an hour.
     */
    private fun typeOf(kind: String): SlotType = when (kind) {
        Known.APPS -> SlotType.APP
        Known.CONTACTS -> SlotType.CONTACT
        Known.STOPS, Known.ADDRESSES -> SlotType.PLACE
        else -> SlotType.LIST
    }

    private val fuzzyCache = HashMap<String, HashMap<String, Double>>()

    /** What a typed value depends on: only for a type that the words of a pack can change does the [scope] count. */
    private data class TypedKey(val scope: Int, val start: Int, val end: Int, val spec: SlotSpec)

    fun parseTyped(scope: Int, start: Int, end: Int, spec: SlotSpec): ParsedSlot? {
        val ofPack = if (SlotParsers.usesLexicon(spec.type)) scope else 0
        // The value does not depend on what is asked of the tool, and without that most slots of a type are the same.
        val key = TypedKey(ofPack, start, end, spec.copy(required = false, known = null, asked = true))
        val cached = typedCache[key]
        if (cached != null) return cached as? ParsedSlot
        val words = lattice.spanWords(start, end)
        val raw = lattice.spanRaw(start, end)
        val below = spec.type in SIGNED && lattice.minusBefore(start)
        val said = if (below) {
            parse(scope, spec, listOf(MINUS) + words, "-$raw")
        } else {
            parse(scope, spec, words, raw) ?: dayOfHours(spec, start, words, raw)
        }
        val parsed = said
            ?.takeUnless { spec.type == SlotType.WEEKDAYS && !saysAllDays(words, end) }
            ?.takeUnless { spec.type in NUMBERS && continuesNumber(start, words) }
            ?.takeUnless { spec.type in HOURS && startsWithNumberOfName(start, words) }
            // "לביאליק עשרים | ושתיים" is a house, and "בשמונה ועשרים" is one hour.
            ?.takeUnless {
                spec.type in HOURS && words.isNotEmpty() && WhenWords.isNumber(words.first()) &&
                    continuesNumber(start, words)
            }
            ?.takeUnless { spec.type in WHEN && (tokenBefore(end) in eves || tokenBefore(start) in eves) }
            ?.takeUnless { (spec.type in NUMBERS || spec.type in HOURS) && lattice.tokenOf(start) in inPlaceName }
            ?.takeUnless { spec.type == SlotType.ENUM && !isWholeKnownName(start, end) }
            ?.takeUnless { spec.type in WHEN && cutsZman(start, end) }
            ?.takeUnless { spec.type in HOURS && (isRestOfHour(start) || countsTimes(end)) }
        typedCache[key] = parsed ?: NONE
        return parsed
    }

    /** [words], said as [raw], as a value of [spec]: also words that do not stand together in the request. */
    fun parse(scope: Int, spec: SlotSpec, words: List<String>, raw: String): ParsedSlot? {
        val at = if (spec.type == SlotType.TIME) startOfTomorrow ?: now else now
        if (midnight != null && !spec.dayAlone && spec.type in HOURS && ZmanTimes.saysMidnight(words)) {
            return byZman(spec, ZmanTimes.named(words, midnight), raw, at)
        }
        return parsers[scope].parse(spec, words, raw, at) ?: byZman(spec, words, raw, at)
    }

    /** [words] as a time said by a zman. An hour of the clock is the surer reading of a request that says both. */
    private fun byZman(spec: SlotSpec, words: List<String>, raw: String, now: LocalDateTime): ParsedSlot? {
        val at = zmanim?.takeIf { spec.byZmanim }?.let { ZmanTimes.parseWords(words, now, it) } ?: return null
        val value = if (spec.type == SlotType.TIME) {
            SlotValue.Time(at.toLocalTime(), raw)
        } else {
            SaidDateTime(at).value(raw, spec.asSaid)
        }
        return ParsedSlot(value, BY_ZMAN)
    }

    /** The most words a value of [spec] may have. */
    fun maxWords(spec: SlotSpec): Int = when {
        zmanim != null && spec.byZmanim -> ZmanTimes.MAX_WORDS
        else -> SlotParsers.maxTypedWords(spec.type)
    }

    /**
     * Whether the number at [start] ([words]) is the rest of a number just before it, joined by "ו" ("ואחת", or "אחת"
     * after the "ו" of that word): "קו שבעים ואחת" is line 71, not line 70 and stop 1.
     */
    private fun continuesNumber(start: Int, words: List<String>): Boolean {
        if (!afterNumber(start)) return false
        if (!lattice.isBoundary(start)) {
            val token = lattice.tokens[lattice.tokenOf(start)]
            return HebrewNormalizer.key(token.text.take(lattice.offsetOf(start))) == AND
        }
        val key = HebrewNormalizer.key(words.first())
        return key.length > 1 && key.startsWith(AND) && HebrewNumbers.parseWords(listOf(key.substring(1))) != null
    }

    /**
     * Whether [words], up to [end], are all that says which days: not "כל" of "כל הכבוד" or of "כל ערב חג", nor "כל ערב
     * שבת" of "כל ערב שבת וחג".
     */
    private fun saysAllDays(words: List<String>, end: Int): Boolean =
        (!loneEvery(words) || beforePartOfDay(end)) && nextWord(end) !in moreHolyDays

    /**
     * Whether [words] are "כל" or "בכל" alone. As a set of weekdays that is every day only before a part of day ("כל
     * ערב בתשע"): "כל הכבוד" is no reminder.
     */
    private fun loneEvery(words: List<String>): Boolean = words.size == 1 && HebrewNormalizer.key(words[0]) in EVERY

    /** Whether the word at [node] is a part of the day ("ערב", "בוקר"), and not of one day only ("ערב חג", "ערב שישי"). */
    private fun beforePartOfDay(node: Int): Boolean {
        val part = nextWord(node)?.takeIf { keyOf(it) in PARTS_OF_DAY && it !in eves } ?: return false
        val next = nextWord(lattice.boundaryNode(part + 1))
        return next == null || keyOf(next) !in ONE_EVENING
    }

    /**
     * Whether a time from [start] to [end] is a part of a zman's name: "שבת" of "כשנכנסת שבת" is when it comes in, and no
     * Saturday, and "בחצות" of "בחצות היום" is no midnight.
     */
    private fun cutsZman(start: Int, end: Int): Boolean =
        lattice.tokenOf(start) in insideZman || (zmanim != null && lattice.tokenOf(end) in insideZman)

    /**
     * Whether the word at [start] is the part of the day of an hour right before it: "בבוקר" of "בשמונה בבוקר ובשמונה
     * בערב" is no time of its own, and there are two hours, and not three. In "כל חודש ב-5 בערב" five is the day.
     */
    private fun isRestOfHour(start: Int): Boolean {
        val first = lattice.tokenOf(start)
        val part = lattice.tokens[first].text
        if (HebrewNormalizer.key(part).removePrefix(AT) !in PARTS_OF_DAY || ofMonth) return false
        val before = lattice.tokens.subList(0, first).takeLastWhile { it.type != TokenType.PUNCT }.map { it.text }
        return (1..minOf(before.size, MAX_HOUR_WORDS)).any { count ->
            // Only after "ב": "באר שבע בבוקר" and "קו 5 בבוקר" say no hour.
            val hour = before.takeLast(count).joinToString(" ")
            hour.startsWith(AT) && HebrewTimes.parseClock("${hour.removePrefix(AT).trim()} $part") != null
        }
    }

    /** Whether the request is of something every month, whose number is a day. */
    private val ofMonth: Boolean by lazy { lattice.tokens.any { HebrewNormalizer.key(it.text) in MONTH } }

    /** Whether the number that ends at [end] says how many times, and not when: "שלוש" of "שלוש פעמים ביום". */
    private fun countsTimes(end: Int): Boolean = nextWord(end)?.let(::keyOf) == TIMES

    /** The tokens that go on from the first word of a zman. */
    private val insideZman: Set<Int> by lazy {
        val at = lattice.tokens.indices.filter { lattice.tokens[it].type != TokenType.PUNCT }
        ZmanTimes.insideNames(at.map(::keyOf)).mapTo(HashSet()) { at[it] }
    }

    /** The tokens of an "ערב" that is a day, the eve of a holy one, and no part of a day ([HolyDayEve]). */
    private val eves: Set<Int> by lazy { ofWords(HolyDayEve::isAt) }

    /** The tokens that go on from the days before them to one more holy day: "וחג" of "כל ערב שבת וחג". */
    private val moreHolyDays: Set<Int> by lazy { ofWords(HolyDayEve::goesOnAt) }

    /**
     * The start of tomorrow when the request says "מחר" (or "מחרתיים"), else null. A time of day in such a request is
     * placed from there: the "מחר" of "תעיר אותי מחר בשבע" is a literal of the template, so the `time` slot sees only
     * "בשבע", which at 18:00 would otherwise be the evening that is soon (docs/nlu/stage1-rules.md §4).
     */
    private val startOfTomorrow: LocalDateTime? by lazy {
        val says = lattice.tokens.any { HebrewNormalizer.key(it.text) in TOMORROW }
        if (says) now.toLocalDate().plusDays(1).atStartOfDay() else null
    }

    private val entityCache = HashMap<Long, Boolean>()

    /**
     * Whether the span can fill a free slot of [type]. No capture ends with a dangling function word ("האפליקציה של"),
     * nor starts with a unit of time right after a number (in "כל שלוש שעות לקחת כדור" the number is a duration, not
     * an hour, so "שעות לקחת כדור" is no text). Nor does one start with a unit of time, a number, "ראש" or "פעם" right
     * after "כל": "כל שבוע", "כל שעתיים", "כל 10 דקות", "כל ראש חודש" and "כל פעם ש…" say how often something
     * repeats, so "שעתיים לשתות מים" is no reminder's text, and "כל" is no set of weekdays there. After "כל שבוע" one
     * does not start with a weekday either: "כל שבוע ביום שלישי" names the day.
     *
     * A capture with more of the request after it does not end with a repeat ("כל יום", "כל שבוע", "כל ערב", "כל
     * יום ראשון"): in "לשים את הפח כל שבוע בשמונה" the repeat and the time after it are the schedule. At the end of the
     * request the repeat can be the text's own ("פתק: לבדוק את המים כל יום"). Nor does such a capture end with a lone
     * proclitic: the "ב" of "כל חודש ב-10" belongs to the number after it, unless the word after it has a proclitic of
     * its own ("פרק ב בפרדס"). A capture that starts the request does not
     * start with a repeat that more follows ("כל יום שישי בצהריים תוסיף חלות"): there the repeat is when the rest is
     * done, a trigger clause of an automation (stage1-rules.md §5).
     *
     * After "כל יום" no capture starts with a weekday either: "תזכורת כל יום חמישי" repeats on Thursdays, and
     * "חמישי" is not its text. Nor does one start with "תמיד" right after a weekday: "ביום שני תמיד" repeats.
     *
     * An entity does not start with a function word either ("של הבנק", "את השער"), holds no command verb
     * ("ותכוון") and no clause ("אמא כשאני יוצא מהעבודה"), does not run on past the end of a sentence ("לסבתא. מה?":
     * the contact is "סבתא"), and is not just a number ("מאה ואחת", "0541234567"); a contact holds no digits at all.
     *
     * Nor is when something is done a part of a name ([endsWithWhen]): "לירושלים בשמונה בבוקר" goes to "ירושלים", and "אמא
     * היום" is no contact. An installed app may be called so, and a list may be named for a day ("קניות לשבת"), not for
     * an hour. Neither does a name go on into a question ("לירושלים מתי מגיעים"), nor up to a word that leads to an
     * hour ("חיפה עד" of "חיפה עד תשע"). And a place ends where the trip is said to start ("ליבנה | מאשקלון") or to go
     * ("מתל אביב | ליפו").
     *
     * With [nameStarted] the template has the words before it in a known name ([takesStartOfName]).
     */
    fun plausibleCapture(type: SlotType, start: Int, end: Int, nameStarted: Boolean = false): Boolean {
        val key = (type.ordinal.toLong() shl 40) or (start.toLong() shl 20) or end.toLong()
        return entityCache.getOrPut(if (nameStarted) key.inv() else key) { checkCapture(type, start, end, nameStarted) }
    }

    /**
     * Whether the word before [start] starts a known name that goes on at [start], and is one of [words], those that the
     * template says before the slot: "המרכזית" is the stop of "תחנה {stop}" in "בתחנה המרכזית".
     */
    fun takesStartOfName(start: Int, words: Set<String>): Boolean =
        words.isNotEmpty() && lattice.isBoundary(start) && lattice.tokenOf(start) in inNameBefore &&
            tokenBefore(start)?.let { SlotWords.matches(keyOf(it), words) } == true

    private fun checkCapture(type: SlotType, start: Int, end: Int, nameStarted: Boolean): Boolean {
        val words = lattice.spanWords(start, end)
        if (words.isEmpty()) return false
        val keys = words.map { HebrewNormalizer.key(it) }
        // A name that is known is one, whatever its words say elsewhere: "אושר עד", "תחנת הדלק".
        if (type == SlotType.PLACE && places.isLongName(keys)) return isPlaceName(words, keys, start, end, nameStarted)
        if (keys.last() in STOP_LAST) return false
        // "השיר | הזה של מי" names no song.
        if (keys.first() in THIS_ONE || keyOf(lattice.tokenOf(start)) in THIS_ONE) return false
        // "תיצרו רשימה עבורי" and "תנגנו שוב" say no name.
        if (type == SlotType.TEXT && keys.size == 1 && keys[0] in NO_TEXT) return false
        if (type == SlotType.TEXT && startsAnother(keys, start)) return false
        // "אל תוסיפי את החלב לרשימה" forbids, and is nothing to put in a list.
        if (type == SlotType.TEXT && keys.size > 1 && keys[0] in negations && keys[1] in commandForms &&
            onlyFillersBefore(start)
        ) {
            return false
        }
        if (cutsBeside(keys, end)) return false
        if (type == SlotType.TEXT && cutsDuration(words, end)) return false
        if (keys.first() in UNITS_OF_TIME && afterNumber(start)) return false
        if (afterEvery(start) && repeatsHowOften(words.first(), start)) return false
        if ((afterEveryWeek(start) || afterEveryDay(start)) && startsWithWeekday(words)) return false
        if (keys.first() == ALWAYS && afterWeekday(start)) return false
        if (endsWithRepeat(words) && wordFrom(end)) return false
        // "אימון בימי | שני ורביעי": the days that follow go with that word, and it is no part of a name.
        if (keys.last() in OF_DAYS && beforeWeekday(end)) return false
        // Only how often it is, is no text: "תזכיר לי כל יום שישי" lacks what to do.
        if (type == SlotType.TEXT && MeaningfulWords.isRepeat(words)) return false
        if (endsWithProclitic(end) && wordFrom(end)) return false
        if (startsRepeating(words) && !wordBefore(start)) return false
        // Nor inside "ביום האחרון של כל חודש עברי": "עברי" is of the month, and of no reminder.
        if (lattice.isBoundary(start) && lattice.tokenOf(start) in inMonthDay) return false
        // Nor does one start inside the name of a place: "חנה" of "פרדס חנה" is no book of the app "פרדס".
        if (lattice.isBoundary(start) && lattice.tokenOf(start) in inNameBefore && !nameStarted) return false
        if (!type.isEntity) return true
        // Nor inside its first word: "שאני יוצא" of "כשאני יוצא".
        if (keys.first() in ENTITY_STOP_FIRST || startsClause(keyOf(lattice.tokenOf(start)))) return false
        if (type == SlotType.APP && isThing(words.first())) return false
        if (cutsPhrase(start, end)) return false
        if (crossesSentenceEnd(start, end)) return false
        for ((i, k) in keys.withIndex()) {
            val command = k in commandForms || (k.length > 2 && k[0] == 'ו' && k.substring(1) in commandForms)
            val inName = (nameStarted && i == 0) || (type == SlotType.PLACE && places.isInName(keys, i))
            if (command && !inName) return false
            if (startsClause(k) && !inName) return false
        }
        if (type == SlotType.PLACE && (keys + keyOf(lattice.tokenOf(start))).any(::isNotOfPlace)) return false
        if (type != SlotType.LIST && keys.indices.any { asksIn(keys, it) }) return false
        if (type == SlotType.CONTACT && cutsContact(start, end)) return false
        val installed = { type == SlotType.APP && apps.distance(words) != null }
        if (endsWithWhen(words, start, end, type) && !installed()) return false
        if (type == SlotType.PLACE) return isPlaceName(words, keys, start, end, nameStarted)
        val numeric = setOf(TokenType.NUMBER, TokenType.PHONE, TokenType.TIME, TokenType.DATE, TokenType.URL)
        val tokens = lattice.tokens
        val first = lattice.tokenOf(start)
        val last = lattice.tokenOf(end)
        if (type == SlotType.CONTACT && (first until last).any { tokens[it].type in numeric }) return false
        if ((first until last).all { tokens[it].type in numeric || tokens[it].type == TokenType.PUNCT }) return false
        return HebrewNumbers.parseWords(words) == null
    }

    /**
     * Whether a free text with the [keys] is the start of a request, and says that it is another one: "איך | רשימת המשימות"
     * and "תכיני | רשימה של ההתראות" add nothing to a list. A text that is the whole request is not cut from one.
     */
    private fun startsAnother(keys: List<String>, start: Int): Boolean =
        lattice.isBoundary(start) && (QuestionWords.starts(keys.first()) || keys.any { it in commandForms }) &&
            keys.indices.any { i ->
                (keys[i] in commandForms || (i == 0 && QuestionWords.starts(keys[i]))) &&
                    onlyFillersBefore(lattice.boundaryNode(lattice.tokenOf(start) + i))
            }

    /** Whether nothing but fillers comes before [node]: "היי רובוט | תכיני". */
    private fun onlyFillersBefore(node: Int): Boolean {
        val reached = hashSetOf(lattice.boundaryNode(0))
        for (token in 0 until lattice.tokenOf(node)) {
            val at = lattice.boundaryNode(token)
            if (at !in reached) continue
            if (lattice.tokens[token].type == TokenType.PUNCT) reached += lattice.boundaryNode(token + 1)
            lattice.unitsFrom[at].filter { it.kind == UnitKind.FILLER }.forEach { reached += it.to }
        }
        return node in reached
    }

    /**
     * Whether [end] is inside a phrase that is said as one ("אני צריך", "תודה רבה"): "רונית תודה" of "לרונית תודה רבה" is no
     * name, and the message is not "רבה".
     */
    private fun cutsPhrase(start: Int, end: Int): Boolean = (start until end).any { node ->
        lattice.isBoundary(node) && lattice.unitsFrom[node].any { it.kind == UnitKind.FILLER && it.to > end }
    }

    /** Whether a known contact is called by the words from [start] and on after [end]: "רונית" of "רונית לב". */
    private fun cutsContact(start: Int, end: Int): Boolean {
        val most = maxWords(Known.CONTACTS)
        if (most < 2 || !lattice.isBoundary(end)) return false
        val last = minOf(lattice.tokenOf(start) + most, lattice.tokens.size)
        return (lattice.tokenOf(end) + 1..last).any { token ->
            knownName(Known.CONTACTS, start, lattice.boundaryNode(token)) == 0.0
        }
    }

    /** Whether the word [key] starts a clause that says when or if: "אמא | כשאני יוצא", "אמא | אם הסוללה חלשה". */
    private fun startsClause(key: String): Boolean =
        key in CLAUSE_WORDS || (key.length > 3 && key.startsWith(WHEN_PREFIX) && key !in NOT_WHEN)

    /** Whether the word [key] is in no name of a place, also after "ו": "אני בחיפה | וצריך להגיע לעכו". */
    private fun isNotOfPlace(key: String): Boolean =
        key in NOT_OF_PLACE || (key.startsWith("ו") && key.substring(1) in NOT_OF_PLACE)

    /**
     * Whether [words], with the [keys], from [start] to [end], may be the whole name of a place. "הבאה" of "הרכבת הבאה
     * לעכו" says which train, "קו 71" of "עם קו 71 לרמות" which bus, and "תחנת" of "תחנת הרכבת" needs the word after it.
     */
    private fun isPlaceName(
        words: List<String>,
        keys: List<String>,
        start: Int,
        end: Int,
        nameStarted: Boolean,
    ): Boolean {
        val first = lattice.tokenOf(start)
        if (keyOf(first) in WHICH_ONE || places.isHere(keys.first()) || keys == MY_PLACE) return false
        if (keys.indices.any { tellsOfWay(keys, it) }) return false
        if (SlotWords.matches(keys.last(), PlaceNames.BEFORE_REST_OF_NAME) && wordFrom(end)) return false
        if (!isWholeKnownName(start, end, nameStarted) || !endsBeforeOrigin(keys, first, end)) return false
        if (lattice.isBoundary(start) && (startsOrigin(first) || first in toPlaces)) return false
        if (isOrigin(start) && (first + 1 until lattice.tokenOf(end)).any { it in destinations }) return false
        val before = if (first > 0) keyOf(first - 1) else null
        val ofLine = words.indices.any { i ->
            (if (i == 0) before else keys[i - 1]) == LINE && isWholeNumber(listOf(words[i]))
        }
        return !ofLine && !cutsNumberOff(keys, end) && !isWholeNumber(words)
    }

    /**
     * Whether "הכי" at [i] of [keys] tells of the way and not of the place: "לחיפה | הכי מהר", "הדרך | הכי מהירה להירדם",
     * and not "תחנת הדלק הכי קרובה".
     */
    private fun tellsOfWay(keys: List<String>, i: Int): Boolean =
        keys[i] == MOST && (i == 0 || i == keys.lastIndex || keys[i + 1] in OF_WAY)

    /**
     * Whether a value from [start] to [end] cuts no known name: not "ראשון" nor "ציון לחיפה" of "מראשון לציון לחיפה",
     * and "למשרד" of "למשרד הפנים" is not the office. With [started] the template has the words of the name before it.
     */
    private fun isWholeKnownName(start: Int, end: Int, started: Boolean = false): Boolean =
        (started || lattice.tokenOf(start) !in inNameBefore) && nextWord(end) !in inNameBefore

    /**
     * Whether a place from the token [first] to the node [end], with the [keys], leaves out where the trip starts:
     * "יבנה" of "ליבנה מאשקלון". In "לבית של רבקה מהעבודה" the word with מ tells which Rivka it is, and stays, unless it
     * is "מהבית" or "מכאן".
     */
    private fun endsBeforeOrigin(keys: List<String>, first: Int, end: Int): Boolean {
        var i = 0
        var owned = false
        for (k in first until lattice.tokenOf(end)) {
            if (lattice.tokens[k].type == TokenType.PUNCT) continue
            if (k > first && startsOrigin(k) && (!owned || keys[i] in FROM_HOME_OR_HERE)) return false
            owned = owned || keys[i] == OF
            i++
        }
        val next = nextWord(end)
        return !owned || next == null || !startsOrigin(next) || keyOf(next) in FROM_HOME_OR_HERE
    }

    /** The token of the next word from [node] on, or null at the end of the request. */
    private fun nextWord(node: Int): Int? =
        (lattice.tokenOf(node) until lattice.tokens.size).firstOrNull { lattice.tokens[it].type != TokenType.PUNCT }

    /** The tokens that say where a trip starts ("מאשקלון" of "ליבנה מאשקלון"). */
    private val origins: Set<Int> by lazy { ofWords(places::startsOrigin) }

    /** The tokens that say where a trip goes, after where it starts ("ליפו" of "מתל אביב ליפו"). */
    private val destinations: Set<Int> by lazy { ofWords(places::startsDestination) }

    /** The tokens that are a ל and a known place, whether they come after another one or not: "לחיפה". */
    private val toPlaces: Set<Int> by lazy { ofWords(places::isToPlace) }

    /** The tokens of names of several words that are known: a number there is no value ("מאה שערים", "מרכז השמונה"). */
    private val inPlaceName: Set<Int> by lazy { ofWords(places::isInName) }

    /** The tokens that a known name goes on with, so no place starts there or ends before: "לציון" of "ראשון לציון". */
    private val inNameBefore: Set<Int> by lazy { ofWords(places::goesOn) }

    /** The tokens after the first of "ביום האחרון של כל חודש עברי" and its like ([MonthEdge]). */
    private val inMonthDay: Set<Int> by lazy {
        ofWords { keys, i -> (0 until i).any { from -> (MonthEdge.at(keys, from)?.first ?: 0) > i - from } }
    }

    /** The tokens whose words are [found] among the words of the request. */
    private fun ofWords(found: (keys: List<String>, i: Int) -> Boolean): Set<Int> {
        val at = lattice.tokens.indices.filter { lattice.tokens[it].type != TokenType.PUNCT }
        val keys = at.map(::keyOf)
        return at.indices.filter { found(keys, it) }.mapTo(HashSet()) { at[it] }
    }

    /** Whether the word at [token] says where a trip starts ([PlaceNames.startsOrigin]). */
    private fun startsOrigin(token: Int): Boolean = token in origins

    /** Whether a place that has [role] in its template may be read from [node] on. */
    fun mayStartAt(node: Int, role: PlaceRole): Boolean = when (role) {
        PlaceRole.PLACE -> !isOrigin(node)
        PlaceRole.START -> isOrigin(node) || (wordWithFrom(node)?.let { !isSaidWhole(it) } ?: startsWithoutFrom(node))
        PlaceRole.START_AFTER_DESTINATION -> isOrigin(node)
    }

    private val withoutFrom = HashMap<Int, Boolean>()

    /**
     * Whether a trip may start at [node] though no מ says so: "רכבת תל אביב חיפה", "בין נתניה לחדרה". Only a place that
     * is known does, and only when no other word says from where: "כרטיס" of "כרטיס רכבת לחיפה" starts none.
     */
    private fun startsWithoutFrom(node: Int): Boolean = withoutFrom.getOrPut(node) {
        origins.isEmpty() && (tokenBefore(node)?.let(::keyOf) == BETWEEN || places.mayStart(keysFrom(node)))
    }

    private fun keysFrom(node: Int): List<String> =
        lattice.spanWords(node, lattice.end).map { HebrewNormalizer.key(it) }

    /** Whether people say the word at [token] as it is, so that its מ is no "from": "מרכזית", "מסלול". */
    private fun isSaidWhole(token: Int): Boolean = keyOf(token) != PlaceNames.FROM &&
        (fuzzy.isWord(keyOf(token)) || lattice.unitsFrom[lattice.boundaryNode(token)].any { it.surface && it.known })

    /** Whether a name that starts at [node], after a מ, is where a trip starts. */
    private fun isOrigin(node: Int): Boolean = wordWithFrom(node)?.let(::startsOrigin) == true

    /** The token of the word that [node] is in, after its מ, or of the מ before it ("מ-אשקלון"); null without a מ. */
    private fun wordWithFrom(node: Int): Int? {
        val token = lattice.tokenOf(node)
        if (!lattice.isBoundary(node)) return token.takeIf { keyOf(it).startsWith(PlaceNames.FROM) }
        return tokenBefore(node)?.takeIf { keyOf(it) == PlaceNames.FROM }
    }

    /** The token of the last word that ends before the word of [node]. */
    private fun tokenBefore(node: Int): Int? =
        (lattice.tokenOf(node) - 1 downTo 0).firstOrNull { lattice.tokens[it].type != TokenType.PUNCT }

    private fun keyOf(token: Int): String = HebrewNormalizer.key(lattice.tokens[token].text)

    /**
     * Whether what starts at [node] is asked about: a question word, or "אם", comes between it and the verb of the
     * request ("תגיד לי איפה אפשר | לקנות חלב"). One before that verb asks nothing of it ("מה נשמע, תקבע | פגישה").
     */
    fun isAsked(node: Int): Boolean {
        val before = (lattice.tokenOf(node) - 1 downTo 0).map(::keyOf).takeWhile { it !in commandForms }
        return before.any { QuestionWords.asks(it) || it == WHETHER }
    }

    /** "שתיים" and "6" are no place. Two numbers may be one: "32.08, 34.78" is a point on the map. */
    private fun isWholeNumber(words: List<String>): Boolean = HebrewNumbers.parseWords(words)?.let { it % 1.0 } == 0.0

    /** Whether [word] is a thing in a house or a car ("הדלת", "חלון"): what is opened there is not an app. */
    private fun isThing(word: String): Boolean {
        val key = HebrewNormalizer.key(word)
        return key in THINGS || (key.length > 2 && key[0] == 'ה' && key.substring(1) in THINGS)
    }

    /** Whether a question starts at [i] of [keys]: "לירושלים | מתי מגיעים", and not "כפר כמה", which is a place. */
    private fun asksIn(keys: List<String>, i: Int): Boolean =
        QuestionWords.asks(keys[i]) && !(i > 0 && places.isInName(keys, i))

    /**
     * Whether a name of [type] that is [words], from [start] to [end], ends with when something is done
     * ([WhenWords.say]), or is nothing else. For a list only an hour is that ([WhenWords.sayHour]).
     */
    private fun endsWithWhen(words: List<String>, start: Int, end: Int, type: SlotType): Boolean {
        if (WhenWords.leadsToHour(words.last()) || WhenWords.isPartOfDay(words)) return true
        val last = lattice.tokenOf(end)
        return (lattice.tokenOf(start) + 1 until last).any { last in whenFrom(type, it) } ||
            saysWhen(type, words, before = null)
    }

    /**
     * Whether [words], after the word [before] of a name of [type], say when something is done. A person is named for no
     * day: "ישראל היום" is a newspaper, and "תתקשר לישראל היום" a call.
     */
    private fun saysWhen(type: SlotType, words: List<String>, before: String?): Boolean = when (type) {
        SlotType.LIST -> WhenWords.sayHour(words, before)
        SlotType.CONTACT -> WhenWords.say(words)
        else -> WhenWords.say(words, before)
    }

    private val whenCache = HashMap<Int, List<Int>>()

    /** Where words end that start at token [first], after a name of [type] or in it, and say when something is done. */
    fun whenFrom(type: SlotType, first: Int): List<Int> {
        val kind = if (type == SlotType.LIST || type == SlotType.CONTACT) type.ordinal else SlotType.PLACE.ordinal
        return whenCache.getOrPut(kind * lattice.tokens.size + first) {
            val tokens = lattice.tokens
            if (tokens[first].type == TokenType.PUNCT) return@getOrPut emptyList()
            val before = tokens.subList(0, first).lastOrNull { it.type != TokenType.PUNCT }?.text
            (first + 1..minOf(first + WhenWords.MAX_WORDS, tokens.size)).filter { last ->
                tokens[last - 1].type != TokenType.PUNCT && saysWhen(type, words(first, last), before)
            }
        }
    }

    /** Where words end that start at token [first] and say which days something repeats on: "בימים ראשון עד חמישי". */
    fun repeatsFrom(first: Int): List<Int> = repeats.getOrPut(first) {
        val tokens = lattice.tokens
        if (first >= tokens.size || tokens[first].type == TokenType.PUNCT) return@getOrPut emptyList()
        (first + 2..minOf(first + WhenWords.MAX_WORDS, tokens.size)).filter { last ->
            tokens[last - 1].type != TokenType.PUNCT && MeaningfulWords.isRepeat(words(first, last))
        }
    }

    private val repeats = HashMap<Int, List<Int>>()

    private fun words(first: Int, last: Int): List<String> =
        lattice.tokens.subList(first, last).filter { it.type != TokenType.PUNCT }.map { it.text }

    /**
     * Whether a place that is [keys] and ends at [end] leaves out the number of its name: "באר" of "באר שבע בבוקר", and
     * "בן יהודה" of "בן יהודה 12", a house in the street. After a place that is known, a noun or a short word, a number
     * is an hour ("לירושלים 8", "לתחנה המרכזית 8").
     */
    private fun cutsNumberOff(keys: List<String>, end: Int): Boolean {
        val next = lattice.tokenOf(end)
        if (next >= lattice.tokens.size || !WhenWords.isBareNumber(lattice.tokens[next].text)) return false
        if (SlotWords.matches(keys.last(), BEFORE_NUMBER_OF_NAME)) return true
        val street = !places.endWithName(keys) && !fuzzy.isNoun(keys.last()) &&
            (keys.size > 1 || keys[0].length >= MIN_STREET)
        return street && WhenWords.startsWithLoneNumber(words(next, lattice.tokens.size))
    }

    /**
     * Whether [words] start at [start] with the number of the name before them, which is no hour: "לדוד מבאר | שבע",
     * "חבילה מקומה | 3", "לרחוב הרצל | 8". With its part of the day or its minutes it is one ("מתחנה | 8 בערב"), but not
     * after a word that is no name without its number ("לבאר | שבע בבוקר").
     */
    private fun startsWithNumberOfName(start: Int, words: List<String>): Boolean {
        if (!lattice.isBoundary(start) || !WhenWords.isNumber(words.first())) return false
        val before = lattice.tokens.getOrNull(lattice.tokenOf(start) - 1)?.text ?: return false
        if (SlotWords.matches(before, ONLY_WITH_NUMBER, NO_ARTICLE)) return true
        return (SlotWords.matches(before, NUMBERED, NO_ARTICLE) || isInStreet(lattice.tokenOf(start))) &&
            words.indices.none { WhenWords.isWholeClock(words.subList(0, it + 1)) }
    }

    /** Whether the words right before the token [number] are a street: "רחוב הרצל | 8", "שדרות דוד המלך | 5". */
    private fun isInStreet(number: Int): Boolean {
        val before = words(maxOf(0, number - STREET_WORDS - 1), number)
        val street = before.dropLast(1).indexOfLast { SlotWords.matches(it, STREETS) }
        return street >= 0 && before.drop(street + 1).none(WhenWords::isNumber)
    }

    /** Whether the word before [node] is a number ("שלוש", "10"). */
    private fun afterNumber(node: Int): Boolean {
        var k = lattice.tokenOf(node) - 1
        while (k >= 0 && lattice.tokens[k].type == TokenType.PUNCT) k--
        if (k < 0) return false
        val before = lattice.tokens[k]
        return before.type == TokenType.NUMBER || HebrewNumbers.parseWords(listOf(before.text)) != null
    }

    private val afterEveryNodes: BooleanArray by lazy {
        BooleanArray(lattice.size) { node ->
            var k = lattice.tokenOf(node) - 1
            while (k >= 0 && lattice.tokens[k].type == TokenType.PUNCT) k--
            k >= 0 && HebrewNormalizer.key(lattice.tokens[k].text) in EVERY
        }
    }

    /**
     * Whether the word before [node] is "כל" or "בכל". The word after it says what repeats, so it is never skipped
     * ("כל ראש חודש" is not "כל חודש"), and a capture does not start with how often ([plausibleCapture]).
     */
    fun afterEvery(node: Int): Boolean = afterEveryNodes[node]

    /**
     * Whether [unit] is a negation right before a command verb: "אל תדליק", "לא תשתיק", "ולא תכבה". It forbids that
     * command, so it is never skipped: a reading that skipped it would do what was forbidden (stage1-rules.md §5).
     */
    fun negatesCommand(unit: LatticeUnit): Boolean {
        val key = unit.key
        val negation = key in negations || (key.length > 1 && key[0] == 'ו' && key.substring(1) in negations)
        if (!negation || lattice.offsetOf(unit.to) != 0) return false
        val next = lattice.tokens.getOrNull(lattice.tokenOf(unit.to)) ?: return false
        return next.type == TokenType.WORD && next.key in commandForms
    }

    /** Whether the word before [node] says the word there in the negative ("אל תדליק", "לא שקט"). */
    fun afterNegation(node: Int): Boolean {
        var k = lattice.tokenOf(node) - 1
        while (k >= 0 && lattice.tokens[k].type == TokenType.PUNCT) k--
        val key = lattice.tokens.getOrNull(k)?.key ?: return false
        return key in negations || (key.length > 1 && key[0] == 'ו' && key.substring(1) in negations)
    }

    /**
     * Whether a number or time slot at [node] would start with a weekday after "יום": "שני" of "יום שני" is Monday,
     * never two o'clock or the number 2 (U47, U48).
     */
    fun weekdayAsNumber(type: SlotType, node: Int): Boolean {
        if (type != SlotType.TIME && type != SlotType.NUMBER && type != SlotType.INTEGER && type != SlotType.DURATION) {
            return false
        }
        val tokens = lattice.tokens
        val first = lattice.tokenOf(node)
        if (lattice.offsetOf(node) != 0 || first >= tokens.size) return false
        if (HebrewWeekdays.parseWords(listOf(tokens[first].text), oneDay = true) == null) return false
        var k = first - 1
        while (k >= 0 && tokens[k].type == TokenType.PUNCT) k--
        return k >= 0 && HebrewNormalizer.key(tokens[k].text).let { it in DAY || it in DAY_WITH_PROCLITIC }
    }

    /**
     * Whether a time slot that ends at [node] is followed by a unit of time: "עשרים" of "עשרים דקות לפני הנץ" is a
     * number of minutes, never eight in the evening (U48).
     */
    fun numberBeforeUnit(type: SlotType, node: Int): Boolean {
        if (type != SlotType.TIME && type != SlotType.DATETIME) return false
        if (lattice.offsetOf(node) != 0) return false
        var k = lattice.tokenOf(node)
        while (k < lattice.tokens.size && lattice.tokens[k].type == TokenType.PUNCT) k++
        return k < lattice.tokens.size && HebrewNormalizer.key(lattice.tokens[k].text) in TIME_UNITS
    }

    /** [words] as the one day whose hours something is in: the "בשבת" of "כל שעה בשבת" is each Shabbat. */
    private fun dayOfHours(spec: SlotSpec, start: Int, words: List<String>, raw: String): ParsedSlot? {
        if (spec.type != SlotType.WEEKDAYS || !afterEveryHours(start)) return null
        return HebrewWeekdays.parseWords(words, oneDay = true)?.let { ParsedSlot(SlotValue.Weekdays(it, raw)) }
    }

    /** Whether the words before [node] are "כל שעה", "כל חצי שעה", "כל שעתיים" or "כל 20 דקות". */
    private fun afterEveryHours(node: Int): Boolean {
        val before = lattice.tokens.take(lattice.tokenOf(node)).filter { it.type != TokenType.PUNCT }
            .takeLast(MAX_INTERVAL_WORDS + 1).map { HebrewNormalizer.key(it.text) }
        val every = before.indexOfLast { it in EVERY }
        return every >= 0 && every < before.size - 1 && before.last().let { it in HOURS_OF_DAY || it in TIME_UNITS }
    }

    /** Whether the two words before [node] are "כל שבוע", "בכל שבוע" or "פעם בשבוע". */
    private fun afterEveryWeek(node: Int): Boolean {
        val tokens = lattice.tokens
        var k = lattice.tokenOf(node) - 1
        while (k >= 0 && tokens[k].type == TokenType.PUNCT) k--
        if (k < 1 || HebrewNormalizer.key(tokens[k].text) !in WEEK) return false
        var j = k - 1
        while (j >= 0 && tokens[j].type == TokenType.PUNCT) j--
        return j >= 0 && HebrewNormalizer.key(tokens[j].text).let { it in EVERY || it == ONCE }
    }

    /** Whether the two words before [node] are "כל יום" or "בכל יום". */
    private fun afterEveryDay(node: Int): Boolean {
        val tokens = lattice.tokens
        var k = lattice.tokenOf(node) - 1
        while (k >= 0 && tokens[k].type == TokenType.PUNCT) k--
        if (k < 1 || HebrewNormalizer.key(tokens[k].text) !in DAY) return false
        var j = k - 1
        while (j >= 0 && tokens[j].type == TokenType.PUNCT) j--
        return j >= 0 && HebrewNormalizer.key(tokens[j].text) in EVERY
    }

    /** Whether the word after [node] names a weekday. */
    private fun beforeWeekday(node: Int): Boolean =
        nextWord(node)?.let { HebrewWeekdays.parseWords(listOf(lattice.tokens[it].text), oneDay = true) } != null

    /** Whether the word before [node] names a weekday ("שני", "בשלישי", "ושבת"). */
    private fun afterWeekday(node: Int): Boolean {
        var k = lattice.tokenOf(node) - 1
        while (k >= 0 && lattice.tokens[k].type == TokenType.PUNCT) k--
        return k >= 0 && HebrewWeekdays.parseWords(listOf(lattice.tokens[k].text), oneDay = true) != null
    }

    /** Whether the span [start, end) has the end of a sentence (".", "?", "!") with a word after it inside the span. */
    private fun crossesSentenceEnd(start: Int, end: Int): Boolean {
        val tokens = lattice.tokens
        val first = lattice.tokenOf(start)
        val last = lattice.tokenOf(end)
        var ended = false
        for (k in first until last) {
            val t = tokens[k]
            if (t.type == TokenType.PUNCT) {
                if (t.text.any { it in SENTENCE_END }) ended = true
            } else if (ended) {
                return true
            }
        }
        return false
    }

    /** Whether [words] start with a weekday: "ביום שלישי", "בשלישי", "בימי שני וחמישי". */
    private fun startsWithWeekday(words: List<String>): Boolean =
        HebrewWeekdays.parseWords(words.take(2), oneDay = true) != null ||
            HebrewWeekdays.parseWords(words.take(1), oneDay = true) != null

    /** Whether [words] end with a repeat: "כל שבוע", "בכל חודש", "כל ערב", "כל יום ראשון". */
    private fun endsWithRepeat(words: List<String>): Boolean {
        val every = words.indexOfLast { HebrewNormalizer.key(it) in EVERY }
        if (every < 0 || every == words.size - 1) return false
        val tail = words.subList(every, words.size)
        val unit = HebrewNormalizer.key(tail[1])
        if (tail.size == 2 && (unit in REPEAT_UNITS || unit in PARTS_OF_DAY)) return true
        return HebrewWeekdays.parseWords(tail) != null
    }

    /** Whether [words] start with a repeat and go on after it: "כל ערב לנעול…", "בכל יום שישי בצהריים תוסיף…". */
    private fun startsRepeating(words: List<String>): Boolean {
        if (words.size < MIN_REPEAT_AND_MORE || HebrewNormalizer.key(words[0]) !in EVERY) return false
        val unit = HebrewNormalizer.key(words[1])
        if (unit in REPEAT_UNITS || unit in PARTS_OF_DAY) return true
        return (2..minOf(words.size - 1, MAX_REPEAT_WORDS)).any {
            HebrewWeekdays.parseWords(words.subList(0, it)) !=
                null
        }
    }

    /** Whether a word of the request comes before [node]. */
    private fun wordBefore(node: Int): Boolean {
        val tokens = lattice.tokens
        var k = lattice.tokenOf(node) - 1
        while (k >= 0 && tokens[k].type == TokenType.PUNCT) k--
        return k >= 0
    }

    /**
     * Whether the word before [node] is a lone proclitic, which belongs to the word after it ("ב" of "ב-10"). One letter
     * before a word that has a proclitic of its own is a word by itself: in "פרק ב בפרדס" the "ב" is the number.
     */
    private fun endsWithProclitic(node: Int): Boolean {
        val tokens = lattice.tokens
        var k = lattice.tokenOf(node) - 1
        while (k >= 0 && tokens[k].type == TokenType.PUNCT) k--
        if (k < 0 || tokens[k].type != TokenType.PROCLITIC) return false
        return tokens[k].text.length > 1 || !startsWithProclitic(node)
    }

    /**
     * Whether the span is a letter that is said as a number or a mark, and no proclitic of the word after it: "ל" of "בבא
     * קמא ל" and of "גיטין ל עמוד ב".
     */
    fun isLetter(start: Int, end: Int): Boolean = lattice.isLoneLetter(start, end) &&
        (!wordFrom(end) || !endsWithProclitic(end) || nextWord(end)?.let(::keyOf) in AFTER_LETTER)

    /** Whether the word at or after [node] is a proclitic, or a known word with one ("בפרדס", "ב-10"). */
    private fun startsWithProclitic(node: Int): Boolean {
        val tokens = lattice.tokens
        var k = lattice.tokenOf(node)
        while (k < tokens.size && tokens[k].type == TokenType.PUNCT) k++
        if (k == tokens.size) return false
        return lattice.unitsFrom[lattice.boundaryNode(k)].any { it.kind == UnitKind.PROCLITIC && !it.weak }
    }

    /** Whether a word of the request comes at or after [node]. */
    private fun wordFrom(node: Int): Boolean {
        val tokens = lattice.tokens
        var k = lattice.tokenOf(node)
        while (k < tokens.size && tokens[k].type == TokenType.PUNCT) k++
        return k < tokens.size
    }

    /**
     * Whether a capture of the words [keys], up to [end], ends before the hour or the day that its "לפני" or "אחרי" is of:
     * "לצאת עשר דקות לפני | שמונה", "לסיים לפני יום | חמישי".
     */
    private fun cutsBeside(keys: List<String>, end: Int): Boolean {
        val said = keys.takeLast(MOST_WHEN_WORDS).takeLastWhile { it !in BESIDE_WHEN }.size
        if (said == keys.size || keys[keys.size - 1 - said] !in BESIDE_WHEN) return false
        val from = lattice.tokenOf(end)
        val words = lattice.tokens.subList(maxOf(0, from - said), lattice.tokens.size).take(MOST_WHEN_WORDS).map {
            it.text
        }
        fun isWhen(count: Int) = HebrewDateTimes.parseWords(words.subList(0, count), now, TimePreference.FUTURE) != null
        return !isWhen(said) && (said + 1..words.size).any(::isWhen)
    }

    /**
     * Whether [words], up to [end], end inside how long before an hour it is: between a number and its unit ("חצי | שעה לפני
     * חצות"), or before "לפני" ("חצי שעה | לפני חצות").
     */
    private fun cutsDuration(words: List<String>, end: Int): Boolean {
        val next = nextWord(end)?.let(::keyOf) ?: return false
        if (next in BESIDE_WHEN) {
            return (1..minOf(words.size, MOST_LENGTH_WORDS)).any {
                HebrewDurations.parseWords(words.takeLast(it)) !=
                    null
            }
        }
        if (next !in UNITS_OF_TIME) return false
        return keyOf(lattice.tokenOf(end) - 1) in FRACTIONS || HebrewNumbers.parseWords(words.takeLast(1)) != null
    }

    /** Whether [word], at [node], says how often after "כל": a unit of time, a number, "ראש" (חודש) or "פעם". */
    private fun repeatsHowOften(word: String, node: Int): Boolean {
        if (HebrewNormalizer.key(word) in REPEAT_UNITS) return true
        if (lattice.tokens[lattice.tokenOf(node)].type == TokenType.NUMBER) return true
        return HebrewNumbers.parseWords(listOf(word)) != null
    }

    /** Fuzzy penalty of reading input key [input] as template key [expected], or null. */
    fun fuzzyPenalty(input: String, expected: String): Double? {
        val ofInput = fuzzyCache.getOrPut(input) { HashMap() }
        val cached = ofInput[expected]
        if (cached != null) return if (cached < 0) null else cached
        val p = fuzzy.penalty(input, expected)
        ofInput[expected] = p ?: -1.0
        return p
    }

    /** Whether [input], with the letters of [expected] but for ו and י, may be a way to spell it. */
    fun maySpell(input: String, expected: String): Boolean = fuzzy.maySpell(input, expected)

    /**
     * Whether [input] and [expected] are forms of two verbs, so that one is no misspelling of the other: "תזמין" (a
     * flight) is not "תזמן" (a meeting), nor "תיכנסי" "תכניסי".
     */
    fun isOtherVerb(input: String, expected: String): Boolean {
        val said = verbsOf[input] ?: return false
        val other = verbsOf[expected] ?: return false
        return said.none { it in other }
    }

    private companion object {
        /** What a time by a zman costs next to an hour of the clock ([byZman]). */
        const val BY_ZMAN = 0.1

        const val COLON = ":"

        /** What the name of a list comes after, and the most words it has before a colon ([colonAfterList]). */
        val INTO_LIST: Set<String> =
            setOf("לרשימה", "ברשימה", "לרשימת", "ברשימת").mapTo(HashSet()) { HebrewNormalizer.key(it) }
        const val MAX_LIST_NAME = 4

        /** Whose list it is, and no part of its name: "לרשימת הקניות שלי: חלב". */
        val OURS: Set<String> = setOf("שלי", "שלנו").mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** What starts no name of a list, but tells what comes after the colon: "לרשימה כמה דברים: חלב, ביצים". */
        val NO_LIST_NAME: Set<String> = setOf(
            "של", "את", "גם", "עוד", "כמה", "כל", "מה", "לי", "לנו", "לקנות", "דברים", "הדברים", "פריטים", "הפריטים",
            "הבאים", "הזאת", "הזו", "הזה", "חדשה", "החדשה", "בבקשה", "שלי", "שלנו",
        ).mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** [installedApp]'s cache entry for a span that names no installed app. */
        const val NO_NAME = -1.0

        val NONE = Any()

        /** Words an entity (a name, an app, a place) does not start with. */
        val ENTITY_STOP_FIRST: Set<String> = setOf(
            "את", "אותי", "אותו", "אותה", "אותנו", "אותם", "של", "על", "עם", "אל", "מה", "מי", "זה", "זאת", "זו",
            "כמה", "איך", "למה", "מתי", "איפה", "אם", "כי", "גם", "רק", "אבל", "או", "לי", "לך", "לו", "לה", "לנו",
            "לכם", "להם", "יש", "אין", "לא", "הזה", "הזאת", "אני", "אנחנו",
        ).mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /**
         * Things that are opened, closed or switched in a house or a car. An app name does not start with one, so "תפתח
         * את הדלת" is not a request to open an app (it is out of scope).
         */
        val THINGS: Set<String> = setOf(
            "דלת", "דלתות", "חלון", "חלונות", "שער", "שערים", "תריס", "תריסים", "וילון", "וילונות", "ברז", "ברזים",
            "תא", "מזגן", "מקרר", "ארון", "מגירה", "בקבוק", "קופסה", "קופסת", "תנור", "דוד", "מכסה", "מחסן", "חניה",
            "גג",
        ).mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** Words that a number after them completes to a place: "באר שבע", "קריית שמונה", "כביש 6", "טרמינל 3". */
        val BEFORE_NUMBER_OF_NAME: Set<String> = setOf(
            "באר", "קריית", "קרית", "כביש", "מספר", "טרמינל", "שער", "רציף", "בניין", "קומה", "תחנה", "חניון",
        ).mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** Those of them that are no name without it: "באר שבע", "קריית ארבע". */
        val ONLY_WITH_NUMBER: Set<String> = setOf("באר", "קריית", "קרית").mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** Words whose number says which one it is, of a place or not: "קו 5", "חדר 7", "פרק 3". */
        val NUMBERED: Set<String> = BEFORE_NUMBER_OF_NAME +
            setOf("קו", "אוטובוס", "חדר", "דירה", "כיתה", "פרק", "עמוד", "דף", "סעיף").map { HebrewNormalizer.key(it) }

        /** The letters before such a word. After "ה" it has no number: "מהתחנה 8" is at eight. */
        const val NO_ARTICLE: String = "ובלכמ"

        /** Words that point at the one just named: no name starts with them. */
        private val THIS_ONE: Set<String> = SlotWords.keys("הזה", "הזאת", "הזו", "האלה", "האלו")

        /** Where the one who asks is, as "מכאן": "כמה רחוקה אילת מהמיקום שלי". */
        private val MY_PLACE: List<String> = listOf("המיקום", "שלי").map(HebrewNormalizer::key)
        private val NO_TEXT: Set<String> =
            SlotWords.keys("עבורי", "עבורנו", "בשבילי", "בשבילנו", "אותי", "אותנו", "שוב")

        /** Words before the name of a street, which a number after it is a house of, and the most words of such a name. */
        val STREETS: Set<String> = SlotWords.keys("רחוב", "רח׳", "שדרות", "שד׳", "דרך", "סמטת")
        const val STREET_WORDS = 3

        /** The least letters of a street that is one word and is said with no word before it: "ז׳בוטינסקי 7". */
        const val MIN_STREET = 4

        /** Words that tell of the trip or ask about it, and are in no name of a place: "מאשדוד | כדי להספיק לרכבת". */
        val NOT_OF_PLACE: Set<String> = SlotWords.keys(
            "כדי", "כי", "אני", "אנחנו", "צריך", "צריכה", "צריכים", "צריכות", "רוצה", "רוצים", "להגיע", "לנסוע",
            "יוצא", "יוצאת", "יוצאים", "יוצאות", "נוסע", "נוסעת", "נוסעים", "נוסעות", "מגיע", "מגיעה", "מגיעים",
            "מגיעות", "עולה", "כרטיס", "כרטיסי", "קורה", "משהו",
        )

        /** "הכי מהר" and "הכי קצרה" are how to go, and no part of the place ([MatchContext.tellsOfWay]). */
        val MOST: String = HebrewNormalizer.key("הכי")
        val OF_WAY: Set<String> = SlotWords.keys("מהר", "מהיר", "מהירה", "קצר", "קצרה")

        /** Slots of an hour, which is not the number of a name ([MatchContext.parseTyped]). */
        val HOURS: Set<SlotType> = setOf(SlotType.TIME, SlotType.DATETIME)

        /** Slots of a day or an hour, which are not cut inside "ערב שבת" ([MatchContext.parseTyped]). */
        val WHEN: Set<SlotType> = HOURS + SlotType.DATE

        /** After it a word with מ says which one it is: "הבית של סבתא מירושלים". */
        val OF: String = HebrewNormalizer.key("של")
        val FROM_HOME_OR_HERE: Set<String> = SlotWords.keys("מהבית", "מכאן", "מפה")

        /** It says from where as מ does: "בין נתניה לחדרה". */
        val BETWEEN: String = HebrewNormalizer.key("בין")

        /** The word before the number of a bus ("קו 71"). */
        val LINE: String = HebrewNormalizer.key("קו")

        /** What is said of a bus or a branch, and starts no name of a place: "הבאה" of "הרכבת הבאה לעכו". */
        val WHICH_ONE: Set<String> = setOf(
            "הבא", "הבאה", "הבאים", "הבאות", "האחרון", "האחרונה", "האחרונים", "האחרונות", "הראשון", "הראשונה",
        ).mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** Words no capture ends with ("השער של", "לשים את הפח כל"). */
        val STOP_LAST: Set<String> = setOf("את", "של", "על", "עם", "אל", "גם", "או", "אם", "כי", "כל")
            .mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** Words no capture ends with before an hour or a day: they say when, together with it. */
        val BESIDE_WHEN: Set<String> = HebrewTimes.BEFORE + HebrewTimes.AFTER

        /** The words of the longest hour or day that is looked for after them: "רבע לשמונה בערב". */
        const val MOST_WHEN_WORDS = 4

        /** Words no capture starts with after a number: what is left of a duration whose number went to a time slot. */
        val UNITS_OF_TIME: Set<String> = setOf("דקות", "דקה", "שניות", "שעות", "שעה", "ימים", "שבועות")
            .mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** The words of "עשרים וחמש דקות". */
        const val MOST_LENGTH_WORDS = 3

        /** "חצי" and "רבע" of an hour. */
        val FRACTIONS: Set<String> = setOf("חצי", "רבע").mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** What follows "כל" when it says how often: "כל שבוע", "כל שעתיים", "כל ראש חודש", "כל פעם ש…". */
        val REPEAT_UNITS: Set<String> = setOf(
            "שנייה", "שניות", "דקה", "דקות", "רבע", "חצי", "שעה", "שעות", "שעתיים", "יום", "ימים", "יומיים", "שבוע",
            "שבועות", "שבועיים", "חודש", "חודשים", "חודשיים", "שנה", "שנים", "שנתיים", "ראש", "פעם", "פעמיים",
        ).mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** "כל" and "בכל": what follows says what repeats ("כל שבוע", "בכל יום ראשון"). */
        val EVERY: Set<String> = setOf("כל", "בכל").mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** "מחר" and "מחרתיים", with ל or ו: a time of day in the request is not today ([MatchContext.parseTyped]). */
        val TOMORROW: Set<String> = setOf("מחר", "למחר", "ומחר", "מחרתיים", "ומחרתיים", "למחרתיים")
            .mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** "תמיד" after a weekday makes it repeat ("ביום שני תמיד"). */
        val ALWAYS: String = HebrewNormalizer.key("תמיד")

        /** Words that start a clause after a name. */
        val CLAUSE_WORDS: Set<String> = setOf("אם", "כאשר", "ברגע").mapTo(HashSet()) { HebrewNormalizer.key(it) }
        const val WHEN_PREFIX = "כש"

        /** The parts of a book that come after the number of another: "גיטין ל | עמוד ב", "תהילים ל | פסוק ה". */
        val AFTER_LETTER: Set<String> = setOf("עמוד", "פסוק", "פרק", "סימן", "סעיף", "הלכה")
            .mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** Words that start with "כש" and are no clause: "מסעדה כשרה", "ועד כשרות". */
        val NOT_WHEN: Set<String> = setOf("כשרה", "כשרים", "כשרות", "כשרון", "כשרונות", "כשפים")
            .mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** "אם" between "תגיד לי" and the rest: what is said after it is asked about. */
        val WHETHER: String = HebrewNormalizer.key("אם")

        /** The day of "כל יום". */
        val DAY: Set<String> = setOf("יום").mapTo(HashSet()) { HebrewNormalizer.key(it) }
        val TIME_UNITS: Set<String> = setOf("דקות", "דקה", "שניות", "שנייה", "שניה", "שעות", "דק׳", "דק")
            .mapTo(HashSet()) { HebrewNormalizer.key(it) }
        val DAY_WITH_PROCLITIC: Set<String> = setOf("ביום", "ליום", "מיום", "וביום").mapTo(HashSet()) {
            HebrewNormalizer.key(it)
        }

        /** Punctuation that ends a sentence: an entity does not run on past it. */
        val SENTENCE_END: Set<Char> = setOf('.', '?', '!')

        /** What a minus sign before it belongs to: "-40 מעלות", "-5 כפול 2". */
        private val SIGNED = setOf(SlotType.NUMBER, SlotType.EXPRESSION)
        private const val MINUS = "מינוס"

        /** Slots of a number, which do not start in the middle of one ([MatchContext.parseTyped]). */
        val NUMBERS: Set<SlotType> = setOf(SlotType.NUMBER, SlotType.INTEGER, SlotType.PERCENT)
        const val AND: String = "ו"

        /** The week of "כל שבוע" and "פעם בשבוע", and the "פעם" of the latter. */
        val WEEK: Set<String> = setOf("שבוע", "בשבוע").mapTo(HashSet()) { HebrewNormalizer.key(it) }
        val ONCE: String = HebrewNormalizer.key("פעם")
        val HOURS_OF_DAY: Set<String> = setOf("שעה", "שעתיים").mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** The most words of an interval: "כל | שעה ועשרים דקות". */
        const val MAX_INTERVAL_WORDS = 3

        /** "כל ערב" and one more word: the shortest capture that starts with a repeat and goes on after it. */
        const val MIN_REPEAT_AND_MORE = 3

        /** The most words a repeat of weekdays has at the start of a capture: "בכל יום ראשון ושלישי". */
        const val MAX_REPEAT_WORDS = 5

        /** Days that make "ערב" one evening of the week: "כל ערב שישי". "שני" is also two of something. */
        val ONE_EVENING: Set<String> = SlotWords.keys("ראשון", "שלישי", "רביעי", "חמישי", "שישי", "ששי")

        /** Words that the days they are of come after: "בימי שני ורביעי", "בימים ראשון עד חמישי". */
        val OF_DAYS: Set<String> = SlotWords.keys("ימי", "בימי", "ימים", "בימים")

        /** Parts of the day that repeat after "כל": "כל ערב", "כל בוקר". */
        val PARTS_OF_DAY: Set<String> = setOf("בוקר", "צהריים", "צהרים", "ערב", "לילה")
            .mapTo(HashSet()) { HebrewNormalizer.key(it) }

        const val AT = "ב"
        val TIMES: String = HebrewNormalizer.key("פעמים")

        /** The most words of an hour before its part of the day: "בשמונה ועשרים דקות בערב", "ב-8 וחצי בערב". */
        const val MAX_HOUR_WORDS = 3
        val MONTH: Set<String> = SlotWords.keys("חודש", "לחודש", "בחודש")
    }
}

/**
 * Matches one compiled template against the lattice with dynamic programming over (template node, lattice node)
 * pairs, with memoization (docs/nlu/stage1-rules.md §3).
 *
 * Every step adds weight to the user side (input) and the reference side (template), matched or not:
 *
 * | step | user (matched/total) | template (matched/total) |
 * |---|---|---|
 * | literal word | 1/1 (1 − fuzzy penalty when fuzzy) | same |
 * | proclitic of the template (ל of "ל{contact}") | 0.2/0.2 | 0.2/0.2 |
 * | typed slot (time, number, enum…) | 0.5/0.5 | 0.5/0.5 |
 * | free-text or entity capture | 0/0.2 per filler word at its edges; 0/0.1 once if the reading has any capture | 0/0 |
 * | first word of a text that starts with given words (`{title:event_noun}`) | 1/1, like a literal | same |
 * | installed app's name, in a template that is only `{app}` | 1/1 per word (0.9 when only the skeleton matches) | same |
 * | skipped filler | 0/0.1 per word, 0/0.05 per proclitic | – |
 * | skipped proclitic letter | 0/0.05 (ו ה ש), 0/0.3 (others) | – |
 * | skipped input word | 0/1 (0/1.5 when it is a value; words that say when, right after a name, 0/1 together) | – |
 * | skipped template word / proclitic / slot | – | 0/1, 0/0.2 (0/0.6 before a free slot), 0/0.5 |
 *
 * The DP maximizes the additive surrogate `2·uM − 1.1·uT + 2·rM − 1.1·rT`; the final score of the best path is the
 * harmonic mean of `uM/uT` and `rM/rT`. Ties go to more typed slots, then fewer free-text words, then more literal
 * words and proclitics (the more specific template). Captures must look plausible
 * ([MatchContext.plausibleCapture]).
 */
internal class Matcher(private val ctx: MatchContext) {
    private val lattice: Lattice = ctx.lattice

    private class Best(
        val value: Double,
        val uM: Double,
        val uT: Double,
        val rM: Double,
        val rT: Double,
        val typed: Int,
        val freeWords: Int,
        val literals: Int,
        val capture: CaptureRef?,
        val next: Best?,
        /** The input unit this step skipped, if it skipped one. */
        val skipped: LatticeUnit? = null,
        /** Words of the template this reading did not find. */
        val missedWords: Int = 0,
        /** Words, other than question words, and typed values that this reading found of those its template must have. */
        val contentWords: Int = 0,
        /** Words, letters and slots of the template that this reading did not find. */
        val missed: Int = 0,
        /** The letter of the template before a name ("ל" of "ל{destination}") that this step did not find. */
        val lostLead: TemplateNode? = null,
    )

    /** A capture made on the best path; materialized into a [SlotCapture] only for the winner. */
    private class CaptureRef(
        val node: TemplateNode,
        val start: Int,
        val end: Int,
        val words: Int,
        val parsed: ParsedSlot?,
    )

    /** The [skipCost] of each unit, by the node that it starts at. Every step of every template asks for it. */
    private val skipCosts: Array<DoubleArray> = Array(lattice.unitsFrom.size) { l ->
        val units = lattice.unitsFrom[l]
        DoubleArray(units.size) { skipCost(units[it]) }
    }

    private lateinit var template: CompiledTemplate
    private lateinit var memo: Array<Best?>
    private lateinit var done: BooleanArray
    private var scope = 0

    /** The template is only a slot of names ([CompiledTemplate.onlyName]): it reads the request as one, or not at all. */
    private var onlyName: String? = null

    /** Only a path that finds every word, letter and slot that the template must have is looked for ([search]). */
    private var wholeOnly = false

    fun match(template: CompiledTemplate): TemplateMatch? {
        this.template = template
        scope = template.scope
        onlyName = template.onlyName
        val best = search(whole = false) ?: return null
        // "לעלות על הרכבת מחיפה לכיוון רחובות" reads best as a trip to "עלות על הרכבת" that says nothing of a ride (U13).
        // The best reading that finds all that the template must have, the train from Haifa, is the one that was meant.
        return read(best) ?: search(whole = true)?.let(::read)
    }

    /** The best path through the template; with [whole], the best one that misses none of its words, letters and slots. */
    private fun search(whole: Boolean): Best? {
        wholeOnly = whole
        val states = template.nodes.size * lattice.size
        memo = arrayOfNulls(states)
        done = BooleanArray(states)
        return solve(0, 0)
    }

    /** What the path [best] reads, or null when it says nothing of the template (U13). */
    private fun read(best: Best): TemplateMatch? {
        if (best.rM <= 0.0 || best.uM <= 0.0) return null
        val refs = ArrayList<CaptureRef>()
        val skipped = ArrayList<LatticeUnit>()
        val inside = ArrayList<LatticeUnit>()
        var b: Best? = best
        var lead: TemplateNode? = null
        var nameWithoutLead = false
        while (b != null) {
            b.lostLead?.let { lead = it }
            b.capture?.let {
                if (it.parsed == null && lead?.next?.contains(it.node.id) == true) nameWithoutLead = true
                lead = null
                refs += it
            }
            b.skipped?.let {
                skipped += it
                // Something was matched before this step, when less is left to match than there was at the start.
                if (b.rM < best.rM) inside += it
            }
            b = b.next
        }
        val captures = ArrayList<SlotCapture>(refs.size)
        for ((i, ref) in refs.withIndex()) {
            val capture = materialize(ref)
            captures += refs.getOrNull(i + 1)?.let { withWeekdayComplement(capture, ref, it) } ?: capture
        }
        // Free text, a question word and a word that the template only allows say nothing about which tool was meant: a
        // reading that misses a word ("תחנה", "גימטריה"), and finds nothing else that its template must have, is not
        // this tool's (U13, stage1-rules §3). "מתי יום ההולדת של יעל" is no stop named "יום ההולדת של יעל". Nor is one
        // that misses such a value and leaves out a word: "כמה אוקיינוסים יש", though "כמה זה" only waits for its sum.
        val lacks = best.missedWords > 0 || (skipped.isNotEmpty() && lacksValue(captures))
        if (best.contentWords == 0 && lacks) return null
        // Leaving part of the request to a free-text or entity slot costs once per reading, not per slot.
        val uT = best.uT + if (captures.any { it.free }) CAPTURE_COST else 0.0
        val user = if (uT <= 0.0) 1.0 else (best.uM / uT).coerceAtMost(1.0)
        val ref = if (best.rT <= 0.0) 1.0 else (best.rM / best.rT).coerceAtMost(1.0)
        val score = 2 * user * ref / (user + ref)
        return TemplateMatch(
            template,
            if (nameWithoutLead) minOf(score, NAME_WITHOUT_LEAD) else score,
            captures,
            user,
            ref,
            best.typed,
            best.freeWords,
            best.literals,
            skipped = skippedSpans(skipped),
            skippedInside = skippedSpans(inside),
            whole = best.missed == 0,
        )
    }

    private fun solve(t: Int, l: Int): Best? {
        val idx = t * lattice.size + l
        if (done[idx]) return memo[idx]
        val result = compute(t, l)
        memo[idx] = result
        done[idx] = true
        return result
    }

    private fun compute(t: Int, l: Int): Best? {
        var best: Best? = null
        if (t == template.endId) {
            if (l == lattice.end) return ZERO
        } else {
            for (s in template.nodes[t].next) best = better(best, advance(template.nodes[s], l))
        }
        // Skip an input unit.
        val units = lattice.unitsFrom[l]
        val costs = skipCosts[l]
        for (i in units.indices) {
            val u = units[i]
            val cost = costs[i]
            if (cost < 0 || !mayLeaveOut(u)) continue
            val rest = solve(t, u.to) ?: continue
            best =
                offer(
                    best,
                    rest,
                    uT = cost,
                    skipped = u.takeIf {
                        it.kind == UnitKind.WORD ||
                            it.kind == UnitKind.PROCLITIC
                    },
                )
        }
        // "בימים ראשון עד חמישי" is one thing that is left out, and its four words cost as one.
        if (lattice.isBoundary(l)) {
            val first = lattice.tokenOf(l)
            for (last in ctx.repeatsFrom(first)) best = better(best, leavingOut(t, first, last))
        }
        return best
    }

    /** Whether a path may go on without [node]: not without what must be said, nor when a whole reading is looked for. */
    private fun skips(node: TemplateNode): Boolean = !node.said && !wholeOnly

    private fun advance(node: TemplateNode, l: Int): Best? {
        var best: Best? = null
        val s = node.id
        when (node.kind) {
            NodeKind.END -> best = solve(s, l)

            NodeKind.WORDS -> {
                val units = lattice.unitsFrom[l]
                for (i in units.indices) {
                    val u = units[i]
                    if (u.kind != UnitKind.WORD) continue
                    val penalty = wordPenalty(u, node) ?: continue
                    val rest = solve(s, u.to) ?: continue
                    val w = 1.0 - penalty
                    val content = if (!node.needed || u.key in NodeWords.QUESTION_WORDS) 0 else 1
                    best = offer(best, rest, uM = w, uT = 1.0, rM = w, rT = 1.0, literals = 1, contentWords = content)
                }
                if (!skips(node)) return best
                // Only a word that says which tool this is counts as missed ("תחנה", "גימטריה"), not "זה" of "מי זה".
                val distinctive = if (node.tells) 1 else 0
                solve(s, l)?.let { best = offer(best, it, rT = WORD_WEIGHT, missedWords = distinctive, missed = 1) }
            }

            NodeKind.PROCLITIC -> {
                for ((to, extra) in procliticMatches(node, l)) {
                    val rest = solve(s, to) ?: continue
                    val w = PROCLITIC_WEIGHT
                    best = offer(best, rest, uM = w, uT = w + extra, rM = w, rT = w, literals = 1)
                }
                if (!skips(node)) return best
                val lead = node.takeIf(::beforeFreeSlot)?.takeUnless { startsWithLead(it, l) }
                val skip = if (lead != null) SKIPPED_SLOT_PROCLITIC else PROCLITIC_WEIGHT
                solve(s, l)?.let { best = offer(best, it, rT = skip, missed = 1, lostLead = lead) }
            }

            NodeKind.SLOT -> {
                best = slot(node, l)
                if (!skips(node)) return best
                // Without its first word, a text that starts with given words is a word of the template that is missing.
                val given = node.keys.isNotEmpty()
                val cost = if (given) WORD_WEIGHT else SKIPPED_SLOT
                solve(s, l)?.let {
                    best = offer(best, it, rT = cost, missedWords = if (given) 1 else 0, missed = 1)
                }
            }

            NodeKind.START -> Unit
        }
        return best
    }

    private fun slot(node: TemplateNode, l: Int): Best? {
        val spec = node.slot ?: return null
        onlyName?.let { return knownName(it, node, l) }
        if (node.keys.isNotEmpty()) return textFrom(node, l)
        if (node.role?.let { ctx.mayStartAt(l, it) } == false) return null
        ctx.exactNames(spec)?.let { names ->
            val isList = spec.known == Known.LISTS
            val colon = if (isList) ctx.colonAfterList(l) else null
            return exactName(node, l, names, colon, near = isList && colon == null)
        }
        val free = SlotParsers.isFreeText(spec.type)
        val maxWords = when {
            !free -> ctx.maxWords(spec)
            spec.type.isEntity -> SlotParsers.maxEntityWords(spec.type)
            else -> Int.MAX_VALUE
        }
        val tokens = lattice.tokens
        val firstToken = lattice.tokenOf(l)
        if (firstToken >= tokens.size) return null
        if (lattice.isBoundary(l) && tokens[firstToken].type == TokenType.PUNCT) return null
        val nameStarted = ctx.takesStartOfName(l, node.wordsBefore)
        var best: Best? = null
        var words = 0
        for (k in firstToken + 1..tokens.size) {
            val last = tokens[k - 1]
            if (last.type == TokenType.PUNCT) continue
            words++
            if (words > maxWords) break
            val m = lattice.boundaryNode(k)
            if (!lattice.hasContent(l, m) && !(spec.type == SlotType.ENUM && ctx.isLetter(l, m))) continue
            if (free) {
                // A text this long is what was pasted or dictated, and goes on to the end: every other place where it could
                // end costs a reading of its own.
                if (words > LONG_TEXT && (k until tokens.size).any { tokens[it].type != TokenType.PUNCT }) continue
                if (!ctx.plausibleCapture(spec.type, l, m, nameStarted)) continue
                val past = if (spec.type.isEntity) pastWhen(node.id, spec.type, k) else null
                val rest = better(solve(node.id, m), past) ?: continue
                val cost = edgeFillerCost(spec, l, m)
                val free = words - if (spec.asSaid) saidFillers(l, m) else 0
                best = offer(best, rest, uT = cost, freeWords = free, capture = CaptureRef(node, l, m, words, null))
            } else {
                if (ctx.weekdayAsNumber(spec.type, l) || ctx.numberBeforeUnit(spec.type, m)) continue
                val parsed = ctx.parseTyped(scope, l, m, spec) ?: continue
                if (node.digits?.let { digitsOf(parsed.value) in it } == false) continue
                val rest = solve(node.id, m) ?: continue
                val w = TYPED_SLOT_WEIGHT * (1.0 - parsed.penalty)
                best = offer(
                    best,
                    rest,
                    uM = w,
                    uT = TYPED_SLOT_WEIGHT,
                    rM = w,
                    rT = TYPED_SLOT_WEIGHT,
                    typed = 1,
                    capture = CaptureRef(node, l, m, words, parsed),
                    contentWords = if (saysWhichTool(node)) 1 else 0,
                )
            }
        }
        return best
    }

    /**
     * One of [names] at [l], and nothing else: it weighs like the words of the template, and counts as a typed value.
     * So does all that is said up to the token [colon], the name of a new list ([MatchContext.colonAfterList]). With [near],
     * a name that was heard almost right is taken for it ([InstalledApps.near]), and weighs less.
     */
    private fun exactName(node: TemplateNode, l: Int, names: InstalledApps, colon: Int?, near: Boolean): Best? {
        val tokens = lattice.tokens
        val firstToken = lattice.tokenOf(l)
        if ((names.isEmpty && colon == null) || firstToken >= tokens.size) return null
        if (lattice.isBoundary(l) && tokens[firstToken].type == TokenType.PUNCT) return null
        var best: Best? = null
        var words = 0
        for (k in firstToken + 1..tokens.size) {
            if (tokens[k - 1].type == TokenType.PUNCT) continue
            words++
            if (words > names.maxWords && (colon == null || k > colon)) break
            val m = lattice.boundaryNode(k)
            if (!lattice.hasContent(l, m)) continue
            val known = names.distance(lattice.spanWords(l, m))
            val heard = if (near && known == null) names.near(lattice.spanWords(l, m)) else null
            val distance = known ?: 0.0.takeIf { k == colon } ?: NEAR_NAME.takeIf { heard != null } ?: continue
            val rest = solve(node.id, m) ?: continue
            val total = WORD_WEIGHT * words
            val matched = total * (1.0 - distance)
            val value = SlotValue.Text(heard ?: lattice.spanText(l, m), lattice.spanRaw(l, m))
            val isNew = known == null && heard == null
            best = offer(
                best,
                rest,
                uM = matched,
                uT = total,
                rM = matched,
                rT = total,
                typed = 1,
                capture = CaptureRef(node, l, m, words, ParsedSlot(value, distance, isNewName = isNew)),
            )
        }
        return best
    }

    /**
     * A text that starts with one of the words of [node] ("פגישה עם דני" of "{title:event_noun}"). That word is weighed
     * like the template's own, and stays in the text; what comes after it is free. After ש it is a sentence and no name
     * ("תרשום שהפגישה עברה ליום חמישי"), and after a question word a part of the question ("תגיד לי איך | להכין פסטה").
     */
    private fun textFrom(node: TemplateNode, l: Int): Best? {
        val spec = node.slot ?: return null
        val type = spec.type
        val tokens = lattice.tokens
        val first = tokens.getOrNull(lattice.tokenOf(l)) ?: return null
        if (CLAUSE in first.text.take(lattice.offsetOf(l))) return null
        var best: Best? = null
        for (u in lattice.unitsFrom[l]) {
            if (u.kind != UnitKind.WORD) continue
            val penalty = wordPenalty(u, node) ?: continue
            if (!node.asked && ctx.isAsked(l)) return null
            val end = endOfHead(u, node) ?: continue
            var words = 0
            for (k in lattice.tokenOf(l) + 1..tokens.size) {
                if (tokens[k - 1].type == TokenType.PUNCT) continue
                words++
                val m = lattice.boundaryNode(k)
                if (m < end || !ctx.plausibleCapture(type, l, m)) continue
                val rest = solve(node.id, m) ?: continue
                val w = WORD_WEIGHT - penalty
                best = offer(
                    best,
                    rest,
                    uM = w,
                    uT = WORD_WEIGHT + edgeFillerCost(spec, l, m),
                    rM = w,
                    rT = WORD_WEIGHT,
                    // A text that is its first word and nothing else is less than a template with that word: "פגישה מחר" is
                    // the question of what there is, and no new event of that name.
                    freeWords = maxOf(words - 1, 1),
                    literals = 1,
                    capture = CaptureRef(node, l, m, words, null),
                    contentWords = if (node.needed) 1 else 0,
                )
            }
        }
        return best
    }

    /** Where what a text has to start with ends: after [u], or after the second word of it ("יום ההולדת"); null without it. */
    private fun endOfHead(u: LatticeUnit, node: TemplateNode): Int? {
        val seconds = node.seconds[u.key] ?: return u.to
        return lattice.unitsFrom[u.to]
            .firstOrNull { it.kind == UnitKind.WORD && (it.key in seconds || it.key.removePrefix(THE) in seconds) }?.to
    }

    /**
     * The path from [node] on, past the words at token [first] that say when: after a name of [type] ("תתקשר לאמא | היום
     * אחרי שמונה") they are one thing that this reading leaves out, however many words it takes to say it, so they cost
     * as one word. What they say is still told ([TemplateMatch.skipped]).
     */
    private fun pastWhen(node: Int, type: SlotType, first: Int): Best? {
        if (first >= lattice.tokens.size) return null
        var best: Best? = null
        for (last in ctx.whenFrom(type, first)) best = better(best, leavingOut(node, first, last))
        return best
    }

    /** The path from [node] on, past the tokens from [first] to [last], which cost as one word. */
    private fun leavingOut(node: Int, first: Int, last: Int): Best? {
        val tokens = lattice.tokens
        var step = solve(node, lattice.boundaryNode(last)) ?: return null
        for (k in last - 1 downTo first) {
            if (tokens[k].type == TokenType.PUNCT) continue
            val to = lattice.boundaryNode(k + 1)
            // The "ב" of "ב-20 לחודש" is a token of its own, and no word.
            val word = lattice.unitsFrom[lattice.boundaryNode(k)]
                .firstOrNull { it.to == to && (it.kind == UnitKind.WORD || it.kind == UnitKind.PROCLITIC) }
                ?: return null
            step = extend(step, uT = if (k == first) WORD_WEIGHT else 0.0, skipped = word)
        }
        return step
    }

    /**
     * The slot of a template that is only a slot of names: a name of [kind] ([MatchContext.knownName]), weighed like
     * the template's own words, so that "מחשבון" alone scores as a full match. It counts as a typed value, so a
     * template that says the same words itself is still the more specific reading ("פנס" of the torch).
     */
    private fun knownName(kind: String, node: TemplateNode, l: Int): Best? {
        val type = node.slot?.type ?: return null
        val tokens = lattice.tokens
        val firstToken = lattice.tokenOf(l)
        if (firstToken >= tokens.size) return null
        if (lattice.isBoundary(l) && tokens[firstToken].type == TokenType.PUNCT) return null
        var best: Best? = null
        var words = 0
        for (k in firstToken + 1..tokens.size) {
            if (tokens[k - 1].type == TokenType.PUNCT) continue
            words++
            if (words > ctx.maxWords(kind)) break
            val m = lattice.boundaryNode(k)
            if (!lattice.hasContent(l, m)) continue
            val distance = ctx.knownName(kind, l, m) ?: continue
            val rest = solve(node.id, m) ?: continue
            val total = WORD_WEIGHT * words
            val matched = total * (1.0 - distance)
            val raw = lattice.spanRaw(l, m)
            val named = if (type.isEntity) {
                SlotValue.Entity(type, lattice.spanText(l, m), raw)
            } else {
                SlotValue.Text(raw, raw)
            }
            best = offer(
                best,
                rest,
                uM = matched,
                uT = total,
                rM = matched,
                rT = total,
                typed = 1,
                capture = CaptureRef(node, l, m, words, ParsedSlot(named, distance)),
            )
        }
        return best
    }

    /** How many digits the whole number [value] is written in. */
    private fun digitsOf(value: SlotValue): Int = (value as? SlotValue.Number)?.value?.toLong().toString().length

    private fun materialize(c: CaptureRef): SlotCapture {
        val spec = c.node.slot!!
        val parsed = c.parsed
        if (parsed != null) {
            return SlotCapture(
                c.node.slotName,
                parsed.value,
                free = false,
                words = c.words,
                isNewName = parsed.isNewName,
            )
        }
        val start = if (spec.type == SlotType.PLACE) pastDirection(c.start, c.end) else c.start
        val raw = lattice.spanRaw(start, c.end)
        val value = if (spec.type.isEntity) {
            SlotValue.Entity(spec.type, lattice.spanText(start, c.end), raw)
        } else {
            SlotValue.Text(raw, raw)
        }
        return SlotCapture(c.node.slotName, value, free = true, words = c.words, headed = c.node.headed)
    }

    /** Where the name of a place starts that is read from [start]: after "כיוון" of "לכיוון ירושלים", which is no part of it. */
    private fun pastDirection(start: Int, end: Int): Int {
        if (lattice.isBoundary(start)) return start
        val next = lattice.boundaryNode(lattice.tokenOf(start) + 1)
        val word = lattice.spanWords(start, next).singleOrNull() ?: return start
        return if (HebrewNormalizer.key(word) == PlaceNames.DIRECTION && lattice.hasContent(next, end)) next else start
    }

    /**
     * "ארוחת שישי בשבע": the weekday is both the end of the text ("ארוחת שישי", a noun in construct state needs the
     * word after it) and the start of the date ("שישי בשבע", Friday at 7). The date keeps it, and the text before it
     * gets a copy when the text ends with one of [CONSTRUCT_NOUNS] and the weekday is said bare, without "ב" or "יום".
     * The "ערב" of "ארוחת ערב" is both in the same way: the name of the meal, and seven in the evening. So is the "בוקר"
     * of "ארוחת בוקר".
     */
    private fun withWeekdayComplement(capture: SlotCapture, ref: CaptureRef, next: CaptureRef): SlotCapture? {
        val text = capture.value as? SlotValue.Text ?: return null
        if (!capture.free || next.parsed == null) return null
        if (next.node.slot?.type != SlotType.DATE && next.node.slot?.type != SlotType.DATETIME) return null
        val tokens = lattice.tokens
        val first = lattice.tokenOf(next.start)
        if (lattice.tokenOf(ref.end) != first || first >= tokens.size) return null
        val last = lattice.spanWords(ref.start, ref.end).lastOrNull() ?: return null
        // A fast is named by its Hebrew date: "צום י״ז בתמוז" is the title, and the date is also when (U76).
        if (HebrewNormalizer.key(last) in FAST_NOUNS) {
            val date = lattice.spanText(next.start, next.end)
            if (!HebrewCalendarDates.isHebrewDate(date)) return null
            return SlotCapture(
                capture.name,
                SlotValue.Text("${text.value} $date", "${text.raw} ${lattice.spanRaw(next.start, next.end)}"),
                free = true,
                words = capture.words + SlotWords.words(date).size,
                headed = capture.headed,
            )
        }
        if (HebrewNormalizer.key(last) !in CONSTRUCT_NOUNS) return null
        val weekday = tokens[first].text
        if (HebrewNormalizer.key(weekday) !in ENDS_OF_NAME) return null
        return SlotCapture(
            capture.name,
            SlotValue.Text("${text.value} $weekday", "${text.raw} $weekday"),
            free = true,
            words = capture.words + 1,
            headed = capture.headed,
        )
    }

    /**
     * What the fillers at the edges of a capture cost: they are better skipped than captured, but in a text that is kept
     * as it was said ([SlotSpec.asSaid]) they are words like any other ("שלום בית").
     */
    private fun edgeFillerCost(spec: SlotSpec, start: Int, end: Int): Double =
        if (spec.asSaid) 0.0 else EDGE_FILLER_COST * edgeFillers(start, end)

    /** Filler words at the start and at the end of a capture. */
    private fun edgeFillers(start: Int, end: Int): Int {
        var c = 0
        if (lattice.unitsFrom[start].any {
                it.kind == UnitKind.FILLER && it.to <= end && it.filler!!.ownedBy(scope)
            }
        ) {
            c++
        }
        for (n in start + 1 until end) {
            if (!startsWord(n)) continue
            if (lattice.unitsFrom[n].any { it.kind == UnitKind.FILLER && it.to == end && it.filler!!.ownedBy(scope) }) {
                c++
                break
            }
        }
        return c
    }

    /**
     * The words of the fillers at the edges of a text that is kept as it was said: any other tool skips them, so they
     * make this reading no freer ("תכתוב לאמא שאני מגיע עכשיו" is as clear a message as without "עכשיו").
     */
    private fun saidFillers(start: Int, end: Int): Int {
        fun words(from: Int, to: Int) = lattice.tokenOf(to) - lattice.tokenOf(from)
        val lead = lattice.unitsFrom[start].filter { isSaid(it) && it.to < end }
            .maxOfOrNull { words(start, it.to) } ?: 0
        val tail = (start + 1 until end).firstNotNullOfOrNull { n ->
            lattice.unitsFrom[n].firstOrNull { startsWord(n) && isSaid(it) && it.to == end }?.let { words(n, end) }
        } ?: 0
        return lead + tail
    }

    /** Whether [unit] is a filler, and no command that starts the next part ("כשאומרים זמנים | תגיד מתי השקיעה"). */
    private fun isSaid(unit: LatticeUnit): Boolean = unit.kind == UnitKind.FILLER && unit.filler!!.ownedBy(scope) &&
        unit.filler.keys.first() !in ctx.commandForms

    /** Whether a word starts at [node], or follows only its ו ("ותודה"): "ברק" in "בני ברק" is a word, not "ב" and "רק". */
    private fun startsWord(node: Int): Boolean {
        val offset = lattice.offsetOf(node)
        return offset == 0 || lattice.tokens[lattice.tokenOf(node)].text.take(offset) == "ו"
    }

    /**
     * Ways to read the template proclitic [node] from lattice node [l]: a standalone proclitic token ("ל 054…",
     * "של"), or proclitic letters split off a word ("לרשימת"), optionally after a ו ("ולרשימת", cost 0.05).
     * Each match is (end node, extra user-side cost).
     */
    private fun procliticMatches(node: TemplateNode, l: Int): List<Pair<Int, Double>> {
        val stack = node.stack
        // "חלב ולחם" is one more item, and no list "חם": before a free value a ו goes on with what was said.
        val withVav = !beforeFreeSlot(node)
        val out = ArrayList<Pair<Int, Double>>(2)
        val before = lattice.tokens.getOrNull(lattice.tokenOf(l))?.text?.take(lattice.offsetOf(l))
        if (!withVav && before == "ו") return out
        for (u in lattice.unitsFrom[l]) {
            if (!u.surface || (u.kind != UnitKind.PROCLITIC && u.kind != UnitKind.WORD)) continue
            if (u.key == stack) {
                out += u.to to 0.0
            } else if (u.key == "ו$stack" && withVav) {
                out += u.to to LIGHT_PROCLITIC
            }
        }
        chains(l, "", stack, node.beforeSlot, withVav, out)
        return out
    }

    private fun chains(
        l: Int,
        letters: String,
        stack: String,
        allowWeak: Boolean,
        withVav: Boolean,
        out: MutableList<Pair<Int, Double>>,
    ) {
        for (u in lattice.unitsFrom[l]) {
            if (u.kind != UnitKind.PROCLITIC || u.surface || (u.weak && !allowWeak)) continue
            val now = letters + u.key
            when {
                now == stack -> out += u.to to 0.0

                now == "ו$stack" -> if (withVav) out += u.to to LIGHT_PROCLITIC

                now.length < stack.length + 1 && (stack.startsWith(now) || (withVav && "ו$stack".startsWith(now))) ->
                    chains(u.to, now, stack, allowWeak, withVav, out)
            }
        }
    }

    /** Whether a value of the slot [node] tells which tool was meant: "ברגל" of "איך {mode} ל{place}", and no hour. */
    private fun saysWhichTool(node: TemplateNode): Boolean = node.needed &&
        node.slot?.let { !SlotParsers.isFreeText(it.type) && it.type !in WHEN_TYPES } == true

    /** Whether the template must have a value that [saysWhichTool] and is not among [captures]. */
    private fun lacksValue(captures: List<SlotCapture>): Boolean = template.nodes.any { node ->
        saysWhichTool(node) && node.slotName in template.neededSlots && captures.none { it.name == node.slotName }
    }

    /**
     * Whether the word at [l] is a name that starts with the letter of [node] itself, which is then said once for both:
     * "תנווט לאה גולדברג 5" is "ללאה גולדברג 5". Not a word that is known, nor one that is the letter and a word.
     */
    private fun startsWithLead(node: TemplateNode, l: Int): Boolean = lattice.isBoundary(l) &&
        lattice.unitsFrom[l].all { it.kind != UnitKind.PROCLITIC && !it.known } &&
        lattice.unitsFrom[l].any { it.tokenType == TokenType.WORD && it.key.startsWith(node.stack) }

    /** True when [node] is a proclitic glued to a free-text or entity slot ("ל{contact}"). */
    private fun beforeFreeSlot(node: TemplateNode): Boolean = node.beforeSlot &&
        node.next.any { n -> template.nodes[n].slot?.let { SlotParsers.isFreeText(it.type) } == true }

    private fun wordPenalty(u: LatticeUnit, node: TemplateNode): Double? {
        if (u.key in node.keys) return u.penalty
        if (u.key.length >= MIN_SKELETON && u.skeleton.length >= MIN_SKELETON - 1 && u.skeleton in node.skeletons &&
            node.keys.any {
                HebrewNormalizer.skeleton(it) == u.skeleton && ctx.maySpell(u.key, it) && !ctx.isOtherVerb(u.key, it)
            }
        ) {
            return SKELETON_PENALTY + u.penalty
        }
        if (!u.fuzzyEligible) return null
        var best: Double? = null
        for (k in node.keys) {
            if (ctx.isOtherVerb(u.key, k)) continue
            val p = ctx.fuzzyPenalty(u.key, k) ?: continue
            if (best == null || p < best) best = p
        }
        return best
    }

    /** Skipped units grouped into runs of adjacent input, left to right. */
    private fun skippedSpans(units: List<LatticeUnit>): List<List<String>> {
        if (units.isEmpty()) return emptyList()
        val out = ArrayList<MutableList<String>>()
        var end = -1
        var prefix = ""
        for (u in units.sortedBy { it.from }) {
            if (out.isEmpty() || u.from != end) {
                out += ArrayList<String>()
                prefix = ""
            }
            // A proclitic split off a word is said with it: "ל" and "עשרים" are "לעשרים".
            if (u.kind == UnitKind.PROCLITIC) {
                prefix += u.text
            } else {
                out.last() += prefix + u.text
                prefix = ""
            }
            end = u.to
        }
        return out.filter { it.isNotEmpty() }
    }

    /** Whether this template may skip [u] at its cost: a filler is one only for its own pack, and a name is read whole. */
    private fun mayLeaveOut(u: LatticeUnit): Boolean = when (u.kind) {
        UnitKind.PUNCT -> true
        UnitKind.FILLER -> u.filler!!.ownedBy(scope)
        UnitKind.PROCLITIC, UnitKind.WORD -> onlyName == null
    }

    /** What it costs to skip [u], in any template that may ([mayLeaveOut]); below 0 when none may. */
    private fun skipCost(u: LatticeUnit): Double = when (u.kind) {
        UnitKind.PUNCT -> 0.0

        UnitKind.FILLER -> {
            val f = u.filler!!
            val proclitics = if (f.lastIsProclitic) 1 else 0
            FILLER_COST * (f.keys.size - proclitics) + LIGHT_PROCLITIC * proclitics
        }

        UnitKind.PROCLITIC -> if (u.weak) {
            -1.0
        } else {
            u.key.sumOf {
                if (it in
                    LIGHT_LETTERS
                ) {
                    LIGHT_PROCLITIC
                } else {
                    HEAVY_PROCLITIC
                }
            }
        }

        // A word that carries a value costs more to leave out than one that does not (U12): a reading that skips
        // "לעשרים" or "אתמול" ranks below one that skips a word with no value.
        UnitKind.WORD -> when {
            u.join || ctx.afterEvery(u.from) || ctx.negatesCommand(u) -> -1.0
            ctx.isValueWord(u.text) -> WORD_WEIGHT + VALUE_WORD_EXTRA
            else -> WORD_WEIGHT
        }
    }

    /** [better] of [best] and [rest] extended by one step; skips the allocation when the step clearly loses. */
    private fun offer(
        best: Best?,
        rest: Best,
        uM: Double = 0.0,
        uT: Double = 0.0,
        rM: Double = 0.0,
        rT: Double = 0.0,
        typed: Int = 0,
        freeWords: Int = 0,
        literals: Int = 0,
        capture: CaptureRef? = null,
        skipped: LatticeUnit? = null,
        missedWords: Int = 0,
        contentWords: Int = 0,
        missed: Int = 0,
        lostLead: TemplateNode? = null,
    ): Best? {
        if (best != null && rest.value + MATCH_GAIN * (uM + rM) - TOTAL_COST * (uT + rT) < best.value - EPS) return best
        val step = extend(
            rest,
            uM,
            uT,
            rM,
            rT,
            typed,
            freeWords,
            literals,
            capture,
            skipped,
            missedWords,
            contentWords,
            missed,
            lostLead,
        )
        return better(best, step)
    }

    private fun better(a: Best?, b: Best?): Best? {
        if (a == null) return b
        if (b == null) return a
        val d = b.value - a.value
        if (d > EPS) return b
        if (d < -EPS) return a
        if (b.typed != a.typed) return if (b.typed > a.typed) b else a
        if (b.freeWords != a.freeWords) return if (b.freeWords < a.freeWords) b else a
        if (b.literals != a.literals) return if (b.literals > a.literals) b else a
        return a
    }

    private fun extend(
        rest: Best,
        uM: Double = 0.0,
        uT: Double = 0.0,
        rM: Double = 0.0,
        rT: Double = 0.0,
        typed: Int = 0,
        freeWords: Int = 0,
        literals: Int = 0,
        capture: CaptureRef? = null,
        skipped: LatticeUnit? = null,
        missedWords: Int = 0,
        contentWords: Int = 0,
        missed: Int = 0,
        lostLead: TemplateNode? = null,
    ): Best = Best(
        value = rest.value + MATCH_GAIN * (uM + rM) - TOTAL_COST * (uT + rT),
        uM = rest.uM + uM,
        uT = rest.uT + uT,
        rM = rest.rM + rM,
        rT = rest.rT + rT,
        typed = rest.typed + typed,
        freeWords = rest.freeWords + freeWords,
        literals = rest.literals + literals,
        capture = capture,
        next = rest,
        skipped = skipped,
        missedWords = rest.missedWords + missedWords,
        contentWords = rest.contentWords + contentWords,
        missed = rest.missed + missed,
        lostLead = lostLead,
    )

    internal companion object {
        const val LONG_TEXT = 40

        /** The article, glued to the word after it. */
        const val THE = "ה"

        const val WORD_WEIGHT = 1.0

        /** What the name of a list loses when one of its words was heard as another ([InstalledApps.near]). */
        const val NEAR_NAME = 0.35

        /** What leaving out a word that carries a value costs on top of [WORD_WEIGHT] (U12). */
        const val VALUE_WORD_EXTRA = 0.5
        const val PROCLITIC_WEIGHT = 0.2
        const val TYPED_SLOT_WEIGHT = 0.5
        const val SKIPPED_SLOT = 0.5
        const val CAPTURE_COST = 0.1
        const val SKIPPED_SLOT_PROCLITIC = 0.6

        /**
         * The most that a reading scores when it took for a name words with no letter before them that says so: "האחרון"
         * of "מתי האוטובוס האחרון" for "מתי <transit> ל{destination}". It is asked about, however long the template is.
         */
        const val NAME_WITHOUT_LEAD = 0.84
        const val EDGE_FILLER_COST = 0.2
        const val FILLER_COST = 0.1
        const val LIGHT_PROCLITIC = 0.05
        const val HEAVY_PROCLITIC = 0.3
        const val SKELETON_PENALTY = 0.1
        const val MIN_SKELETON = 4
        const val MATCH_GAIN = 1.0
        const val TOTAL_COST = 0.9
        const val EPS = 1e-9
        const val LIGHT_LETTERS = "והש"

        /** The letter that starts a clause: "שהפגישה עברה". */
        const val CLAUSE = 'ש'

        /** Values that a request to any tool may have: they do not say which one it is for. */
        private val WHEN_TYPES: Set<SlotType> =
            setOf(SlotType.TIME, SlotType.DATE, SlotType.DATETIME, SlotType.WEEKDAYS)

        private val ZERO = Best(0.0, 0.0, 0.0, 0.0, 0.0, 0, 0, 0, null, null)

        /** Nouns named by the Hebrew date that follows them: "צום י״ז בתמוז", "תענית אסתר". */
        private val FAST_NOUNS: Set<String> = setOf("צום", "תענית").mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /**
         * Event nouns in construct state whose next word, when it is a weekday, is the day of the event: "ארוחת
         * שישי", "סעודת שבת", "ישיבת שני". Not "קבלת", "ליל" or "ערב": "קבלת שבת" is on Friday.
         */
        private val CONSTRUCT_NOUNS: Set<String> = setOf(
            "ארוחת", "סעודת", "מסיבת", "ישיבת", "חתונת", "תפילת", "אסיפת", "פגישת", "הרצאת", "מוצאי",
        ).mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** Weekday names said bare, without "ב" or "יום", and the part of the day of a meal. */
        private val ENDS_OF_NAME: Set<String> =
            setOf("ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת", "בוקר", "צהריים", "צהרים", "ערב")
                .mapTo(HashSet()) { HebrewNormalizer.key(it) }
    }
}
