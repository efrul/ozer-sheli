package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.Zmanim
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Times that are said by the sun or by a holy day (docs/nlu/stage1-rules.md §4, "זמני היום"): "בשקיעה", "עשרים דקות לפני
 * השקיעה", "מחר בעלות השחר", "ביום שישי שעה לפני הדלקת נרות", "חצי שעה אחרי צאת השבת", "לפני סוף זמן קריאת שמע לפי הגר״א",
 * "לפני השקיעה של מחר". When each comes is told by [Zmanim].
 *
 * - Without a day it is the next one, and with a day it is of that day: "מחר לפני הדלקת נרות" on a Tuesday says no time.
 * - "לפני השקיעה" without a distance is [LEAD] before it, and "אחרי השקיעה" is when it comes.
 * - A name alone says no time ("תזכיר לי הדלקת נרות" is about it): ב, "עם", "לפני" or "אחרי" has to come before it.
 * - "חצות" alone is 00:00, an hour of the clock. In a request that names a prayer it is that of the zmanim, of the night
 *   or of the day as the prayer is ([midnight]): "קריאת שמע עשרים דקות לפני חצות".
 */
object ZmanTimes {
    /** How long before a zman "לפני השקיעה" is, when it is not said. */
    val LEAD: Duration = Duration.ofMinutes(30)

    /** "קצת לפני השקיעה". */
    internal val A_BIT: Duration = Duration.ofMinutes(10)

    /** The longest wait for a zman, in days: from the Fast of Esther to the 17th of Tammuz. */
    private const val MOST_DAYS = 200L

    /** How many words a time by a zman may have: "ביום שישי הבא עשרים וחמש דקות לפני סוף זמן קריאת שמע לפי המגן אברהם". */
    internal const val MAX_WORDS = 14

    private val before = SlotWords.keys("לפני")
    private val after = SlotWords.keys("אחרי", "לאחר", "אחר")
    private val during = SlotWords.keys("ב", "עם", "בזמן", "בשעת")
    private val aBit = SlotWords.keys("קצת", "מעט")
    private val atOnce = SlotWords.keys("מיד", "ישר", "מייד")
    private val thisDay = SlotWords.keys("הערב", "הלילה", "הבוקר")
    private val nearest = SlotWords.keys("הקרוב", "הקרובה", "הזה", "הזאת", "הזו", "הבא", "הבאה", "השבוע", "היומי")
    private val of = SlotWords.key("של")
    private val by = SlotWords.key("לפי")

    private val time = SlotWords.key("זמן")

    private class Name(val id: String, val words: List<String>)

    /** [name] after "זמן", which says no more than the name: "לפני זמן מנחה גדולה". */
    private fun withTime(name: Name): List<Name> =
        if (time in name.words) emptyList() else listOf(Name(name.id, listOf(time) + name.words))

    private val names: List<Name> = listOf(
        "candle_lighting" to
            "הדלקת נרות|הדלקת נרות שבת|הדלקת נרות של שבת|הדלקת נרות חג|נרות|נרות שבת|מדליקים נרות|כניסת שבת|כניסת חג|" +
            "נכנסת שבת|שבת נכנסת|נכנס חג|חג נכנס",
        "havdalah" to "צאת שבת|יציאת שבת|יוצאת שבת|שבת יוצאת|מוצאי שבת|מוצ״ש|צאת חג|מוצאי חג|יוצא חג|חג יוצא|הבדלה",
        "sunrise" to "זריחה|זריחת חמה|זריחת השמש|נץ|נץ החמה|שמש זורחת|זורחת השמש",
        "sunset" to "שקיעה|שקיעת חמה|שקיעת השמש|שמש שוקעת|שוקעת השמש",
        "tzeit" to "צאת כוכבים|חשכה|חשיכה",
        "tzeit_rt" to
            "צאת כוכבים לרבנו תם|צאת כוכבים לר״ת|צאת שבת לרבנו תם|צאת שבת לר״ת|רבנו תם|רבינו תם",
        "chatzot" to "חצות היום|חצות יום",
        "chatzot_layla" to "חצות הלילה|חצות לילה",
        "alot" to "עלות השחר|עמוד השחר|עלות עמוד השחר|עלות",
        "misheyakir" to "משיכיר|טלית ותפילין|זמן תפילין|ציצית ותפילין",
        "sof_shma" to "סוף זמן קריאת שמע|סוף זמן ק״ש|סוף זמן שמע|סוף קריאת שמע|סוף שמע|זמן קריאת שמע",
        "sof_tefila" to "סוף זמן תפילה|סוף זמן תפלה|סוף זמן שחרית|סוף זמן תפילת שחרית|סוף תפילה",
        // "מלכה" is how speech recognition writes "מנחה".
        "mincha_gedola" to "מנחה גדולה|מלכה גדולה",
        "mincha_ketana" to "מנחה קטנה|מלכה קטנה",
        "plag" to "פלג המנחה",
        "fast_start" to "תחילת צום|תחילת תענית|כניסת צום|צום מתחיל|מתחיל צום|נכנס צום|צום נכנס",
        "fast_end" to "סוף צום|סוף תענית|צאת צום|צאת תענית|יציאת צום|צום נגמר|נגמר צום|יוצא צום|צום יוצא",
    ).flatMap { (id, said) -> said.split('|').map { Name(id, SlotWords.words(it).map { word -> bare(word) }) } }
        .flatMap { name -> listOf(name) + withTime(name) }
        .sortedByDescending { it.words.size }

