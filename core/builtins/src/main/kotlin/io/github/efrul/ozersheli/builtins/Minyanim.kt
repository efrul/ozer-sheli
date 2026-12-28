package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.skills.ParamValues
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/*
 * The prayers of the user's synagogues (ADR-0024). The app keeps them; when each comes is worked out here, once for the
 * requests, the screen, the reminders and the trigger.
 */

/** A prayer that has a minyan: its [id] in the data and its Hebrew [label]. */
enum class Prayer(val id: String, val label: String) {
    SHACHARIT("shacharit", "שחרית"),
    MINCHA("mincha", "מנחה"),
    ARVIT("arvit", "ערבית"),
    ;

    /**
     * [time] at the half of the day this prayer is in: "ערבית אחרי תשע" is 21:00, "שחרית בשש וחצי" is 06:30 and "מנחה באחת
     * ורבע" is 13:15, whatever the hour is when it is said.
     */
    fun at(time: LocalTime): LocalTime = when (this) {
        SHACHARIT -> if (time.hour > NOON) time.minusHours(HALF) else time
        MINCHA -> if (time.hour in 1..8) time.plusHours(HALF) else time
        ARVIT -> if (time.hour in 4 until NOON) time.plusHours(HALF) else time
    }

    companion object {
        private const val NOON = 12
        private const val HALF = 12L

        fun of(id: String): Prayer? = entries.firstOrNull { it.id == id }
    }
}

/**
 * A prayer in a synagogue as it was set: on [days] (1, Sunday, to 7; empty is every day), at [time], or when that is
 * null, [offsetMinutes] from the zman [zman] (a `zmanim.get` id; negative is before it).
 *
 * @property remindBefore how many minutes before it the phone reminds of it, or null for never
 */
data class MinyanRule(
    val id: Long,
    val shulId: Long,
    val shul: String,
    val prayer: Prayer,
    val days: Set<Int> = emptySet(),
    val time: LocalTime? = null,
    val zman: String? = null,
    val offsetMinutes: Int = 0,
    val note: String? = null,
    val remindBefore: Int? = null,
    /** The neighborhood of the synagogue, as the user calls it. */
    val area: String? = null,
    /** Where the synagogue is, when that was saved. */
    val position: ShulPosition? = null,
) {
    /** "ב-13:15", "20 דקות לפני השקיעה". */
    val timeText: String
        get() = time?.let { "ב-${Values.hm(it)}" }
            ?: zman?.let(MinyanTimes::zman)?.let { ZmanWords.at(it, offsetMinutes * SECONDS) }.orEmpty()

    /** "כל יום", "בימי חול", "כל יום חוץ משבת", "כל שבת". */
    val daysText: String
        get() = when (days) {
            MinyanTimes.EVERY_DAY - SHABBAT -> "כל יום חוץ משבת"
            else -> HebrewText.everyDays(days.ifEmpty { MinyanTimes.EVERY_DAY })
        }

    private companion object {
        const val SECONDS = 60L
        const val SHABBAT = 7
    }
}

/** Where a synagogue is, for the ones near the phone. */
data class ShulPosition(val latitude: Double, val longitude: Double) {
    /** How far it is from [other], in meters. */
    fun metersTo(other: ShulPosition): Int =
        (Localities.distanceKm(latitude, longitude, other.latitude, other.longitude) * METERS).roundToInt()

    companion object {
        private const val METERS = 1000

        /** "400 מטר", "1.2 ק״מ": as exact as a walk needs. */
        fun distance(meters: Int): String = when {
            meters < NEXT_DOOR -> "פחות מ-$NEXT_DOOR מטר"
            meters < METERS - NEXT_DOOR / 2 -> "${(meters + NEXT_DOOR / 2) / NEXT_DOOR * NEXT_DOOR} מטר"
            else -> "%.1f".format(Locale.ROOT, meters / METERS.toDouble()).removeSuffix(".0") + " ק״מ"
        }

        private const val NEXT_DOOR = 50
    }
}

/**
 * One coming of [rule]: [at] is when it starts, on the clock of the phone, and [day] the day that it is a prayer of,
 * which is the one before when it starts after midnight.
 */
