package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.builtins.MinyanTimes
import io.github.efrul.ozersheli.builtins.Prayer
import io.github.efrul.ozersheli.builtins.ShulNames
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.model.ShulWithMinyanim
import io.github.efrul.ozersheli.data.repo.MinyanimRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.minyan.at
import io.github.efrul.ozersheli.minyan.called
import io.github.efrul.ozersheli.minyan.daysOf
import io.github.efrul.ozersheli.minyan.rule
import io.github.efrul.ozersheli.minyan.whereIs

/**
 * `minyanim.change { prayer, shul, time | zman, before, after, days }`: a prayer that is saved is from now on at another
 * hour, by another zman, or on other days; what is not given stays as it was, and so do its note and its reminder.
 * `shul` may be left out when only one synagogue has such a prayer.
 *
 * → `count` (1, or 0 when nothing was changed) and `text` ("שיניתי: מנחה באוהל משה, בימי חול ב-13:30."). Of several such
 * prayers it changes none, and `text` says which there are. Undo puts it back.
 */
class MinyanimChange(private val minyanim: MinyanimRepository, private val changed: suspend () -> Unit) : Builtin {
    override val id = "minyanim.change"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val prayer = Args.string(args, "prayer")?.let(Prayer::of) ?: return BuiltinResult.fail("missing prayer")
        val time = Args.string(args, "time")?.let(Values::parseTime)?.let(prayer::at)
        val zman = Args.string(args, "zman")?.takeIf { it in MinyanTimes.ZMANIM }
        val days = Args.weekdays(args, "days")
        if (time == null && zman == null && days.isEmpty()) return BuiltinResult.fail("missing time")
        val found = minyanim.all().saved(prayer, Args.string(args, "shul"))
        val (shul, old) = found.one ?: return nothing(found.why)
        val new = when {
            time != null -> old.copy(minute = time.hour * 60 + time.minute, zman = null, offset = 0)

            zman != null -> old.copy(
                minute = null,
                zman = zman,
                offset =
                minutes(args, "after") - minutes(args, "before"),
                // "לצאת השבת" of a prayer of the weekdays would never come.
                days = MinyanTimes.daysOfZman(zman)?.let(::daysOf) ?: old.days,
            )

            else -> old
        }.let { if (days.isEmpty()) it else it.copy(days = daysOf(days)) }
        val data = mapOf("count" to 1L, "text" to "שיניתי: ${new.said(shul)}.")
        if (context.dryRun) return BuiltinResult(data = data)
        minyanim.change(new)
        changed()
        return BuiltinResult(
            data = data,
            undo = {
                minyanim.change(old)
                changed()
            },
        )
    }
}

/**
 * `minyanim.remove { prayer, shul, time }`: deletes a prayer of a synagogue, and without `prayer` the synagogue `shul` and
 * all of its prayers. `time` says which, of several of one kind; `shul` may be left out when only one has such a prayer.
 *
 * → `count` (how many prayers were deleted), `removed` (false when nothing was) and `text` ("מחקתי: מנחה באוהל משה, בימי
 * חול ב-13:15."). Of several such prayers it deletes none, and `text` says which there are. Undo brings them back.
 */
class MinyanimRemove(private val minyanim: MinyanimRepository, private val changed: suspend () -> Unit) : Builtin {
    override val id = "minyanim.remove"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val prayer = Args.string(args, "prayer")?.let { Prayer.of(it) ?: return BuiltinResult.fail("unknown prayer") }
        val said = Args.string(args, "shul")
        if (prayer == null) return removeShul(said ?: return BuiltinResult.fail("missing prayer and shul"), context)
        val time = Args.string(args, "time")?.let(Values::parseTime)?.let(prayer::at)
        val found = minyanim.all().saved(prayer, said, time?.let { it.hour * 60 + it.minute })
        val (shul, minyan) = found.one ?: return nothing(found.why)
        return removed(1, "מחקתי: ${minyan.said(shul)}.", context, { minyanim.deleteMinyan(minyan.id) }) {
            minyanim.restore(minyan)
        }
    }

    private suspend fun removeShul(said: String, context: BuiltinContext): BuiltinResult {
        val shul = minyanim.all().called(said) ?: return nothing(notSaved(said))
        val prayers = when (val count = shul.minyanim.size) {
            0 -> ""
            1 -> " ואת התפילה שלו"
            else -> " ואת $count התפילות שלו"
        }
        val text = "מחקתי את בית הכנסת ${ShulNames.bare(shul.shul.name)}$prayers."
        return removed(shul.minyanim.size, text, context, { minyanim.delete(shul.shul.id) }) { minyanim.restore(shul) }
    }

    private suspend fun removed(
        count: Int,
        text: String,
        context: BuiltinContext,
        remove: suspend () -> Unit,
        restore: suspend () -> Unit,
    ): BuiltinResult {
        val data = mapOf("count" to count.toLong(), "removed" to true, "text" to text)
        if (context.dryRun) return BuiltinResult(data = data)
        remove()
        changed()
        return BuiltinResult(
            data = data,
            undo = {
                restore()
                changed()
            },
        )
    }
}

/** The [one] prayer that was meant, or [why] there is none, as it is said. */
private class SavedPrayer(val one: Pair<Shul, Minyan>?, val why: String = "")

/** The only [prayer] here: of the synagogue or neighborhood [said], or of all without one, and at [minute] of the day when it is given. */
private fun List<ShulWithMinyanim>.saved(prayer: Prayer, said: String?, minute: Int? = null): SavedPrayer {
    if (isEmpty()) return SavedPrayer(null, "עוד לא שמורים מניינים.")
    val of = if (said == null) this else at(said).ifEmpty { return SavedPrayer(null, notSaved(said)) }
    val all = of.flatMap { shul -> shul.minyanim.filter { it.prayer == prayer.id }.map { shul.shul to it } }
    val asked = all.filter { minute == null || it.second.minute == minute }
    val where = said?.let { " " + whereIs(it) }.orEmpty()
    val hour = minute?.let { " ב-%02d:%02d".format(it / 60, it % 60) }.orEmpty()
    return when (asked.size) {
        0 -> SavedPrayer(null, "לא שמורה תפילת ${prayer.label}$where$hour.")

        1 -> SavedPrayer(asked.single())

        else -> SavedPrayer(
            null,
            "שמורות כמה תפילות ${prayer.label}: " +
                HebrewText.join(asked.map { (shul, minyan) -> minyan.said(shul).removePrefix("${prayer.label} ") }) +
                ". אפשר לבחור ביניהן במסך המניינים.",
        )
    }
}

private fun notSaved(shul: String) = "לא שמור בית כנסת בשם ${ShulNames.bare(shul)}."

/** "מנחה באוהל משה, בימי חול ב-13:15". */
private fun Minyan.said(shul: Shul): String {
    val rule = checkNotNull(rule(shul)) { "a prayer without a time" }
    return "${rule.prayer.label} ${ShulNames.at(shul.name)}, ${rule.daysText} ${rule.timeText}"
}

private fun nothing(why: String) = BuiltinResult(
    data = mapOf(
        "count" to 0L,
        "removed" to false,
        "nothing" to true,
        "text" to why,
    ),
)