    /** A holy day by itself starts after "שעה לפני", and ends before "אחרי": "שעה לפני שבת", "אחרי החג". */
    private val starting = mapOf("שבת" to "candle_lighting", "חג" to "candle_lighting", "צום" to "fast_start")
        .mapKeys { SlotWords.key(it.key) }
    private val ending = mapOf("שבת" to "havdalah", "חג" to "havdalah", "צום" to "fast_end")
        .mapKeys { SlotWords.key(it.key) }

    private val opinions: Map<List<String>, String> = mapOf(
        "המג״א" to MGA, "מגן אברהם" to MGA, "הגר״א" to GRA, "הגאון" to GRA, "הגאון מווילנא" to GRA,
        "הגאון מוילנא" to GRA,
        "רבנו תם" to RT, "רבינו תם" to RT, "ר״ת" to RT,
    ).mapKeys { SlotWords.words(it.key).map { word -> bare(word) } }

    private val chatzot = SlotWords.keys("חצות")
    private val wholeName = SlotWords.keys("היום", "הלילה", "יום", "לילה")
    private val tikkun = SlotWords.key("תיקון")
    private val tzeit = SlotWords.key("צאת")

    /** Prayers, and what else is done by the "חצות" of the night and by that of the day. */
    private val ofNight = SlotWords.keys("שמע", "ק״ש", "ערבית", "מעריב", "אפיקומן") + tikkun
    private val ofDay = SlotWords.keys("שחרית", "מוסף", "מנחה", "תפילין", "לולב", "שופר", "קידוש")

    /**
     * Which "חצות" a request of [words] is about, "הלילה" or "היום", when it says one beside a prayer that is of the night
     * or of the day. Null when it says none, or when it is an hour of the clock, 00:00.
     */
    internal fun midnight(words: List<String>): String? {
        if (!saysMidnight(words)) return null
        fun says(names: Set<String>) = words.any { SlotWords.matches(it, names, "להוב") }
        val night = says(ofNight)
        return if (night == says(ofDay)) {
            null
        } else if (night) {
            "הלילה"
        } else {
            "היום"
        }
    }

    /** Whether [words] have a "חצות" that is a time, alone or as "חצות הלילה": that of "תיקון חצות" is what is said then. */
    internal fun saysMidnight(words: List<String>): Boolean = words.map(SlotWords::key).let { keys ->
        keys.indices.any { isChatzot(keys, it) }
    }

    private fun isChatzot(keys: List<String>, at: Int): Boolean =
        SlotWords.matches(keys[at], chatzot, "בשכ") && keys.getOrNull(at - 1) != tikkun

    private fun isAlone(keys: List<String>, at: Int): Boolean =
        isChatzot(keys, at) && keys.getOrNull(at + 1) !in wholeName

    /** [words] with the whole name of a "חצות" that is alone in them: "לפני חצות" with "הלילה" is "לפני חצות הלילה". */
    internal fun named(words: List<String>, which: String): List<String> {
        val keys = words.map(SlotWords::key)
        return words.flatMapIndexed { i, word -> if (isAlone(keys, i)) listOf(word, which) else listOf(word) }
    }