data class ComingMinyan(val rule: MinyanRule, val at: ZonedDateTime, val day: LocalDate = at.toLocalDate()) {
    val date: LocalDate get() = at.toLocalDate()
    val time: LocalTime get() = at.toLocalTime()
}

/** A reminder of [minyan], [MinyanRule.remindBefore] before it. */
data class MinyanReminder(val minyan: ComingMinyan, val at: ZonedDateTime)

/** The prayers the user keeps; the app reads them from its database, tests and `ozer` give them. */
fun interface Minyanim {
    suspend fun all(): List<MinyanRule>

    /** The name of the synagogue with [id], also of one with no prayers, which [all] does not have; null for no such id. */
    suspend fun name(id: String): String? = null

    companion object {
        /** What `ozer` runs with: the synagogues of `nlu-data/he/known.yaml`. */
        val SAMPLE = Minyanim {
            val weekdays = (1..5).toSet()
            listOf(
                MinyanRule(1, 1, "אוהל משה", Prayer.SHACHARIT, weekdays, LocalTime.of(6, 30)),
                MinyanRule(2, 1, "אוהל משה", Prayer.MINCHA, weekdays, LocalTime.of(13, 15)),
                MinyanRule(3, 1, "אוהל משה", Prayer.ARVIT, weekdays, zman = Zman.TZEIT.id),
                MinyanRule(4, 2, "המניין המרכזי", Prayer.MINCHA, zman = Zman.SUNSET.id, offsetMinutes = -20),
                MinyanRule(5, 2, "המניין המרכזי", Prayer.ARVIT, weekdays, LocalTime.of(21, 30)),
            ).map { if (it.shulId == 1L) it.copy(area = "גבעת הזית") else it }
        }
    }
}

/** When the prayers of [MinyanRule]s come. */
object MinyanTimes {
    val EVERY_DAY: Set<Int> = (1..7).toSet()

    /** How far ahead a prayer is looked for: a holiday or a Shabbat is always nearer, also when a day has none. */
    const val MAX_DAYS: Long = 21

    /** The zmanim a prayer may be set by, by their `zmanim.get` ids, in the order of the day. */
    val ZMANIM: List<String> = listOf(
        Zman.ALOT, Zman.MISHEYAKIR, Zman.SUNRISE, Zman.CHATZOT, Zman.MINCHA_GEDOLA, Zman.MINCHA_KETANA, Zman.PLAG,
        Zman.CANDLE_LIGHTING, Zman.SUNSET, Zman.TZEIT, Zman.TZEIT_RT, Zman.HAVDALAH,
    ).map { it.id }

    internal fun zman(id: String): Zman? = Zman.entries.firstOrNull { it.id == id }

    /** The Hebrew name of the zman with [id] ("שקיעה"), or null for an unknown one. */
    fun zmanName(id: String): String? = zman(id)?.label

    /**
     * The days of a zman, by its [id], that not every day has: candles are lit on a Friday or an eve, and havdalah
     * ends a Shabbat or a holiday. Null for any other.
     */
    fun daysOfZman(id: String?): Set<Int>? = when (id) {
        Zman.CANDLE_LIGHTING.id -> setOf(FRIDAY)
        Zman.HAVDALAH.id -> setOf(SHABBAT)
        else -> null
    }

    /**
     * Which weekday's prayers [date] has, 1 (Sunday) to 7: a holiday has those of Shabbat and its eve those of Friday, also
     * when it is on another day (ADR-0024). Every other day is itself, a fast and Chol HaMoed too.
     */
    fun dayOf(date: LocalDate, place: ZmanimPlace): Int {
        val dates = HebrewDates(place.inIsrael)
        return when {
            dates.calendar(date).isYomTovAssurBemelacha -> SHABBAT
            date.dayOfWeek == java.time.DayOfWeek.SATURDAY -> SHABBAT
            dates.calendar(date.plusDays(1)).isYomTovAssurBemelacha -> FRIDAY
            else -> ParamValues.weekdayNumber(date.dayOfWeek)
        }
    }

