package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.builtins.MinyanTimes
import io.github.efrul.ozersheli.builtins.Prayer
import io.github.efrul.ozersheli.builtins.ShulNames
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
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
import io.github.efrul.ozersheli.skills.ParamValues
import kotlinx.serialization.json.JsonPrimitive

/**
 * `minyanim.add { prayer, shul, time | zman, before, after, days | day }`: saves a prayer of a synagogue (ADR-0024),
 * and the synagogue when there is none of that name. `prayer` is a [Prayer] id; `shul` the synagogue's id or name;
 * `time` its hour, at the half of the day that the prayer is in ([Prayer.at]), or `zman`, a `zmanim.get` id, with
 * `before` or `after` it. `day` is one day of the week ("ביום שישי"). Without `days` or `day` it is Sunday to Thursday,
 * or the day of a zman that only some days have ([MinyanTimes.daysOfZman]), and the answer says so.
 *
 * With `shul` alone it saves the synagogue, still with no prayers.
 *
 * → `id`, `shul`, `shulId`, `added` (false when it was there already) and `text` ("הוספתי: מנחה באוהל משה, בימי חול
 * ב-13:15."). Undo removes the prayer, and the synagogue when it came with it.
 */
class MinyanimAdd(private val minyanim: MinyanimRepository, private val changed: suspend () -> Unit) : Builtin {
    override val id = "minyanim.add"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val said = Args.string(args, "shul") ?: return BuiltinResult.fail("missing shul")
        if (PRAYER.none { Args.string(args, it) != null }) return addShul(said, context)
        val prayer = Args.string(args, "prayer")?.let(Prayer::of) ?: return BuiltinResult.fail("missing prayer")
        val time = Args.string(args, "time")?.let(Values::parseTime)?.let(prayer::at)
        val zman = Args.string(args, "zman")?.takeIf { it in MinyanTimes.ZMANIM }
        if (time == null && zman == null) return BuiltinResult.fail("missing time")
        val days = Args.weekdays(args, "days")
            .ifEmpty { setOfNotNull(Args.int(args, "day")?.takeIf { it in MinyanTimes.EVERY_DAY }) }
            .ifEmpty { MinyanTimes.daysOfZman(zman.takeIf { time == null }) ?: WEEKDAYS }
        val row = Minyan(
            shulId = 0,
            prayer = prayer.id,
            days = daysOf(days),
            minute = time?.let { it.hour * 60 + it.minute },
            zman = zman.takeIf { time == null },
            offset = if (time != null) 0 else minutes(args, "after") - minutes(args, "before"),
        )
        val before = minyanim.all().called(said)
        val shul = before?.shul ?: Shul(name = ShulNames.bare(said), createdAt = 0, updatedAt = 0)
        val rule = checkNotNull(row.rule(shul))
        val what = "${prayer.label} ${ShulNames.at(shul.name)}, ${rule.daysText} ${rule.timeText}."
        val same = before?.minyanim?.firstOrNull {
            it.copy(id = 0, shulId = 0, note = null, remindBefore = null) == row
        }
        if (same != null) return answer(same.id, shul, added = false, "זה כבר שמור: $what")
        if (context.dryRun) return answer(0, shul, added = true, "הוספתי: $what")
        val at = before?.shul ?: minyanim.save(shul, emptyList()).shul
        val id = minyanim.add(at.id, row)
        changed()
        return answer(id, at, added = true, "הוספתי: $what") {
            if (before == null) minyanim.delete(at.id) else minyanim.deleteMinyan(id)
            changed()
        }
    }

    private suspend fun addShul(said: String, context: BuiltinContext): BuiltinResult {
        val there = minyanim.all().called(said)
        if (there != null) return answer(0, there.shul, added = false, "${name(there.shul)} כבר שמור.")
        val shul = Shul(name = ShulNames.bare(said), createdAt = 0, updatedAt = 0)
        val text = "הוספתי את ${name(shul)}, עוד בלי תפילות. " +
            "אפשר לומר למשל: להוסיף מנחה ${ShulNames.at(shul.name)} ב-13:15."
        if (context.dryRun) return answer(0, shul, added = true, text)
        val saved = minyanim.save(shul, emptyList()).shul
        changed()
        return answer(0, saved, added = true, text) {
            minyanim.delete(saved.id)
            changed()
        }
    }

    private fun name(shul: Shul) = "בית הכנסת ${ShulNames.bare(shul.name)}"

    private fun answer(id: Long, shul: Shul, added: Boolean, text: String, undo: (suspend () -> Unit)? = null) =
        BuiltinResult(
            data = mapOf(
                "id" to id.toString(),
                "shul" to shul.name,
                "shulId" to shul.id.toString(),
                "added" to added,
                "text" to text,
            ),
            undo = undo,
        )

    private companion object {
        val WEEKDAYS = (1..5).toSet()

        /** What is said of a prayer, and not of the synagogue alone. */
        val PRAYER = listOf("prayer", "time", "zman", "days", "day")
    }
}

/**
 * `minyanim.remind { prayer, shul, before, off }`: a reminder before every one of the saved prayers, each time it comes: of
 * `prayer`, of `shul` (a synagogue or a neighborhood), or of all. `before` is how long before it, a quarter of an hour without one; `off` stops them.
 *
 * → `count` (how many prayers), and `text` ("אזכיר רבע שעה לפני כל מנחה באוהל משה."). When none is saved `count` is 0 and
 * `text` says so. Undo puts back what each had.
 */
class MinyanimRemind(private val minyanim: MinyanimRepository, private val changed: suspend () -> Unit) : Builtin {
    override val id = "minyanim.remind"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val prayer = Args.string(args, "prayer")?.let { Prayer.of(it) ?: return BuiltinResult.fail("unknown prayer") }
        val said = Args.string(args, "shul")
        val off = args["off"]?.toString() == "true"
        val before = minutes(args, "before").takeIf { it > 0 } ?: DEFAULT_MINUTES
        val all = minyanim.all()
        val of = (if (said == null) all else all.at(said)).flatMap { it.minyanim }
            .filter { prayer == null || it.prayer == prayer.id }
        val where = said?.let { " " + all.whereIs(it) }.orEmpty()
        val what = if (prayer == null) "מניין" else prayer.label
        if (of.isEmpty()) {
            val none = when {
                all.isEmpty() -> "עוד לא שמורים מניינים."
                prayer == null -> "לא שמורה תפילה$where."
                else -> "לא שמורה תפילת $what$where."
            }
            return BuiltinResult(data = mapOf("count" to 0L, "nothing" to true, "text" to none))
        }
        val text = if (off) {
            "ביטלתי את התזכורות לפני כל $what$where."
        } else {
            "אזכיר ${HebrewText.duration(before * 60L)} לפני כל $what$where. בשבת ובחג לא תהיה תזכורת."
        }
        val data = mapOf("count" to of.size.toLong(), "text" to text)
        if (context.dryRun) return BuiltinResult(data = data)
        minyanim.remind(of.associate { it.id to before.takeUnless { off } })
        changed()
        return BuiltinResult(
            data = data,
            undo = {
                minyanim.remind(of.associate { it.id to it.remindBefore })
                changed()
            },
        )
    }

    companion object {
        const val DEFAULT_MINUTES = 15
    }
}

/** The duration [name], in whole minutes; 0 without one. */
internal fun minutes(args: Map<String, Any?>, name: String): Int {
    val value = args[name] ?: return 0
    val element = if (value is Number) JsonPrimitive(value) else JsonPrimitive(value.toString().trim())
    return ((ParamValues.parseDurationSeconds(element) ?: 0L) / 60).toInt()
}
