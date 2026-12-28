package io.github.efrul.ozersheli.builtins

import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import com.kosherjava.zmanim.hebrewcalendar.JewishDate
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.skills.ParamValues
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/*
 * The pure conditions of automations (docs/platform/automation.md §4), checked when the trigger fires, before the
 * steps. Each answers `value` (the plan runner reads it) and `text`, how the automation card says it. Conditions that
 * read the device (battery, charging, Wi-Fi) are platform builtins in the app.
 */

/**
 * `condition.time.between { from, to, period }`: whether it is now from `from` until `to` (`to` itself is out). A range
 * that crosses midnight (22:00 to 06:00) holds at night; `from` equal to `to` holds all day. One of them alone takes the
 * other end from the day ([ends]): "אחרי שמונה בערב", "לפני שבע בבוקר". `period` names a part of the day instead
 * ([PERIODS]: `morning` 06:00–12:00, `noon` 12:00–17:00, `evening` 17:00–22:00, `night` 22:00–06:00); `from` or `to`
 * given with it replace that end.
 */
class ConditionTimeBetween : Builtin {
    override val id: String = "condition.time.between"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val period = Args.text(args, "period")?.lowercase()?.let {
            PERIODS[it] ?: throw ArgumentException("unknown period '$it' (${PERIODS.keys.joinToString(", ")})")
        }
        fun end(name: String) = if (Args.text(args, name) == null) null else TriggerArgs.time(args, name)
        val after = end("from")
        val before = end("to")
        val (from, to) = ends(after ?: period?.from, before ?: period?.to)
            ?: throw ArgumentException("'from' is missing")
        val now = context.now.toLocalTime()
        val value = when {
            from == to -> true
            from.isBefore(to) -> !now.isBefore(from) && now.isBefore(to)
            else -> !now.isBefore(from) || now.isBefore(to)
        }
        val text = when {
            period != null && period.from == from && period.to == to -> period.text
            period == null && before == null -> "אחרי ${Values.hm(from)}"
            period == null && after == null -> "לפני ${Values.hm(to)}"
            else -> "בין ${Values.hm(from)} ל-${Values.hm(to)}"
        }
        BuiltinResult(data = mapOf("value" to value, "text" to text))
    }

    /** A part of the day: from [from] until [to], said as [text]. */
    class Period(val from: LocalTime, val to: LocalTime, val text: String)

    companion object {
        /** When a night is over, and a day starts. */
        private val MORNING = LocalTime.of(6, 0)
        private val EVENING = LocalTime.of(17, 0)

        /**
         * The two ends of the hours after [from], or before [to], when only one is said: after an hour of the evening or the
         * night until the morning, and after another until midnight; before an hour of the morning from midnight, and
         * before another from the morning. Null when neither is.
         */
        fun ends(from: LocalTime?, to: LocalTime?): Pair<LocalTime, LocalTime>? = when {
            from != null && to != null -> from to to
            from != null -> from to if (from < MORNING || from >= EVENING) MORNING else LocalTime.MIDNIGHT
            to != null -> (if (to > MORNING && to <= LocalTime.NOON) LocalTime.MIDNIGHT else MORNING) to to
            else -> null
        }

        /** The parts of the day `period` names. */
        val PERIODS: Map<String, Period> = mapOf(
            "morning" to Period(LocalTime.of(6, 0), LocalTime.NOON, "בבוקר"),
            "noon" to Period(LocalTime.NOON, LocalTime.of(17, 0), "בצהריים"),
            "evening" to Period(LocalTime.of(17, 0), LocalTime.of(22, 0), "בערב"),
            "night" to Period(LocalTime.of(22, 0), LocalTime.of(6, 0), "בלילה"),
        )
    }
}

/**
 * `condition.weekday { days, day }`: whether today is one of `days` (Sunday = 1), by the calendar date. `day` adds days
 * by name, as a pack's list gives them ("אם היום שישי", "אם זה סוף שבוע"), since one day said alone is a date to the
 * `weekdays` param type: a number 1–7, a day of [NAMED_DAYS] (`friday`), `weekdays` (Sunday to Thursday) or `weekend`.
 */