    /**
     * The prayers of [rules] on [date], the earliest first: zmanim are those of [place], as `zmanim.get` gives them, and a
     * fixed time is by the clock of the phone, in [zone]. One by a zman that the day does not have is not there.
     */
    fun on(date: LocalDate, rules: List<MinyanRule>, place: ZmanimPlace, zone: ZoneId): List<ComingMinyan> {
        if (rules.isEmpty()) return emptyList()
        val day = dayOf(date, place)
        val dates = HebrewDates(place.inIsrael)
        return rules.filter { it.days.isEmpty() || day in it.days }.mapNotNull { rule ->
            // ערבית after midnight is of the evening before it, as Prayer.at reads its hour.
            val late = rule.prayer == Prayer.ARVIT && rule.time != null && rule.time.hour < NIGHT_ENDS
            val at = rule.time?.let { date.plusDays(if (late) 1 else 0).atTime(it).atZone(zone) }
                ?: rule.zman?.let(::zman)?.let { TriggerTimes.zmanOf(it, place, date, dates, opinion = null) }
                    ?.plusMinutes(rule.offsetMinutes.toLong())?.atZone(place.zone)?.withZoneSameInstant(zone)
            at?.let { ComingMinyan(rule, it, date) }
        }.sortedWith(compareBy({ it.at }, { it.rule.id }))
    }

    /** The prayers of [rules] that start after [after], on its clock, the soonest first, within [MAX_DAYS] days. */
    fun after(after: ZonedDateTime, rules: List<MinyanRule>, place: ZmanimPlace): Sequence<ComingMinyan> {
        val today = after.toLocalDate()
        // ערבית or a zman moved past midnight, or the clock of another place, belongs to the day before.
        return (-1..MAX_DAYS).asSequence()
            .map { today.plusDays(it) }
            .flatMap { on(it, rules, place, after.zone) }
            .filter { it.at.isAfter(after) }
    }

    /**
     * The reminders of [rules] ([MinyanRule.remindBefore]) that come after [since] and no later than [until], the earliest
     * first. On Shabbat and on a holiday, from candle lighting to havdalah, the phone reminds of nothing by itself.
     */
    fun reminders(
        since: ZonedDateTime,
        until: ZonedDateTime,
        rules: List<MinyanRule>,
        place: ZmanimPlace,
    ): List<MinyanReminder> = generateSequence(since.toLocalDate().minusDays(1)) { it.plusDays(1) }
        .takeWhile { it <= until.toLocalDate().plusDays(daysAhead(rules)) }
        .flatMap { remindersOf(it, rules, place, since.zone) }
        .filter { it.at.isAfter(since) && !it.at.isAfter(until) }
        .sortedBy { it.at }.toList()

    /** The first of [reminders] after [now]; null when none comes within [MAX_DAYS] days. */
    fun nextReminder(now: ZonedDateTime, rules: List<MinyanRule>, place: ZmanimPlace): MinyanReminder? {
        val first = generateSequence(now.toLocalDate().minusDays(1)) { it.plusDays(1) }
            .take((MAX_DAYS + daysAhead(rules)).toInt() + 2)
            .flatMap { remindersOf(it, rules, place, now.zone) }
            .firstOrNull { it.at.isAfter(now) } ?: return null
        // One of a prayer of a later day, with a longer warning, can come before it.
        return reminders(now, first.at, rules, place).firstOrNull() ?: first
    }

    /** How many days before its prayer the longest reminder of [rules] can be. */
    private fun daysAhead(rules: List<MinyanRule>): Long =
        (rules.maxOfOrNull { it.remindBefore ?: 0 } ?: 0) / DAY_MINUTES + 1

    private fun remindersOf(date: LocalDate, rules: List<MinyanRule>, place: ZmanimPlace, zone: ZoneId) =
        on(date, rules.filter { it.remindBefore != null }, place, zone).mapNotNull { coming ->
            val at = coming.at.minusMinutes((coming.rule.remindBefore ?: 0).toLong())
            val there = at.withZoneSameInstant(place.zone).toLocalDateTime()
            MinyanReminder(coming, at).takeIf { DayZmanim.havdalah(there, place) == null }
        }

    private const val FRIDAY = 6
    private const val SHABBAT = 7

    /** The hour from which it is a morning, and not the night of the day before. */
    private const val NIGHT_ENDS = 4
    private const val DAY_MINUTES = 24 * 60L
}

