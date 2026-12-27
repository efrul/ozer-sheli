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

/** One coming of [rule]: [at] is when it starts, on the clock of the phone. */
data class ComingMinyan(val rule: MinyanRule, val at: ZonedDateTime) {
    val date: LocalDate get() = at.toLocalDate()
    val time: LocalTime get() = at.toLocalTime()
}

/** A reminder of [minyan], [MinyanRule.remindBefore] before it. */
data class MinyanReminder(val minyan: ComingMinyan, val at: ZonedDateTime)

/** The prayers the user keeps; the app reads them from its database, tests and `ozer` give them. */
fun interface Minyanim {
    suspend fun all(): List<MinyanRule>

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
            )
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
            val at = rule.time?.let { date.atTime(it).atZone(zone) }
                ?: rule.zman?.let(::zman)?.let { TriggerTimes.zmanOf(it, place, date, dates, opinion = null) }
                    ?.plusMinutes(rule.offsetMinutes.toLong())?.atZone(place.zone)?.withZoneSameInstant(zone)
            at?.let { ComingMinyan(rule, it) }
        }.sortedWith(compareBy({ it.at }, { it.rule.id }))
    }

    /** The prayers of [rules] that start after [after], on its clock, the soonest first, within [MAX_DAYS] days. */
    fun after(after: ZonedDateTime, rules: List<MinyanRule>, place: ZmanimPlace): Sequence<ComingMinyan> {
        val today = after.toLocalDate()
        // A zman moved past midnight, or the clock of another place, belongs to the day before.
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
        .takeWhile { it <= until.toLocalDate().plusDays(1) }
        .flatMap { remindersOf(it, rules, place, since.zone) }
        .filter { it.at.isAfter(since) && !it.at.isAfter(until) }
        .sortedBy { it.at }.toList()

    /** The first of [reminders] after [now]; null when none comes within [MAX_DAYS] days. */
    fun nextReminder(now: ZonedDateTime, rules: List<MinyanRule>, place: ZmanimPlace): MinyanReminder? {
        val today = now.toLocalDate()
        return (-1..MAX_DAYS).firstNotNullOfOrNull { ahead ->
            // A reminder is up to a day before its prayer, so one of the day after can come first.
            listOf(today.plusDays(ahead), today.plusDays(ahead + 1))
                .flatMap { remindersOf(it, rules, place, now.zone) }
                .filter { it.at.isAfter(now) }.minByOrNull { it.at }
        }
    }

    private fun remindersOf(date: LocalDate, rules: List<MinyanRule>, place: ZmanimPlace, zone: ZoneId) =
        on(date, rules.filter { it.remindBefore != null }, place, zone).mapNotNull { coming ->
            val at = coming.at.minusMinutes((coming.rule.remindBefore ?: 0).toLong())
            val there = at.withZoneSameInstant(place.zone).toLocalDateTime()
            MinyanReminder(coming, at).takeIf { DayZmanim.havdalah(there, place) == null }
        }

    private const val FRIDAY = 6
    private const val SHABBAT = 7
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

    /** "באוהל משה", "בהיכל שלום", "בבית הכנסת הגדול", "ב-Chabad". */
    fun at(name: String): String = when {
        // "בהגדול" is not said.
        name.startsWith("ה") && name.substringBefore(' ') !in NOT_ARTICLE -> "בבית הכנסת $name"

        name.firstOrNull()?.let { it in 'א'..'ת' } == true -> "ב$name"

        else -> "ב-$name"
    }
}