class ConditionWeekday : Builtin {
    override val id: String = "condition.weekday"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val named = Args.list(args, "day").flatMap { name ->
            NAMED_DAYS[name.lowercase()] ?: TriggerArgs.days(mapOf("day" to name), "day")
        }
        val days = (TriggerArgs.days(args) + named).ifEmpty { throw ArgumentException("'days' is missing") }
        val value = ParamValues.weekdayNumber(context.now.dayOfWeek) in days
        val text = when {
            days == setOf(SHABBAT) -> "בשבת"
            days.size == 1 -> "ביום ${HebrewText.WEEKDAYS[days.single() - 1]}"
            else -> HebrewText.everyDays(days)
        }
        BuiltinResult(data = mapOf("value" to value, "text" to text))
    }

    companion object {
        private const val SHABBAT = 7

        /** The names `day` takes, and their days (Sunday = 1). */
        val NAMED_DAYS: Map<String, Set<Int>> = mapOf(
            "sunday" to setOf(1),
            "monday" to setOf(2),
            "tuesday" to setOf(3),
            "wednesday" to setOf(4),
            "thursday" to setOf(5),
            "friday" to setOf(6),
            "saturday" to setOf(SHABBAT),
            "weekdays" to setOf(1, 2, 3, 4, 5),
            "weekend" to setOf(6, SHABBAT),
        )
    }
}

/**
 * `condition.monthday { day, to, period }`: whether today is day `day` of the month (1–31), or one of the days from
 * `day` until `to`, both in: 25 to 5 holds over the end of the month. `period` names a part of the month instead
 * ([PERIODS]: `start` 1–10, `middle` 11–20, `end` 21 and on, `last` the last day). A day that a short month does not
 * have does not come in it.
 */
class ConditionMonthDay : Builtin {
    override val id: String = "condition.monthday"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val today = context.now.toLocalDate()
        Args.text(args, "period")?.lowercase()?.let { name ->
            val (days, text) = PERIODS[name]
                ?: throw ArgumentException("unknown period '$name' (${PERIODS.keys.joinToString(", ")})")
            val value = if (days == null) today.dayOfMonth == today.lengthOfMonth() else today.dayOfMonth in days
            return@guarded BuiltinResult(data = mapOf("value" to value, "text" to text))
        }
        val from = day(args, "day") ?: throw ArgumentException("'day' is missing")
        val to = day(args, "to") ?: from
        val value = if (from <= to) today.dayOfMonth in from..to else today.dayOfMonth >= from || today.dayOfMonth <= to
        val text = if (from == to) "ב-$from לחודש" else "בין ה-$from ל-$to לחודש"
        BuiltinResult(data = mapOf("value" to value, "text" to text))
    }

    private fun day(args: Map<String, Any?>, name: String): Int? = Args.text(args, name)?.let { said ->
        said.toDoubleOrNull()?.takeIf { it % 1 == 0.0 }?.toInt()?.takeIf { it in 1..LONGEST_MONTH }
            ?: throw ArgumentException("'$name' is not a day of a month: $said")
    }

    companion object {
        private const val LONGEST_MONTH = 31

        /** The parts of the month `period` names, and how the card says each; the last day has no days of its own. */
        val PERIODS: Map<String, Pair<IntRange?, String>> = mapOf(
            "start" to (1..10 to "בתחילת החודש"),
            "middle" to (11..20 to "באמצע החודש"),
            "end" to (21..LONGEST_MONTH to "בסוף החודש"),
            "last" to (null to "ביום האחרון של החודש"),
        )
    }
}

/**
 * `condition.is_shabbat { city }`: whether it is Shabbat or a holiday on which work is forbidden, from candle lighting
 * on its eve until havdalah at its end ([DayZmanim.havdalah]), at `city` or at [place]. While it holds, `until` is
 * when it ends and `name` is "צאת השבת" or "צאת החג".
 */
class ConditionIsShabbat(private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM }) : Builtin {
    override val id: String = "condition.is_shabbat"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val where = ZmanimPlaces.named(Args.text(args, "city"), place)
        val there = context.zoned.withZoneSameInstant(where.zone).toLocalDateTime()
        val end = DayZmanim.havdalah(there, where)
        BuiltinResult(
            data = buildMap {
                put("value", end != null)
                put("text", "בשבת או בחג")
                if (end != null) {
                    val local = end.at.atZone(where.zone).withZoneSameInstant(context.zone).toLocalDateTime()
                    put("until", ParamValues.formatDateTime(local))
                    put("name", end.name)
                }
            },
        )
    }
}

/**
 * `condition.zmanim { after, before, light, city, opinion }`: whether it is after one zman, before one, or between the
 * two, or whether it is dark outside. `after` and `before` are `zmanim.get` ids, as `trigger.zmanim` takes them:
 *
 * - `after` alone holds until the end of what people mean by it: a zman of the evening (sunset, candle lighting, the
 *   end of Shabbat) until the next sunrise, and one of the day until midnight.
 * - `before` alone is the other way round: a zman of the evening from sunrise on, and one of the day from midnight.
 * - Both: from `after` until the first `before` that follows it, also across midnight ("בין השקיעה לזריחה").
 *
 * `light` instead of them is `dark` (nightfall to sunrise) or `light` (sunrise to sunset). A zman that a day does not
 * have, such as candle lighting on a Monday, does not hold on it. Times are those `zmanim.get` gives, at `city` or at
 * [place]. Answers `value` and `text` ("אחרי השקיעה", "כשחשוך בחוץ").
 */