/** How the synagogues are said and found by their names. */
object ShulNames {
    /** The words before a name that say it is a synagogue: "בית הכנסת אוהל משה" is "אוהל משה". */
    private val KIND = listOf("בית הכנסת של", "בית כנסת של", "בית הכנסת", "בית כנסת", "ביהכ״נ", "ביהכנ״ס")

    /** [name] without "בית הכנסת" before it, unless there is nothing else in it. */
    fun bare(name: String): String {
        val said = name.trim().replace(Regex("\\s+"), " ")
        val kind = KIND.firstOrNull { said.startsWith("$it ") } ?: return said
        return said.removePrefix(kind).trim()
    }

    /**
     * Whether [name] and [said] are the same synagogue: the same words, without articles, marks or "בית הכנסת". "בית הכנסת
     * הגדול" and "הגדול" are the same.
     */
    fun same(name: String, said: String): Boolean = HebrewKeys.key(bare(name)) == HebrewKeys.key(bare(said))

    /** First words of names whose ה is a part of the word, not the article: "היכל שלום". */
    private val NOT_ARTICLE = setOf("היכל", "היכלי", "הדר", "הוד", "הר", "הלל", "הררי")

    private val KINDS_WITH_ARTICLE = setOf("המניין", "המנין", "הישיבה", "הכולל", "הקהילה")

    /** "באוהל משה", "בהיכל שלום", "בבית הכנסת הגדול", "במניין המרכזי", "ב-Chabad". */
    fun at(name: String): String = when {
        // What it is is said already: "במניין המרכזי".
        name.substringBefore(' ') in KINDS_WITH_ARTICLE -> "ב" + name.drop(1)

        // "בהגדול" is not said.
        name.startsWith("ה") && name.substringBefore(' ') !in NOT_ARTICLE -> "בבית הכנסת $name"

        name.firstOrNull()?.let { it in 'א'..'ת' } == true -> "ב$name"

        else -> "ב-$name"
    }

    /** The words that a map finds [name] by: with "בית הכנסת", unless the name says by itself what it is. */
    fun place(name: String): String = if (name.substringBefore(' ') in SAYS_ITSELF) name else "בית הכנסת ${bare(name)}"

    private val SAYS_ITSELF = setOf("בית", "מניין", "המניין", "כולל", "ישיבת", "קהילת", "היכל")

    /** "בגבעת הזית", "בהר נוף", "ברובע היהודי": in the neighborhood [area]. */
    fun inArea(area: String): String = when {
        area.startsWith("ה") && area.substringBefore(' ') !in NOT_ARTICLE -> "ב" + area.drop(1)
        area.firstOrNull()?.let { it in 'א'..'ת' } == true -> "ב$area"
        else -> "ב-$area"
    }
}

/**
 * `minyanim.next { prayer, shul, after, until, date, before, count, last, lat, lon }`: the coming prayers of the user's synagogues.
 * Without anything it is the next one of all. `prayer` is a [Prayer] id; `shul` one synagogue, by its id or its name, or
 * the neighborhood of some; `after` and
 * `until` are hours ("איפה יש ערבית אחרי תשע"); `date` a day. The prayers are those of the first day that has any, up to
 * `count` ([DEFAULT_COUNT]). `before` is how long before it a reminder is wanted: a prayer that is nearer than that is not
 * the next one, and with `last` it is only the last one of its day. With `lat` and `lon` they are of the synagogues that are near there ([NEAR_METERS]), the next one of each,
 * the nearest first.
 *
 * Answers `text` ("מנחה הקרובה: היום ב-16:20, באוהל משה, בעוד 25 דקות."), `count`, and for the first one `prayer`,
 * `prayerName`, `shul`, `shulId`, `time`, `date`, `at`, `where` ("באוהל משה") and with `before` also `remindAt`, `remindText` and `wakeText`. `items` are all
 * of them when there are several: `title` (the synagogue), `detail`, `time`. With none, `count` is 0 and `text` says why:
 * nothing was saved, nobody knows the synagogue, or it has no such prayer; and `none` says the same in a word: `empty`,
 * `shul`, `prayer`, `time`, `position` (it was not saved where any of them is) or `near` (none is near).
 */