    /** Whether [text] names a zman, or a holy day that one is said by: only then is anybody asked when they come. */
    fun areIn(text: String): Boolean = areIn(SlotWords.words(text))

    internal fun areIn(words: List<String>): Boolean {
        val keys = words.map(SlotWords::key)
        return keys.indices.any { nameAt(keys, it) != null || holyDayAt(keys, it) != null }
    }

    /**
     * [text] with a mark between zmanim that are asked for one after the other, and with a "צאת" among them in full: "מתי שקיעה
     * צאת וחצות" is "מתי שקיעה, צאת הכוכבים וחצות". Any other text stays as it is.
     */
    fun listed(text: String): String {
        val normalized = HebrewNormalizer.normalize(text)
        val words = Tokenizer.tokenize(normalized).filter { it.type != TokenType.PUNCT }
        val keys = words.map { SlotWords.key(it.text) }
        val names = keys.indices.firstNotNullOfOrNull { namesFrom(keys, it).ifEmpty { null } }.orEmpty()
        // "צאת הכוכבים רבנו תם" is one.
        if (names.size < 2 || names.any { nameAt(keys, it.first)?.id == "tzeit_rt" }) return text
        val glued = names.drop(1).filter { name ->
            !keys[name.first].startsWith(AND) &&
                normalized.text.substring(words[name.first - 1].end, words[name.first].start).isBlank()
        }
        if (glued.isEmpty() && names.none { isShort(keys, it.first) }) return text
        val listed = StringBuilder(normalized.originalSpan(0, words[names[0].first].start))
        for (name in names) {
            listed.append(if (name in glued) ", " else " ")
            listed.append(
                when {
                    !isShort(keys, name.first) ->
                        normalized.originalSpan(words[name.first].start, words[name.last].end)

                    keys[name.first].startsWith(AND) -> AND + STARS_OUT

                    else -> STARS_OUT
                },
            )
            val next = words.getOrNull(name.last + 1)?.start ?: normalized.text.length
            listed.append(normalized.originalSpan(words[name.last].end, next))
        }
        val end = words.getOrNull(names.last().last + 1)?.start ?: normalized.text.length
        return "$listed ${normalized.originalSpan(end, normalized.text.length)}".trim()
    }

    /** The names of zmanim that come one after the other in [keys], from the word [first] on. */
    private fun namesFrom(keys: List<String>, first: Int): List<IntRange> =
        generateSequence(endOf(keys, first)?.let { first until it }) { last ->
            val next = last.last + 1
            if (next < keys.size) endOf(keys, next)?.let { next until it } else null
        }.toList()

    /** The word after the name of a zman that starts at [at], with nothing before it but an "ו". */
    private fun endOf(keys: List<String>, at: Int): Int? {
        if (isShort(keys, at) || isAlone(keys, at)) return at + 1
        return nameAt(keys, at)?.takeIf { it.glued == null || it.glued == AND }?.to
    }

    /** Whether the word at [at] is "צאת", with no word of what goes out. */
    private fun isShort(keys: List<String>, at: Int): Boolean =
        bare(keys[at].removePrefix(AND)) == tzeit && nameAt(keys, at) == null

    /**
     * The words of [keys] that go on from the first word of a zman: "שבת" of "כשנכנסת שבת" is no Saturday. Also "חצות" of
     * "תיקון חצות", which is no hour.
     */
    internal fun insideNames(keys: List<String>): Set<Int> = keys.indices.flatMapTo(HashSet()) { i ->
        val to = if (keys[i] == tikkun && keys.getOrNull(i + 1) in chatzot) i + 2 else nameAt(keys, i)?.to
        i + 1 until (to ?: i + 1)
    }

    /**
     * Where [words] say a time by a zman, without its day: "עשרים דקות לפני השקיעה" of "כל יום עשרים דקות לפני השקיעה
     * להתפלל". The whole of it says when, and a request is not cut inside it.
     */
    internal fun phrases(words: List<String>): List<IntRange> {
        val keys = words.map(SlotWords::key)
        return keys.indices.mapNotNull { nameAt(keys, it) }.map { name ->
            val side = keys.getOrNull(name.from - 1)
            val start = when {
                side in during && name.glued == null -> name.from - 1

                side in before || side in after -> {
                    val end = name.from - 1
                    val lengths = maxOf(0, end - MAX_DISTANCE_WORDS) until end
                    lengths.firstOrNull { saysDistance(words.subList(it, end)) } ?: end
                }

                else -> name.from
            }
            start until name.to
        }
    }

