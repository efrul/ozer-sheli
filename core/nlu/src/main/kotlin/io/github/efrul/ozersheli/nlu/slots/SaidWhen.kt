package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.SaidCalendar
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.Zmanim
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * What a line that names an event also says of when it is: "פגישה עם דני מחר בשתיים" is "פגישה עם דני", tomorrow at 14:00
 * (docs/nlu/stage1-rules.md §4, "מתי, בשורה חופשית"). It is for a field that is typed or dictated in free words; a
 * request to the assistant is read by the sentences of its tool. It takes no more than it is sure of: "לקנות 3 ספרים"
 * and "פגישה בקומה 5" say nothing of when.
 *
 * @property title the line without the words that say when, or the whole line when there are no others
 * @property date the day, or null when only an hour was said
 * @property calendar the calendar that a day of a month was said by ("י״ז בתמוז", "15 בינואר")
 * @property time the hour it starts at
 * @property end the hour it ends at ("מחמש עד שבע", "בחמש למשך שעתיים"), only with a [time]
 * @property wholeDay "כל היום" was said, and no hour
 * @property repeat "כל יום", "כל יום שלישי", "כל שנה", "פעם בחודש"
 * @property words where in the line the words that left the title stand, in their order
 */
data class SaidWhen(
    val title: String,
    val date: LocalDate? = null,
    val calendar: SaidCalendar? = null,
    val time: LocalTime? = null,
    val end: LocalTime? = null,
    val wholeDay: Boolean = false,
    val repeat: Repeat? = null,
    val words: List<IntRange> = emptyList(),
) {
    /**
     * [MONTH_END] is "ביום האחרון של כל חודש", [HEBREW_MONTHLY] a day of every Hebrew month ("כל ראש חודש"), and
     * [HEBREW_MONTH_END] the last day of it.
     */
    enum class Repeat { DAILY, WEEKLY, MONTHLY, MONTH_END, HEBREW_MONTHLY, HEBREW_MONTH_END, YEARLY }

    companion object {
        /**
         * Reads [line] at [now]. An hour that may be of the morning or of the evening is placed by [prefer]: as people
         * are awake for an event, and with [TimePreference.FUTURE] the next one, for a reminder. With [command], the
         * line may start with a command of its own ("תוסיפי ליומן"), which is no part of the title. With [zmanim] the
         * hour may be said by one ("להתפלל מחר עשרים דקות לפני השקיעה"), but not in a line that says a repeat.
         */
        fun of(
            line: String,
            now: LocalDateTime,
            prefer: TimePreference = TimePreference.DAYTIME,
            command: Boolean = true,
            zmanim: Zmanim? = null,
        ): SaidWhen = WhenReader(line, now, prefer, zmanim).read(command)

        /** The part of the day of the meal that [title] starts with: "בערב" of "ארוחת ערב אצל סבתא". */
        internal fun partOfMeal(title: String): String? {
            val words = SlotWords.words(title).map(SlotWords::key)
            return if (words.firstOrNull() == MEAL) MEALS[words.getOrNull(1)] else null
        }
    }
}

/** "ארוחת ערב בשבע": the meal says which seven. */
private val MEAL = SlotWords.key("ארוחת")
private val MEALS = mapOf("בוקר" to "בבוקר", "צהריים" to "בצהריים", "ערב" to "בערב", "שישי" to "בערב")
    .mapKeys { SlotWords.key(it.key) }