class ConditionZmanim(private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM }) : Builtin {
    override val id: String = "condition.zmanim"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val light = Args.text(args, "light")?.lowercase()
        if (light != null && light !in LIGHT) {
            throw ArgumentException("'light' is ${LIGHT.keys.joinToString(" or ")}, not '$light'")
        }
        val after = if (light != null) LIGHT.getValue(light).first else zman(args, "after")
        val before = if (light != null) LIGHT.getValue(light).second else zman(args, "before")
        if (after == null && before == null) throw ArgumentException("'after' or 'before' is missing")
        val opinion = Args.text(args, "opinion")?.lowercase()?.also {
            if (it != TriggerTimes.MGA && it != TriggerTimes.GRA) throw ArgumentException("opinion is mga or gra")
        }
        val where = ZmanimPlaces.named(Args.text(args, "city"), place)
        val dates = HebrewDates(where.inIsrael)
        val now = context.zoned.withZoneSameInstant(where.zone).toLocalDateTime()

        fun of(zman: Zman, date: LocalDate) = TriggerTimes.zmanOf(zman, where, date, dates, opinion)

        fun window(date: LocalDate): Pair<LocalDateTime, LocalDateTime>? {
            if (after == null) {
                val zman = before ?: return null
                val end = of(zman, date) ?: return null
                val start = if (zman in EVENING) of(Zman.SUNRISE, date) else date.atStartOfDay()
                return start?.let { it to end }
            }
            val start = of(after, date) ?: return null
            val end = when {
                before != null -> (0L..1L).firstNotNullOfOrNull { days ->
                    of(before, date.plusDays(days))?.takeIf { it.isAfter(start) }
                }

                after in EVENING -> of(Zman.SUNRISE, date.plusDays(1))

                else -> date.plusDays(1).atStartOfDay()
            }
            return end?.let { start to it }
        }

        // What began yesterday evening still holds after midnight, and tomorrow's fast may begin this evening.
        val value = (-1L..1L).any { back ->
            window(now.toLocalDate().minusDays(back))?.let { (from, to) -> !now.isBefore(from) && now.isBefore(to) }
                ?: false
        }
        val text = when {
            light != null -> LIGHT.getValue(light).third
            after != null && before != null -> "בין ${after.definite()} ל${withoutArticle(before)}"
            after != null -> "אחרי ${after.definite()}"
            else -> "לפני ${before!!.definite()}"
        }
        BuiltinResult(data = mapOf("value" to value, "text" to text))
    }

    private fun zman(args: Map<String, Any?>, name: String): Zman? {
        val id = Args.text(args, name)?.lowercase() ?: return null
        return Zman.entries.firstOrNull { it.id == id } ?: throw ArgumentException(
            "unknown zman '$id' (${Zman.entries.joinToString(", ") { it.id }})",
        )
    }

    /** "לשקיעה": ל takes the place of the article. */
    private fun withoutArticle(zman: Zman) = if (zman.definite() == "ה${zman.label}") zman.label else zman.definite()

    private companion object {
        /** The zmanim the night starts with: after them is the whole night, and before them is the day. */
        val EVENING = setOf(
            Zman.CANDLE_LIGHTING,
            Zman.HAVDALAH,
            Zman.SUNSET,
            Zman.TZEIT,
            Zman.TZEIT_RT,
            Zman.CHATZOT_LAYLA,
            Zman.FAST_END,
        )

        val LIGHT = mapOf(
            "dark" to Triple(Zman.TZEIT, Zman.SUNRISE, "כשחשוך בחוץ"),
            "light" to Triple(Zman.SUNRISE, Zman.SUNSET, "באור יום"),
        )
    }
}

/**
 * `condition.date { day, month, kind, city }`: whether today is in `month`, on its day `day`, or a day of `kind`; with
 * both, both. For a day of any month there is [ConditionMonthDay]. `month` is one of [MONTHS] (`december`) or [HEBREW_MONTHS] (`elul`), and `day` is of the
 * Hebrew month with one of those. `kind` is one of [KINDS]: `rosh_chodesh`, `fast`, `chol_hamoed`, `holiday_eve`,
 * `chanukah`, `purim` (the 14th of Adar, and in Jerusalem the 15th too) or `omer`. By the date on the clock, so an evening is still the day it began on; for
 * Shabbat and holidays themselves there is [ConditionIsShabbat]. Answers `value` and `text` ("ב-15 בדצמבר", "בראש חודש").
 */