    private fun saysDistance(words: List<String>): Boolean = HebrewDurations.parseWords(words) != null ||
        words.singleOrNull()?.let(SlotWords::key).let { it in aBit || it in atOnce }

    /** [text], which says when in the request [around] it, with the whole name of its "חצות" when a prayer there tells it. */
    fun named(text: String, around: String): String {
        val which = midnight(SlotWords.words(around)) ?: return text
        return named(SlotWords.words(text), which).joinToString(" ")
    }

    /** The time that all of [text] says at [now], or null when it says none, or one that does not come. */
    fun parse(text: String, now: LocalDateTime, zmanim: Zmanim): LocalDateTime? =
        parseWords(SlotWords.words(text), now, zmanim)

    internal fun parseWords(words: List<String>, now: LocalDateTime, zmanim: Zmanim): LocalDateTime? =
        said(words, now.toLocalDate())?.let { comes(it, now, zmanim) }

    /** Whether [words] say a time by a zman and also its day: "מחר בשקיעה", "לפני השקיעה של מחר". */
    internal fun saysDay(words: List<String>, now: LocalDateTime): Boolean = said(words, now.toLocalDate())?.day != null

    /** The zman [id] by [opinion], moved by [offset], of [day] or the next one. */
    private class Said(val id: String, val offset: Duration, val day: LocalDate?, val opinion: String?)

    private fun comes(said: Said, now: LocalDateTime, zmanim: Zmanim): LocalDateTime? {
        fun on(date: LocalDate) = zmanim.at(said.id, date, said.opinion)?.plus(said.offset)
        if (said.day != null) return on(said.day)
        // The one of yesterday may be still ahead: the midnight of a summer night is after 00:00.
        return generateSequence(now.toLocalDate().minusDays(1)) { it.plusDays(1) }.take(MOST_DAYS.toInt())
            .firstNotNullOfOrNull { date -> on(date)?.takeIf { it.isAfter(now) } }
    }

    private fun said(words: List<String>, today: LocalDate): Said? {
        val keys = words.map(SlotWords::key)
        for (start in keys.indices) {
            val found = nameAt(keys, start) ?: holyDayAt(keys, start) ?: continue
            return around(words, keys, found, today)
        }
        return null
    }

    /** A name in the words from [from] to [to], with what is glued to its first word: ב, or the ש or כש of a clause. */
    private class Found(val id: String, val from: Int, val to: Int, val glued: String?)

    private fun nameAt(keys: List<String>, start: Int): Found? {
        for (name in names) {
            val end = start + name.words.size
            if (end > keys.size || (1 until name.words.size).any { bare(keys[start + it]) != name.words[it] }) continue
            val first = keys[start]
            if (bare(first) == name.words[0]) return Found(name.id, start, end, null)
            val glued = GLUED.firstOrNull { first.startsWith(it) && bare(first.substring(it.length)) == name.words[0] }
            if (glued != null) return Found(name.id, start, end, glued)
        }
        if (!isAlone(keys, start)) return null
        val id = if ((midnight(keys) ?: return null) == "הלילה") "chatzot_layla" else "chatzot"
        return Found(id, start, start + 1, GLUED.firstOrNull { keys[start].removePrefix(it) in chatzot })
    }

    /** "שעה לפני | שבת", "אחרי | החג": not "לפני שבת" alone, which is often what to do ("לקנות חלות לפני שבת"). */
    private fun holyDayAt(keys: List<String>, start: Int): Found? {
        val word = bare(keys[start])
        val side = keys.getOrNull(start - 1) ?: return null
        val id = when {
            side in after -> ending[word]
            side in before && start > 1 -> starting[word]
            else -> null
        } ?: return null
        return Found(id, start, start + 1, null)
    }