class MinyanNext(
    private val minyanim: Minyanim,
    private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM },
) : Builtin {
    override val id: String = "minyanim.next"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val prayer = MinyanArgs.prayer(args)
        val said = Args.text(args, "shul")
        val from = MinyanArgs.time(args, "after", prayer)
        val until = MinyanArgs.time(args, "until", prayer)
        val date = Args.date(args, "date", context.now)
        val before = TriggerArgs.seconds(args, "before")
        val count = Args.number(args, "count")?.toInt()?.coerceIn(1, MAX_COUNT) ?: DEFAULT_COUNT

        val all = minyanim.all()
        // Of none too, so that another app can be asked in its place: with the hours that were meant ("ערבית אחרי תשע" is
        // 21:00), and with a name and not the id of a saved synagogue.
        val wanted = said?.let {
            MinyanArgs.area(all, it) ?: MinyanArgs.of(all, it).firstOrNull()?.shul ?: minyanim.name(it) ?: it
        }
        fun none(text: String, why: String) = none(text, why, from, until, wanted)

        if (all.isEmpty()) return@guarded none(NOTHING_SAVED, "empty")
        val here = MinyanArgs.position(args)
        val ofShul = (if (said == null) all else MinyanArgs.of(all, said)).let { rules ->
            if (here == null) rules else rules.filter { it.position != null }
        }
        if (here != null && ofShul.isEmpty()) return@guarded none(NO_POSITION, "position")
        if (ofShul.isEmpty()) return@guarded none("${ShulNames.at(wanted.orEmpty())} לא שמורות תפילות.", "shul")
        if (here != null) return@guarded near(ofShul, here, prayer, from, until, date, count, context)
        val rules = ofShul.filter { prayer == null || it.prayer == prayer }
        // Of a neighborhood each prayer is said with its synagogue, and of one synagogue without it.
        val area = said?.let { MinyanArgs.area(all, it) }
        val name = said?.let { area ?: ofShul.first().shul }
        if (rules.isEmpty()) {
            val where = name?.let { " ${ShulNames.at(it)}" }.orEmpty()
            return@guarded none("לא שמורה תפילת ${prayer?.label}$where.", "prayer")
        }

        val earliest = context.zoned.plusSeconds(before)
        val coming = (
            date?.let { MinyanTimes.on(it, rules, place(), context.zone).asSequence() }
                ?: MinyanTimes.after(earliest, rules, place())
            )
            .filter { it.at.isAfter(earliest) }
            .filter { (from == null || it.time >= from) && (until == null || it.time <= until) }
        val first =
            coming.firstOrNull() ?: return@guarded none(nothing(prayer, name, from, until, date, context.now), "time")
        val ofDay = coming.takeWhile { it.date == first.date }.toList()
        val last = Args.text(args, "last") != null
        val items = if (last) listOf(ofDay.last()) else ofDay.take(count)
        BuiltinResult(
            data = buildMap {
                put("text", text(items, prayer, name.takeIf { area == null }, area, context.zoned, last))
                put("count", items.size.toLong())
                putAll(first(items.first()))
                if (before > 0) {
                    val remindAt = first.at.toLocalDateTime().minusSeconds(before)
                    put("remindAt", ParamValues.formatDateTime(remindAt))
                    val ahead = HebrewText.dateTime(remindAt, context.now) + ", ${HebrewText.duration(before)} לפני " +
                        "${first.rule.prayer.label} ${ShulNames.at(first.rule.shul)}."
                    put("remindText", "כיוונתי תזכורת: $ahead")
                    put("wakeText", "כיוונתי השכמה: $ahead")
                }
                if (items.size > 1) put("items", items.map { item(it, prayer, context.zoned) })
            },
        )
    }

    private fun first(first: ComingMinyan): Map<String, Any?> = mapOf(
        "prayer" to first.rule.prayer.id,
        "prayerName" to first.rule.prayer.label,
        "shul" to first.rule.shul,
        "shulId" to first.rule.shulId.toString(),
        "where" to ShulNames.at(first.rule.shul),
        "place" to ShulNames.place(first.rule.shul),
        "time" to Values.hm(first.time),
        "date" to first.date.toString(),
        "at" to ParamValues.formatDateTime(first.at.toLocalDateTime()),
    )

    /** The next prayer in each synagogue near [here], on the first day that has any: the nearest first. */
    private suspend fun near(
        of: List<MinyanRule>,
        here: ShulPosition,
        prayer: Prayer?,
        from: LocalTime?,
        until: LocalTime?,
        date: LocalDate?,
        count: Int,
        context: BuiltinContext,
    ): BuiltinResult {
        val meters = of.associate { it.shulId to checkNotNull(it.position).metersTo(here) }
            .filterValues { it <= NEAR_METERS }
        val rules = of.filter { it.shulId in meters && (prayer == null || it.prayer == prayer) }
        if (rules.isEmpty()) {
            val what = prayer?.let { "${it.label} קרובה" } ?: "מניין קרוב"
            return none("בבתי הכנסת ששמרתם אין $what לכאן.", "near", from, until)
        }
        val now = context.zoned
        val coming = (
            date?.let { MinyanTimes.on(it, rules, place(), context.zone).asSequence() }
                ?: MinyanTimes.after(now, rules, place())
            )
            .filter { it.at.isAfter(now) }
            .filter { (from == null || it.time >= from) && (until == null || it.time <= until) }
        val day = coming.firstOrNull()?.date
            ?: return none(nothing(prayer, null, from, until, date, context.now), "time", from, until)
        val items = coming.takeWhile { it.date == day }.distinctBy { it.rule.shulId }
            .sortedBy { meters.getValue(it.rule.shulId) }.take(count).toList()
        fun far(coming: ComingMinyan) = ShulPosition.distance(meters.getValue(coming.rule.shulId))
        val first = items.first()
        val opening = listOfNotNull(
            "הכי קרוב: ${first.rule.prayer.label} ${ShulNames.at(first.rule.shul)}",
            "${far(first)} מכאן",
            HebrewText.dateTime(first.at.toLocalDateTime(), context.now),
            away(first, now).takeIf { first.date == now.toLocalDate() },
        ).joinToString(", ") + "."
        val others = items.drop(1).take(SPOKEN).map { next ->
            listOfNotNull(
                next.rule.prayer.label.takeIf { prayer == null },
                "${ShulNames.at(next.rule.shul)} ב-${Values.hm(next.time)}",
            ).joinToString(" ") + " (${far(next)})"
        }
        return BuiltinResult(
            data = buildMap {
                put("text", if (others.isEmpty()) opening else "$opening עוד: ${HebrewText.join(others)}.")
                put("count", items.size.toLong())
                putAll(first(first))
                put("meters", meters.getValue(first.rule.shulId).toLong())
                if (items.size > 1) put("items", items.map { item(it, prayer, now, far(it)) })
            },
        )
    }

    private fun none(text: String, why: String, from: LocalTime?, until: LocalTime?, wanted: String? = null) =
        BuiltinResult(
            data = mapOf(
                "text" to text,
                "remindText" to text,
                "wakeText" to text,
                "count" to 0L,
                "none" to why,
                "after" to from?.let(Values::hm),
                "until" to until?.let(Values::hm),
                "wanted" to wanted,
            ),
        )

    /** "מנחה הקרובה: היום ב-16:20, באוהל משה, בעוד 25 דקות. אחריה: ב-16:40 בהיכל שלמה." */
    private fun text(
        items: List<ComingMinyan>,
        prayer: Prayer?,
        shul: String?,
        area: String?,
        now: ZonedDateTime,
        last: Boolean,
    ): String {
        val first = items.first()
        val today = now.toLocalDate()
        val day = HebrewText.dateTime(first.at.toLocalDateTime(), now.toLocalDateTime())
        val which = when {
            prayer == null -> if (last) "המניין האחרון" else "המניין הקרוב"
            last -> "${prayer.label} האחרונה"
            else -> "${prayer.label} הקרובה"
        }
        val what = which + area?.let { " " + ShulNames.inArea(it) }.orEmpty()
        val opening = listOfNotNull(
            "$what: " + (if (prayer == null) "${first.rule.prayer.label} " else "") + day,
            ShulNames.at(first.rule.shul),
            away(first, now).takeIf { first.date == today },
        ).joinToString(", ") + "."
        val rest = items.drop(1).take(SPOKEN)
        if (rest.isEmpty()) return opening
        val more = items.size - 1 - rest.size
        val others = rest.map { next ->
            listOfNotNull(
                next.rule.prayer.label.takeIf { prayer == null },
                "ב-${Values.hm(next.time)}",
                ShulNames.at(next.rule.shul).takeIf { shul == null },
            ).joinToString(" ")
        }
        return "$opening אחר כך: " + HebrewText.join(others) + (if (more > 0) ", ועוד $more" else "") + "."
    }

    private fun item(
        coming: ComingMinyan,
        prayer: Prayer?,
        now: ZonedDateTime,
        far: String? = null,
    ): Map<String, Any?> = mapOf(
        "title" to coming.rule.shul,
        "detail" to listOfNotNull(
            coming.rule.prayer.label.takeIf { prayer == null },
            far,
            away(coming, now).takeIf { coming.date == now.toLocalDate() },
            coming.rule.note,
        ).joinToString(" · "),
        "time" to Values.hm(coming.time),
        "prayer" to coming.rule.prayer.id,
        "prayerName" to coming.rule.prayer.label,
        "where" to ShulNames.at(coming.rule.shul),
    )

    private fun away(coming: ComingMinyan, now: ZonedDateTime): String {
        val minutes = Duration.between(now.truncatedTo(ChronoUnit.MINUTES), coming.at).toMinutes().coerceAtLeast(1)
        return "בעוד ${HebrewText.duration(minutes * 60)}"
    }

    /** "לא מצאתי ערבית באוהל משה אחרי 23:30.": what was asked, that there is none of. */
    private fun nothing(
        prayer: Prayer?,
        shul: String?,
        from: LocalTime?,
        until: LocalTime?,
        date: LocalDate?,
        now: LocalDateTime,
    ): String = listOfNotNull(
        "לא מצאתי",
        prayer?.label ?: "מניין",
        shul?.let(ShulNames::at),
        date?.let { HebrewText.relativeDay(it, now.toLocalDate()) },
        from?.let { "אחרי ${Values.hm(it)}" },
        until?.let { "עד ${Values.hm(it)}" },
    ).joinToString(" ") + "."

    companion object {
        const val DEFAULT_COUNT = 5

        /** Farther than this is not near: a long walk, or a few minutes by car. */
        const val NEAR_METERS = 5_000
        private const val MAX_COUNT = 20

        /** How many after the first are said aloud; the rows have them all. */
        private const val SPOKEN = 2
        private const val NO_POSITION =
            "עוד לא שמור איפה נמצאים בתי הכנסת. שומרים את זה בעריכה של בית הכנסת, במסך המניינים, כשנמצאים שם."
        internal const val NOTHING_SAVED = "עוד לא שמורים מניינים. אפשר לומר למשל: להוסיף מנחה באוהל משה ב-13:15."
    }
}

