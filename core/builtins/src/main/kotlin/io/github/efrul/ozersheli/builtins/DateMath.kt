package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.nlu.SaidCalendar
import io.github.efrul.ozersheli.skills.ParamValues
import java.time.LocalDate
import java.time.Period
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * `date.since { date | year }` → `days`, `years` and `text`: how long ago a day was ("עברו 300 ימים, שהם 9 חודשים ו-25
 * ימים"), and how old who was born then is (`age`: "41", or "40 או 41" by a [year] alone). A date with no year that is
 * still to come is of the year before, by the calendar that it was said in: the date slot gives the next one. So is a day
 * of the week of the week before. Fails for a day that is not past.
 */
class DateSince : Builtin {
    override val id: String = "date.since"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val today = context.now.toLocalDate()
        val year = Args.number(args, "year")?.toInt()
        if (year != null) {
            if (year !in OLDEST..today.year) return@guarded BuiltinResult.fail("bad year")
            val age = today.year - year
            val said = if (age == 0) "0" else "${age - 1} או $age"
            val text = when (age) {
                0 -> "עברה פחות משנה"
                1 -> "עברה שנה"
                else -> "עברו ${count(age, "שנה", "שנתיים", "שנים")}"
            }
            return@guarded BuiltinResult(data = mapOf("years" to age, "age" to said, "text" to text))
        }
        val given = Args.date(args, "date", context.now) ?: return@guarded BuiltinResult.fail("missing date")
        val calendar = Args.text(args, "date")?.let(ParamValues::calendarOf)
        val past = when {
            calendar == SaidCalendar.HEBREW -> HebrewYearly.yearBefore(given)

            // "מיום שלישי": a date of a month says its calendar (`as_said`).
            calendar == null && given <= today.plusDays(WEEK) -> given.minusDays(WEEK)

            else -> given.minusYears(1)
        }
        val date = if (given.isAfter(today) && past <= today) past else given
        if (!date.isBefore(today)) return@guarded BuiltinResult.fail("not past")
        val days = ChronoUnit.DAYS.between(date, today)
        val period = Period.between(date, today)
        val long = parts(period).takeIf { period.toTotalMonths() > 0 }?.let { ", שהם $it" }.orEmpty()
        BuiltinResult(
            data = mapOf(
                "date" to date.toString(),
                "days" to days,
                "years" to period.years,
                "age" to "${period.years}",
                "text" to if (days ==
                    1L
                ) {
                    "עבר יום אחד"
                } else {
                    "עברו ${count(days.toInt(), "יום", "יומיים", "ימים")}$long"
                },
            ),
        )
    }

    private fun parts(period: Period): String {
        val all = listOfNotNull(
            period.years.takeIf { it > 0 }?.let { count(it, "שנה", "שנתיים", "שנים") },
            period.months.takeIf { it > 0 }?.let { count(it, "חודש", "חודשיים", "חודשים") },
            period.days.takeIf { it > 0 }?.let { count(it, "יום", "יומיים", "ימים") },
        )
        if (all.size == 1) return all.single()
        return all.dropLast(1).joinToString(", ") + " " + andThen(all.last())
    }

    /** "ו-25 ימים", "ויומיים". */
    private fun andThen(words: String) = if (words.first().isDigit()) "ו-$words" else "ו$words"

    private fun count(n: Int, one: String, two: String, many: String): String = when (n) {
        1 -> one
        2 -> two
        else -> "$n $many"
    }

    private companion object {
        const val OLDEST = 1000
        const val WEEK = 7L
    }
}

/**
 * `date.month_days { month, year }` → `days` and `text`: how many days a month has. [month] is its number, 1–12, and
 * without a `year` it is the next one that comes, so that February is of the right year.
 */
class MonthLength : Builtin {
    override val id: String = "date.month_days"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val now = YearMonth.from(context.now)
        val month =
            Args.number(args, "month")?.toInt()?.takeIf { it in 1..MONTHS }
                ?: return@guarded BuiltinResult.fail("bad month")
        val asked = Args.number(args, "year")?.toInt()?.let { YearMonth.of(it, month) }
            ?: YearMonth.of(now.year, month).let { if (it < now) it.plusYears(1) else it }
        val days = asked.lengthOfMonth()
        val name = HebrewText.date(LocalDate.of(asked.year, month, 1)).substringAfter(" ב").substringBefore(" ")
        BuiltinResult(data = mapOf("days" to days, "text" to "$name ${asked.year}: $days ימים"))
    }

    private companion object {
        const val MONTHS = 12
    }
}