/**
 * `minyanim.next { prayer, shul, after, until, date, before, count }`: the coming prayers of the user's synagogues. Without
 * anything it is the next one of all. `prayer` is a [Prayer] id; `shul` one synagogue, by its id or its name; `after` and
 * `until` are hours ("איפה יש ערבית אחרי תשע"); `date` a day. The prayers are those of the first day that has any, up to
 * `count` ([DEFAULT_COUNT]). `before` is how long before it a reminder is wanted: a prayer that is nearer than that is not
 * the next one.
 *
 * Answers `text` ("מנחה הקרובה: היום ב-16:20, באוהל משה, בעוד 25 דקות."), `count`, and for the first one `prayer`,
 * `prayerName`, `shul`, `shulId`, `time`, `date`, `at`, `where` ("באוהל משה") and with `before` also `remindAt` and `remindText`. `items` are all
 * of them when there are several: `title` (the synagogue), `detail`, `time`. With none, `count` is 0 and `text` says why:
 * nothing was saved, nobody knows the synagogue, or it has no such prayer.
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
        if (all.isEmpty()) return@guarded none(NOTHING_SAVED, "empty")
        val ofShul = if (said == null) all else MinyanArgs.of(all, said)
        if (ofShul.isEmpty()) return@guarded none("${ShulNames.at(said.orEmpty())} לא שמורות תפילות.", "shul")
        val rules = ofShul.filter { prayer == null || it.prayer == prayer }
        val name = said?.let { ofShul.first().shul }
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
        val items = coming.takeWhile { it.date == first.date }.take(count).toList()
        BuiltinResult(
            data = buildMap {
                put("text", text(items, prayer, name, context.zoned))
                put("count", items.size.toLong())
                put("prayer", first.rule.prayer.id)
                put("prayerName", first.rule.prayer.label)
                put("shul", first.rule.shul)
                put("shulId", first.rule.shulId.toString())
                put("where", ShulNames.at(first.rule.shul))
                put("time", Values.hm(first.time))
                put("date", first.date.toString())
                put("at", ParamValues.formatDateTime(first.at.toLocalDateTime()))
                if (before > 0) {
                    val remindAt = first.at.toLocalDateTime().minusSeconds(before)
                    put("remindAt", ParamValues.formatDateTime(remindAt))
                    put(
                        "remindText",
                        "כיוונתי תזכורת: ${HebrewText.dateTime(
                            remindAt,
                            context.now,
                        )}, ${HebrewText.duration(before)} לפני " +
                            "${first.rule.prayer.label} ${ShulNames.at(first.rule.shul)}.",
                    )
                }
                if (items.size > 1) put("items", items.map { item(it, prayer, context.zoned) })
            },
        )
    }

    private fun none(text: String, why: String) =
        BuiltinResult(data = mapOf("text" to text, "remindText" to text, "count" to 0L, "none" to why))

    /** "מנחה הקרובה: היום ב-16:20, באוהל משה, בעוד 25 דקות. אחריה: ב-16:40 בהיכל שלמה." */
    private fun text(items: List<ComingMinyan>, prayer: Prayer?, shul: String?, now: ZonedDateTime): String {
        val first = items.first()
        val today = now.toLocalDate()
        val day = HebrewText.dateTime(first.at.toLocalDateTime(), now.toLocalDateTime())
        val what = if (prayer != null) "${prayer.label} הקרובה" else "המניין הקרוב"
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

    private fun item(coming: ComingMinyan, prayer: Prayer?, now: ZonedDateTime): Map<String, Any?> = mapOf(
        "title" to coming.rule.shul,
        "detail" to listOfNotNull(
            coming.rule.prayer.label.takeIf { prayer == null },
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
        private const val MAX_COUNT = 20

        /** How many after the first are said aloud; the rows have them all. */
        private const val SPOKEN = 2
        private const val NOTHING_SAVED = "עוד לא שמורים מניינים. אפשר לומר למשל: להוסיף מנחה באוהל משה ב-13:15."
    }
}

/**
 * `trigger.minyan { prayer, shul, before, days }`: at each coming prayer of the user's synagogues, `before` (a duration) it
 * starts: every one of `prayer`, or of all; of `shul`, by its id or name, or of any; on `days`, the weekdays of its date.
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
        val coming = MinyanTimes.after(context.zoned.plusSeconds(before), rules, place())
            .firstOrNull { days.isEmpty() || ParamValues.weekdayNumber(it.date.dayOfWeek) in days }
            ?: throw ArgumentException("no such minyan")
        val shul = coming.rule.shul
        val what = (prayer?.label ?: if (said == null) "כל מניין" else "תפילה") +
            (if (said != null) " ${ShulNames.at(shul)}" else "")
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

    /** The prayers of the synagogue that [said] is, by its id or its name; empty when it is none of them. */
    internal fun of(all: List<MinyanRule>, said: String): List<MinyanRule> =
        all.filter { it.shulId.toString() == said }.ifEmpty { all.filter { ShulNames.same(it.shul, said) } }
}