/**
 * `minyanim.times { shul }`: when the prayers are, as they were saved and not the next of them: a line for each, under the
 * name of its synagogue. Of one synagogue, of those of a neighborhood, or of all. With none, `count` is 0 and `text` says
 * why. The notes are the user's own, so they are not in it: the text is also what is shared with others.
 */
class MinyanimTimes(private val minyanim: Minyanim) : Builtin {
    override val id: String = "minyanim.times"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val said = Args.text(args, "shul")
        val all = minyanim.all()
        val rules = if (said == null) all else MinyanArgs.of(all, said)
        val text = when {
            all.isEmpty() -> MinyanNext.NOTHING_SAVED
            rules.isEmpty() -> "${ShulNames.at(said?.let { minyanim.name(it) } ?: said.orEmpty())} לא שמורות תפילות."
            else -> rules.groupBy { it.shulId }.values.joinToString("\n\n", transform = ::times)
        }
        BuiltinResult(data = mapOf("count" to rules.size.toLong(), "text" to text))
    }

    private fun times(rules: List<MinyanRule>): String = rules
        .sortedWith(compareBy({ it.prayer }, { it.days.minOrNull() ?: 0 }, { it.time ?: LocalTime.MAX }))
        .joinToString("\n", prefix = "זמני התפילות ${ShulNames.at(rules.first().shul)}:\n") {
            "${it.prayer.label}: ${it.daysText} ${it.timeText}"
        }
}