class ConditionDate(private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM }) : Builtin {
    override val id: String = "condition.date"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val day = Args.text(args, "day")?.let {
            it.toDoubleOrNull()?.toInt()?.takeIf { number -> number in 1..31 }
                ?: throw ArgumentException("'day' is 1 to 31, not '$it'")
        }
        val month = Args.text(args, "month")?.lowercase()
        val civil = MONTHS.keys.indexOf(month) + 1
        val hebrew = HEBREW_MONTHS[month]
        if (month != null && civil == 0 && hebrew == null) throw ArgumentException("unknown month '$month'")
        val kind = Args.text(args, "kind")?.lowercase()?.also {
            if (it !in KINDS) throw ArgumentException("'kind' is ${KINDS.keys.joinToString(", ")}, not '$it'")
        }
        if (month == null && kind == null) throw ArgumentException("'month' or 'kind' is missing")
        if (day != null &&
            month == null
        ) {
            throw ArgumentException("'day' is of a 'month'; for any month, condition.monthday")
        }
        val today = context.now.toLocalDate()
        val where = ZmanimPlaces.named(Args.text(args, "city"), place)
        val dates = HebrewDates(where.inIsrael)
        val calendar = dates.calendar(today)
        val value = when {
            hebrew != null -> calendar.jewishMonth in hebrew.first && (day == null || calendar.jewishDayOfMonth == day)
            else -> (civil == 0 || today.monthValue == civil) && (day == null || today.dayOfMonth == day)
        } && (kind == null || isKind(kind, calendar, where))
        val on = when {
            hebrew != null -> if (day == null) "בחודש ${hebrew.second}" else "ב${dates.number(day)} ב${hebrew.second}"
            month != null -> MONTHS.getValue(month).let { if (day == null) "בחודש $it" else "ב-$day ב$it" }
            else -> null
        }
        val text = listOfNotNull(kind?.let(KINDS::getValue), on).joinToString(", ")
        BuiltinResult(data = mapOf("value" to value, "text" to text))
    }

    private fun isKind(kind: String, calendar: JewishCalendar, where: ZmanimPlace): Boolean = when (kind) {
        "rosh_chodesh" -> calendar.isRoshChodesh

        "fast" -> calendar.isTaanis

        "chol_hamoed" -> calendar.isCholHamoed

        "holiday_eve" -> calendar.isErevYomTov

        "chanukah" -> calendar.isChanukah

        "purim" ->
            calendar.yomTovIndex == JewishCalendar.PURIM ||
                (where == ZmanimPlaces.JERUSALEM && calendar.yomTovIndex == JewishCalendar.SHUSHAN_PURIM)

        else -> calendar.dayOfOmer > 0
    }

    companion object {
        /** The months of the civil calendar, January first, and their names. */
        val MONTHS: Map<String, String> = linkedMapOf(
            "january" to "ינואר",
            "february" to "פברואר",
            "march" to "מרץ",
            "april" to "אפריל",
            "may" to "מאי",
            "june" to "יוני",
            "july" to "יולי",
            "august" to "אוגוסט",
            "september" to "ספטמבר",
            "october" to "אוקטובר",
            "november" to "נובמבר",
            "december" to "דצמבר",
        )

        /** The Hebrew months, by the numbers the calendar gives them, and their names. "אדר" is either of a leap year's. */
        val HEBREW_MONTHS: Map<String, Pair<Set<Int>, String>> = linkedMapOf(
            "tishrei" to (setOf(JewishDate.TISHREI) to "תשרי"),
            "cheshvan" to (setOf(JewishDate.CHESHVAN) to "חשוון"),
            "kislev" to (setOf(JewishDate.KISLEV) to "כסלו"),
            "tevet" to (setOf(JewishDate.TEVES) to "טבת"),
            "shevat" to (setOf(JewishDate.SHEVAT) to "שבט"),
            "adar" to (setOf(JewishDate.ADAR, JewishDate.ADAR_II) to "אדר"),
            "nisan" to (setOf(JewishDate.NISSAN) to "ניסן"),
            "iyar" to (setOf(JewishDate.IYAR) to "אייר"),
            "sivan" to (setOf(JewishDate.SIVAN) to "סיוון"),
            "tammuz" to (setOf(JewishDate.TAMMUZ) to "תמוז"),
            "av" to (setOf(JewishDate.AV) to "אב"),
            "elul" to (setOf(JewishDate.ELUL) to "אלול"),
        )

        /** The kinds of days, and how the card says each. */
        val KINDS: Map<String, String> = linkedMapOf(
            "rosh_chodesh" to "בראש חודש",
            "fast" to "ביום צום",
            "chol_hamoed" to "בחול המועד",
            "holiday_eve" to "בערב חג",
            "chanukah" to "בחנוכה",
            "purim" to "בפורים",
            "omer" to "בימי ספירת העומר",
        )
    }
}