    private fun around(words: List<String>, keys: List<String>, name: Found, today: LocalDate): Said? {
        val side = keys.getOrNull(name.from - 1)
        val offset: Duration
        val ahead: List<String>
        when {
            name.glued == AT -> {
                offset = Duration.ZERO
                ahead = words.subList(0, name.from)
            }

            side in during && name.glued == null -> {
                offset = Duration.ZERO
                ahead = words.subList(0, name.from - 1)
            }

            (side in before || side in after) && (name.glued == null || name.glued == CLAUSE) -> {
                val distance = distance(words.subList(0, name.from - 1), side in before, today) ?: return null
                offset = if (side in before) distance.length.negated() else distance.length
                ahead = words.subList(0, distance.from)
            }

            else -> return null
        }
        val rest = afterName(words.subList(name.to, words.size), today) ?: return null
        val day = if (ahead.isEmpty()) null else dayOf(ahead, today) ?: return null
        if (day != null && rest.day != null) return null
        val id = if (rest.opinion == RT) "tzeit_rt".takeIf { name.id == "tzeit" || name.id == "havdalah" } else name.id
        return Said(id ?: return null, offset, day ?: rest.day, rest.opinion.takeIf { it != RT })
    }

    /** How long before or after the zman, said in the words from [from] on. */
    private class Distance(val length: Duration, val from: Int)

    /** The distance at the end of [words]: "עשרים דקות" of "מחר עשרים דקות". What is before it has to be a day. */
    private fun distance(words: List<String>, isBefore: Boolean, today: LocalDate): Distance? {
        for (from in words.indices) {
            if (from > 0 && dayOf(words.subList(0, from), today) == null) continue
            val said = words.subList(from, words.size)
            HebrewDurations.parseWords(said)?.let { return Distance(Duration.ofSeconds(it), from) }
            val word = said.singleOrNull()?.let(SlotWords::key) ?: continue
            if (word in aBit) return Distance(A_BIT, from)
            if (word in atOnce && !isBefore) return Distance(Duration.ZERO, from)
        }
        return Distance(if (isBefore) LEAD else Duration.ZERO, words.size)
    }

    /** What may follow the name: "לפי הגר״א", "של מחר", "ביום שישי", "הקרובה". */
    private class Rest(val opinion: String?, val day: LocalDate?)

    private fun afterName(words: List<String>, today: LocalDate): Rest? {
        var opinion: String? = null
        var at = 0
        while (at < words.size) {
            val key = SlotWords.key(words[at])
            val rest = words.subList(at, words.size)
            val said = if (key == by && opinion == null) opinionAt(rest.drop(1)) else null
            when {
                said != null -> {
                    opinion = said.value
                    at += 1 + said.key.size
                }

                key in nearest -> at++

                else -> {
                    val day = dayOf(if (key == of) rest.drop(1) else rest, today) ?: return null
                    return Rest(opinion, day)
                }
            }
        }
        return Rest(opinion, null)
    }

    private fun opinionAt(words: List<String>): Map.Entry<List<String>, String>? {
        val keys = words.map(::bare)
        return opinions.entries.filter { it.key.size <= keys.size && keys.subList(0, it.key.size) == it.key }
            .maxByOrNull { it.key.size }
    }

    private fun dayOf(words: List<String>, today: LocalDate): LocalDate? {
        val key = words.singleOrNull()?.let(SlotWords::key)
        if (key in thisDay) return today
        HebrewDates.parseWords(words, today)?.let { return it.date }
        // "עוד יומיים", where "עוד" alone is no date.
        val noon = today.atTime(LocalTime.NOON)
        return HebrewDateTimes.saidWords(words, noon, TimePreference.FUTURE)?.takeIf { it.dayOnly }?.at?.toLocalDate()
    }

    /** The key of [word] without its ה: "השקיעה" and "שקיעה", "צאת השבת" and "צאת שבת" are said alike. */
    private fun bare(word: String): String {
        val key = SlotWords.key(word)
        return if (key.length > 2 && key[0] == 'ה') key.substring(1) else key
    }

    /** The most words that say how long before or after a zman: "שעה ועשרים וחמש דקות", "שלושת רבעי שעה". */
    private const val MAX_DISTANCE_WORDS = 5

    private const val AT = "ב"
    private const val CLAUSE = "ש"
    private const val AND = "ו"
    private const val STARS_OUT = "צאת הכוכבים"
    private val GLUED = listOf(AT, CLAUSE, "כש", AND, "וב")
    private const val MGA = "mga"
    private const val GRA = "gra"

    /** Rabbeinu Tam is said as an opinion, and is a zman of its own. */
    private const val RT = "rt"
}