/**
 * `trigger.minyan { prayer, shul, before, days }`: at each coming prayer of the user's synagogues, `before` (a duration) it
 * starts: every one of `prayer`, or of all; of `shul`, by its id or name, or of any; on `days`, as [MinyanTimes.dayOf]
 * counts them, so that a holiday is a Shabbat here too.
 * Of several prayers at one time it fires once. Answers as [TriggerTimeAt] does, and also `prayer`, `prayerName`, `shul`,
 * `where`, `time` and `date` of the prayer, for the steps' `{trigger.…}`. Fails when there is no such prayer.
 */
class TriggerMinyan(
    private val minyanim: Minyanim,
    private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM },
) : Builtin {
    override val id: String = "trigger.minyan"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val prayer = MinyanArgs.prayer(args)
        val said = Args.text(args, "shul")
        val before = TriggerArgs.seconds(args, "before").coerceAtLeast(0)
        val days = TriggerArgs.days(args)
        val rules = minyanim.all().let { all -> if (said == null) all else MinyanArgs.of(all, said) }
            .filter { prayer == null || it.prayer == prayer }
        // After the trigger's own last time, so that the prayer it fired for is not the next one.
        val where = place()
        val coming = MinyanTimes.after(context.zoned.plusSeconds(before), rules, where)
            // A holiday is a Shabbat here too, and its eve a Friday (ADR-0024).
            .firstOrNull { days.isEmpty() || MinyanTimes.dayOf(it.day, where) in days }
            ?: throw ArgumentException("no such minyan")
        val shul = coming.rule.shul
        val area = said?.let { MinyanArgs.area(rules, it) }
        val what = (prayer?.label ?: if (said == null) "מניין" else "תפילה") +
            (if (said != null) " " + (area?.let(ShulNames::inArea) ?: ShulNames.at(shul)) else "")
        val on = if (days.isEmpty() || days.size == 7) "" else "${HebrewText.everyDays(days)}, "
        val text = on + if (before == 0L) "בשעה של $what" else "${HebrewText.duration(before)} לפני $what"
        TriggerArgs.answer(
            coming.at.minusSeconds(before),
            context.now,
            text,
            mapOf(
                "time" to Values.hm(coming.time),
                "date" to coming.date.toString(),
                "prayer" to coming.rule.prayer.id,
                "prayerName" to coming.rule.prayer.label,
                "shul" to shul,
                "where" to ShulNames.at(shul),
            ),
        )
    }
}