/** One reading of a line, word by word ([SaidWhen.of]). Each step takes the words it reads from those after it. */
private class WhenReader(
    private val line: String,
    private val now: LocalDateTime,
    private val prefer: TimePreference,
    private val zmanim: Zmanim?,
) {
    private val spans: List<IntRange> = WORD.findAll(line).map { it.range }.toList()

    /** The words as they are parsed: a day and a month with a dot are a date and not an hour ("5.1" → "5/1"). */
    private val words: List<String> = spans.mapIndexed { i, span ->
        val before = spans.getOrNull(i - 1)?.let { SlotWords.key(line.substring(it)) }
        val word = line.substring(span)
        if (before in HOUR_WORDS) word else DAY_AND_MONTH.replace(word, "$1/$2")
    }
    private val keys: List<String> = words.map { SlotWords.key(it.trim(*EDGES)) }

    /** Words that were read, and those of them that leave the title. */
    private val used = BooleanArray(words.size)
    private val taken = BooleanArray(words.size)

    private var repeat: SaidWhen.Repeat? = null
    private var wholeDay = false

    /** The words of the day, of the hour and of the part of the day, which may stand apart. */
    private var day: String? = null
    private var clock: String? = null
    private var part: String? = null

    /** The day has its own hour: "בעוד שעתיים", "בעוד שבוע בשמונה", "לפני השקיעה של מחר". */
    private var dayHasHour = false

    /** The hour is said by a zman, apart from its day: "עשרים דקות לפני השקיעה" of "מחר להתפלל עשרים דקות לפני השקיעה". */
    private var zman: String? = null

    /** What the "חצות" of a line that names a prayer goes on with ([ZmanTimes.midnight]). */
    private val midnight: String? by lazy { ZmanTimes.midnight(words) }
    private var hours: Pair<ClockTime, ClockTime>? = null
    private var length: Duration? = null

    fun read(withCommand: Boolean): SaidWhen {
        if (withCommand) command()
        repeats()
        wholeDay()
        zman()
        hours()
        fromNow()
        day()
        clock()
        partOfDay()
        length()
        val at = moment()
        val range = hours?.let { resolved(it.first, it.second) }
        val hasHour = clock != null || part != null || dayHasHour || zman != null
        val time = range?.first ?: at?.at?.toLocalTime()?.takeIf { hasHour }
        return SaidWhen(
            title = title(),
            date = at?.at?.toLocalDate()?.takeIf { day != null || saysToday(part) },
            calendar = at?.calendar,
            time = time,
            end = range?.second ?: length?.let { time?.plus(it) },
            wholeDay = wholeDay && time == null,
            repeat = repeat,
            words = spans.filterIndexed { i, _ -> taken[i] },
        )
    }

    /** What is left of the line; all of it when nothing is ("מחר בשמונה"). */
    private fun title(): String {
        val left = words.indices.filterNot { taken[it] }.joinToString(" ") { line.substring(spans[it]) }
        return left.trim(*EDGES).ifEmpty { line.trim() }
    }

    /** "מחר", "בתשע" and "הערב" as one date and time. */
    private fun moment(): SaidDateTime? {
        zman?.let { return said(listOfNotNull(day, it), prefer) }
        val hour = clock?.let { withPart(it) }
        val parts = listOfNotNull(day, hour ?: part.takeIf { hours == null || saysToday(it) })
        if (parts.isEmpty()) return null
        val placed = if (day == null && saysToday(part)) TimePreference.FUTURE else prefer
        return said(parts, placed)
    }

    private fun said(parts: List<String>, prefer: TimePreference): SaidDateTime? =
        HebrewDateTimes.parseSaid(parts.joinToString(" "), now, prefer, zmanim, prayer = midnight != null)

    /** "בתשע" of "הערב מסיבה בתשע" and of "ארוחת ערב בתשע" is in the evening. */
    private fun withPart(hour: String): String {
        if (HebrewTimes.parseClock(hour)?.ambiguous != true) return hour
        val name = keys.indices.firstNotNullOfOrNull { i -> MEALS[keys[i]].takeIf { keys.getOrNull(i - 1) == MEAL } }
        val around = part ?: name ?: return hour
        return "$hour $around".takeIf { HebrewTimes.parseClock(it) != null } ?: hour
    }

    private fun saysToday(part: String?): Boolean = part != null && part.startsWith("ה")

    /** "תוסיפי ליומן פגישה עם דני": what is said to the microphone of the field, as to the assistant. */
    private fun command() {
        val first = keys.firstOrNull()
        if (first !in ADD && first !in TO_ADD) return
        var next = 1
        while (keys.getOrNull(next) in FOR_US) next++
        val named = keys.getOrNull(next) in CALENDAR
        if (named) next++
        while (named && keys.getOrNull(next) in OURS) next++
        // "לקבוע תור לרופא" is a thing to do, and "לקבוע ביומן תור לרופא" a command.
        if (next < words.size && (named || first in ADD)) take(0, next)
    }

    /** "כל שנה", "פעם בחודש", "כל יום שלישי": the weekday is also the day of the first one. */
    private fun repeats() {
        if (monthEdge()) return
        for (i in 0 until words.size - 1) {
            val often = if (keys[i] == ONCE) ONCE_IN[keys[i + 1]] else null
            if (often != null) {
                repeat = often
                return take(i, i + 2)
            }
            if (keys[i] !in EVERY) continue
            val days = if (keys[i + 1] == DAY) i + 3 else i + 2
            val weekday = days <= words.size && keys[days - 1] in WEEKDAYS && dateOf(i + 1, days) != null
            // "כל ראשון ורביעי" are two events, and stays for the user to see.
            if (weekday && keys.getOrNull(days)?.removePrefix("ו") in WEEKDAYS) return used.fill(true, i, days + 1)
            when {
                weekday -> {
                    repeat = SaidWhen.Repeat.WEEKLY
                    day = text(i + 1, days)
                    return take(i, days)
                }

                keys[i + 1] in EACH && keys.getOrNull(i + 2) !in OF_NAMED_DAYS -> {
                    repeat = EACH[keys[i + 1]]
                    return take(i, i + 2)
                }
            }
        }
    }

    /** "ביום האחרון של כל חודש", "בסוף כל חודש עברי", "כל ראש חודש": the repeat, and the day of the first one. */
    private fun monthEdge(): Boolean {
        for (i in keys.indices) {
            val (words, edge) = MonthEdge.at(keys, i) ?: continue
            repeat = edge.repeat
            day = edge.first
            take(i, i + words)
            return true
        }
        return false
    }

    private fun wholeDay() {
        for (i in 0 until words.size - 1) {
            if (used[i] || keys[i] !in EVERY || keys[i + 1] != TODAY) continue
            wholeDay = true
            return take(i, i + 2)
        }
    }

    /**
     * "עשרים דקות לפני השקיעה", "מחר בצאת הכוכבים": the hour by the sun, with its day or without. What repeats has one
     * hour for all its days, and the sun's moves, so of "כל יום לפני השקיעה" the zman stays in the title.
     */
    private fun zman() {
        val zmanim = zmanim?.takeIf { repeat == null && ZmanTimes.areIn(words) } ?: return
        for (size in minOf(ZmanTimes.MAX_WORDS, words.size) downTo 1) {
            for (from in 0..words.size - size) {
                val alone = words.subList(from, from + size)
                val said = midnight?.let { ZmanTimes.named(alone, it) } ?: alone
                if ((from until from + size).any { used[it] } ||
                    ZmanTimes.parseWords(said, now, zmanim) == null
                ) {
                    continue
                }
                val text = said.joinToString(" ").trim(*EDGES)
                if (ZmanTimes.saysDay(said, now)) {
                    dayHasHour = true
                    day = text
                } else {
                    zman = text
                }
                return take(from, from + size)
            }
        }
    }

    /** "מחמש עד שבע", "בין 9:00 ל-10:30", "20:00-21:30". */
    private fun hours() {
        if (zman != null || dayHasHour) return
        for (i in words.indices) {
            if (used[i]) continue
            HOURS.matchEntire(words[i].trim(*EDGES))?.let { m ->
                hours = clockOf(m.groupValues[1])?.let { from -> clockOf(m.groupValues[2])?.let { from to it } }
                if (hours != null) return take(i, i + 1)
            }
            val between = keys[i] == BETWEEN
            val first = if (between) i + 1 else i
            for (middle in first + 1..minOf(first + MOST_WORDS, words.size - 1)) {
                val until = keys[middle] in UNTIL
                // "משמונה לתשע" needs its "מ": "שמונה לתשע" alone is eight minutes to nine.
                val from = startOf(text(first, middle), between, until) ?: continue
                if (!until && !words[middle].startsWith("ל")) continue
                val start = if (until) middle + 1 else middle
                for (to in minOf(start + MOST_WORDS, words.size) downTo start + 1) {
                    val end = clockOf(text(start, to)) ?: continue
                    if (isCount(to) || (i until to).any { used[it] }) continue
                    hours = from to end
                    return take(i, to)
                }
            }
        }
    }

    /** The hour that a range starts at: "מחמש", "מ-20:00", "משעה שמונה", and with "עד" after it also "בחמש", "17:00". */
    private fun startOf(text: String, between: Boolean, until: Boolean): ClockTime? {
        if (text.startsWith("מ")) clockOf(text.drop(1).trimStart('-', '־', ' '))?.let { return it }
        val fits = between || (until && (text.startsWith("ב") || ':' in text))
        return if (fits) clockOf(text) else null
    }

    private fun resolved(from: ClockTime, until: ClockTime): Pair<LocalTime, LocalTime> {
        // "הערב משמונה עד עשר": the evening is of both.
        val around = part?.let { HebrewTimes.periodAt(SlotWords.words(it), 0)?.first }
        val start = if (from.ambiguous) from.copy(period = around) else from
        val end = if (until.ambiguous) until.copy(period = around ?: from.period) else until
        val last = HebrewTimes.resolve(end, prefer, now)
        val usual = HebrewTimes.resolve(start, prefer, now)
        // "משמונה עד עשר בערב" too.
        val first = when {
            start.ambiguous && !end.ambiguous ->
                HebrewTimes.candidates(start).filter { it < last }.maxOrNull() ?: usual

            else -> usual
        }
        // "מחמש עד שבע": seven comes after five.
        return first to if (until.ambiguous && last <= first) last.plusHours(HALF_DAY) else last
    }

    /** "בעוד שעתיים", "בעוד שבוע בשמונה". */
    private fun fromNow() {
        if (day != null || hours != null || zman != null) return
        longest({ keys[it] in FROM_NOW }) { from, to ->
            val at = HebrewDateTimes.parseSaid(text(from, to), now, prefer)
            if (at != null) {
                dayHasHour = !at.dayOnly
                day = text(from, to)
                take(from, to)
            }
        }
    }

    private fun day() {
        if (day != null) return
        longest({ true }) { from, to ->
            if (dateOf(from, to) != null && saysDay(from, to)) {
                // "ליל שבת" is on Friday.
                day = if (keys.getOrNull(from - 1) in EVE && keys[from] == SABBATH) FRIDAY else text(from, to)
                // "ארוחת שישי", "צום י״ז בתמוז": the day is also the end of the name, which needs it.
                if (namesEvent(from, to)) used.fill(true, from, to) else take(from, to)
            }
        }
    }

    /**
     * Whether words that read as a day say one here. "שלישי" alone is also the third, so it is a Tuesday only beside an
     * hour or after "ארוחת"; "לשבת" and "של שבת" are what something is for.
     */
    private fun saysDay(from: Int, to: Int): Boolean {
        val first = keys[from]
        val before = keys.getOrNull(from - 1)
        return when {
            // "ערב שבת אצל סבתא" is a name, whose "שבת" says the day.
            first == EVENING -> false

            first in FOR_DAY -> true

            words[from].startsWith("ל") || first in OF || before in OF || isCount(to) -> false

            // "לסיים לפני יום חמישי": by then, and not on it.
            before in HebrewTimes.BEFORE || before in HebrewTimes.AFTER -> false

            first == TODAY && keys.getOrNull(to) in FIRST_DAY -> false

            to - from > 1 || first.removePrefix("ו") !in WEEKDAYS || first == SABBATH -> true

            else -> before in CONSTRUCT || isHour(to) || isHour(from - 1)
        }
    }

    private fun namesEvent(from: Int, to: Int): Boolean {
        val before = keys.getOrNull(from - 1)
        return when {
            to - from == 1 && keys[from] in WEEKDAYS ->
                before in CONSTRUCT || before in EVE || (keys[from] == SABBATH && !isHour(to) && !isHour(from - 1))

            HebrewCalendarDates.isHebrewDate(text(from, to)) ->
                before in FASTS || SlotWords.key(text(from, to)) in HOLIDAYS

            else -> false
        }
    }

    private fun isHour(i: Int): Boolean = i in words.indices && startsHour(i) && clockOf(text(i, i + 1)) != null

    /** "בשמונה", "ב-17:30", "17:30". Not "בשלושה": hours are said in the feminine. */
    private fun startsHour(i: Int): Boolean =
        ':' in words[i] || (words[i].startsWith("ב") && keys[i].drop(1) !in MASCULINE)

    private fun clock() {
        if (dayHasHour || hours != null || zman != null) return
        // "מחר 8": a number that ends the line, right after the day. Elsewhere it counts something.
        val last = words.lastIndex
        val bare = last > 0 && taken[last - 1] && day != null && words[last].all { it.isDigit() }
        longest({ startsHour(it) || (bare && it == last) }) { from, to ->
            if (clockOf(text(from, to)) != null && !isCount(to)) {
                clock = text(from, to)
                take(from, to)
            }
        }
    }

    /** "הערב", "בצהריים": by itself, or apart from the hour ("הערב מסיבה בתשע"). "ערב" alone is of a name. */
    private fun partOfDay() {
        if (dayHasHour || zman != null) return
        // "בערב חג" is a day, and which one is not known here.
        longest({ keys[it] !in NAMED_PARTS && !HolyDayEve.isAt(keys, it) }) { from, to ->
            val said = SlotWords.words(text(from, to))
            if (HebrewTimes.periodAt(said, 0)?.second == said.size) {
                part = text(from, to)
                take(from, to)
            }
        }
    }

    /** "למשך שעתיים", "לשעה וחצי": how long it takes, when it is said when it starts. */
    private fun length() {
        if (hours != null || (clock == null && part == null && zman == null && !dayHasHour)) return
        longest({ keys[it] in FOR_LONG || keys[it] in FOR_HOURS }) { from, to ->
            val text = if (keys[from] in FOR_LONG) text(from + 1, to) else text(from, to).drop(1)
            val seconds = HebrewDurations.parse(text)
            if (seconds != null && seconds in 1 until DAY_SECONDS) {
                length = Duration.ofSeconds(seconds)
                take(from, to)
            }
        }
    }

    /** "בשמונה חנויות", "ב-20 שקל": a number before what it counts is not an hour. */
    private fun isCount(next: Int): Boolean {
        val word = keys.getOrNull(next)?.takeIf { !used[next] } ?: return false
        val number = words[next - 1].last().isDigit() || HebrewNumbers.parse(words[next - 1].drop(1)) != null
        // "בשמונה לקנות חלב" and "בשמונה הבנות באות" are hours.
        val many = PLURAL.any { word.endsWith(it) } && word[0] !in "הל" && word.length > SHORTEST_PLURAL
        return number && (word in UNITS || many)
    }

    /** Gives [read] the runs of unread words that [starts] a reading, the longest first, until it uses one. */
    private inline fun longest(starts: (Int) -> Boolean, read: (Int, Int) -> Unit) {
        for (size in minOf(MOST_WORDS, words.size) downTo 1) {
            for (from in 0..words.size - size) {
                if ((from until from + size).any { used[it] } || !starts(from)) continue
                read(from, from + size)
                if (used[from]) return
            }
        }
    }

    private fun take(from: Int, to: Int) {
        used.fill(true, from, to)
        taken.fill(true, from, to)
    }

    private fun text(from: Int, to: Int): String = words.subList(from, to).joinToString(" ").trim(*EDGES)

    private fun dateOf(from: Int, to: Int): LocalDate? = HebrewDates.parse(text(from, to), now.toLocalDate())

    private fun clockOf(text: String): ClockTime? = HebrewTimes.parseClock(text)

    private companion object {
        /** The longest day or hour looked for, in words: "ביום שלישי ה-15 בינואר 2027", "בשמונה ועשרים דקות בערב". */
        const val MOST_WORDS = 6
        const val HALF_DAY = 12L
        const val DAY_SECONDS = 86_400L

        /** "ים" and "ות" end a plural of at least two more letters; "יום" and "מים" are not one. */
        const val SHORTEST_PLURAL = 3
        const val FRIDAY = "שישי"
        val WORD = Regex("\\S+")
        val EDGES = charArrayOf(' ', ',', '.', ';', '-', '–', '—')
        val DAY_AND_MONTH = Regex("(?<![\\d.])([0-3]?\\d)\\.(0?[1-9]|1[0-2])(?![\\d.])")
        val HOURS = Regex("[מב]?-?(\\d{1,2}:\\d{2})[-–—](\\d{1,2}:\\d{2})")

        val HOUR_WORDS = SlotWords.keys("בשעה", "שעה", "משעה")
        val ADD = SlotWords.keys(
            "תוסיף", "תוסיפי", "תוסיפו", "הוסף", "הוסיפי", "הוסיפו", "תקבע", "תקבעי", "תקבעו", "קבע", "קבעי", "קבעו",
            "תרשום", "תרשמי", "תרשמו", "רשום", "תכניס", "תכניסי", "תכניסו", "תשים", "תשימי", "תשימו", "שים", "שימי",
            "תזכיר", "תזכירי", "תזכירו",
        )
        val TO_ADD = SlotWords.keys("להוסיף", "לקבוע", "לרשום", "להכניס", "לשים")
        val FOR_US = SlotWords.keys("לי", "לנו")
        val CALENDAR = SlotWords.keys("ליומן", "ביומן", "ללוח", "בלוח")
        val OURS = SlotWords.keys("שלי", "שלנו", "השנה", "שנה")
        val EVERY = SlotWords.keys("כל", "בכל", "מדי", "מידי")
        val EACH = mapOf(
            "יום" to SaidWhen.Repeat.DAILY,
            "שבוע" to SaidWhen.Repeat.WEEKLY,
            "חודש" to SaidWhen.Repeat.MONTHLY,
            "שנה" to SaidWhen.Repeat.YEARLY,
        ).mapKeys { SlotWords.key(it.key) }
        val ONCE = SlotWords.key("פעם")
        val ONCE_IN = EACH.mapKeys { "ב${it.key}" }

        /** "כל יום הולדת" is not every day. */
        val OF_NAMED_DAYS = SlotWords.keys("הולדת", "הולדתו", "הולדתה", "העצמאות", "הזיכרון", "כיפור")
        val DAY = SlotWords.key("יום")
        val TODAY = SlotWords.key("היום")
        val SABBATH = SlotWords.key("שבת")
        val WEEKDAYS = SlotWords.keys("ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "ששי", "שבת")

        /** "היום הראשון בגן" is not today. */
        val FIRST_DAY = SlotWords.keys("הראשון", "השני", "השלישי", "האחרון", "הגדול", "הפתוח")
        val BETWEEN = SlotWords.key("בין")
        val UNTIL = SlotWords.keys("עד", "ועד")
        val FROM_NOW = SlotWords.keys("בעוד", "עוד", "תוך", "בתוך")
        val FOR_DAY = SlotWords.keys("למחר", "למחרתיים", "להיום", "ליום")
        val OF = SlotWords.keys("של", "על", "עד", "מ", "ל", "כל")
        val FOR_LONG = SlotWords.keys("למשך", "במשך")
        val FOR_HOURS = SlotWords.keys("לשעה", "לשעתיים", "לשעתים", "לחצי", "לרבע")
        val NAMED_PARTS = SlotWords.keys("בוקר", "צהריים", "צהרים", "ערב", "לילה", "חצות")
        val MASCULINE = SlotWords.keys(
            "אחד", "שני", "שניים", "שלושה", "ארבעה", "חמישה", "חמשה", "שישה", "ששה", "שבעה", "תשעה", "עשרה", "שלושת",
            "ארבעת", "חמשת", "חמישת", "ששת", "שישת", "שבעת", "שמונת", "תשעת", "עשרת", "שתי",
        )
        val UNITS = SlotWords.keys(
            "שקל", "ש״ח", "אחוז", "%", "דולר", "אירו", "יורו", "איש", "אנשים", "קילו", "ק״ג", "גרם", "מטר", "ליטר",
            "קומה", "כוס", "דקה", "דקות", "שעות", "ימים", "שנים",
        )
        val PLURAL = SlotWords.keys("ים", "ות")

        /** Nouns whose next word, a weekday, is both the end of the name and the day, as in `Matcher`. */
        val CONSTRUCT = SlotWords.keys(
            "ארוחת", "סעודת", "מסיבת", "ישיבת", "חתונת", "תפילת", "אסיפת", "פגישת", "הרצאת", "מוצאי",
        )
        val EVENING = SlotWords.key("ערב")
        val EVE = SlotWords.keys("קבלת", "ליל") + EVENING
        val FASTS = SlotWords.keys("צום", "תענית")

        /** Days that are called by their date. */
        val HOLIDAYS = SlotWords.keys("ט״ו בשבט", "ט״ו באב", "תשעה באב", "ט׳ באב", "ל״ג בעומר")
    }
}