/** Reading the arguments that the minyan builtins share. */
object MinyanArgs {
    internal fun prayer(args: Map<String, Any?>): Prayer? = Args.text(args, "prayer")?.let {
        Prayer.of(it.lowercase())
            ?: throw ArgumentException("unknown prayer '$it' (${Prayer.entries.joinToString(", ") { p -> p.id }})")
    }

    /** The hour [name], at the half of the day that [prayer] is in. */
    internal fun time(args: Map<String, Any?>, name: String, prayer: Prayer?): LocalTime? = Args.text(args, name)?.let {
        val time = Values.parseTime(it) ?: throw ArgumentException("'$name' is not a time: '$it'")
        prayer?.at(time) ?: time
    }

    /**
     * The prayers of the synagogue that [said] is, by its id or its name, or of the synagogues of that neighborhood; empty
     * when it is none of them.
     */
    internal fun of(all: List<MinyanRule>, said: String): List<MinyanRule> =
        shul(all, said).ifEmpty { all.filter { it.area != null && ShulNames.same(it.area, said) } }

    /** The neighborhood that [said] is, as it was saved; null when it is a synagogue, or nothing. */
    internal fun area(all: List<MinyanRule>, said: String): String? =
        if (shul(all, said).isEmpty()) of(all, said).firstOrNull()?.area else null

    private fun shul(all: List<MinyanRule>, said: String): List<MinyanRule> =
        all.filter { it.shulId.toString() == said }.ifEmpty { all.filter { ShulNames.same(it.shul, said) } }

    /** The place of `lat` and `lon`; null without both. */
    internal fun position(args: Map<String, Any?>): ShulPosition? {
        val latitude = Args.number(args, "lat") ?: return null
        return ShulPosition(latitude, Args.number(args, "lon") ?: return null)
    }
}
