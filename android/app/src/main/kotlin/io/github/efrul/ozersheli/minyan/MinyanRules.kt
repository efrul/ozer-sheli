package io.github.efrul.ozersheli.minyan

import io.github.efrul.ozersheli.builtins.MinyanRule
import io.github.efrul.ozersheli.builtins.Prayer
import io.github.efrul.ozersheli.builtins.ShulNames
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.model.ShulWithMinyanim
import io.github.efrul.ozersheli.skills.KnownKind
import io.github.efrul.ozersheli.skills.KnownName
import java.time.LocalTime

/** The prayer as the core works with it; null for one that it does not know, which a newer version may have saved. */
fun Minyan.rule(shul: Shul): MinyanRule? {
    val prayer = Prayer.of(prayer) ?: return null
    if (minute == null && zman == null) return null
    return MinyanRule(
        id = id,
        shulId = shul.id,
        shul = shul.name,
        prayer = prayer,
        days = weekdays,
        time = minute?.takeIf { it in 0 until DAY_MINUTES }?.let { LocalTime.of(it / 60, it % 60) },
        zman = zman,
        offsetMinutes = offset,
        note = note,
        remindBefore = remindBefore,
    )
}

/** All the prayers of these synagogues, for `MinyanTimes`. */
fun List<ShulWithMinyanim>.rules(): List<MinyanRule> = flatMap { of -> of.minyanim.mapNotNull { it.rule(of.shul) } }

/** The synagogues as the packs' lists take them: "מתי מנחה באוהל משה" names one of them. */
fun List<ShulWithMinyanim>.names(): Map<KnownKind, List<KnownName>> =
    mapOf(KnownKind.SHULS to map { KnownName(it.shul.id.toString(), ShulNames.bare(it.shul.name)) })

/** The synagogue that [said] is: by its id, or by its name as it is said. */
fun List<ShulWithMinyanim>.called(said: String): ShulWithMinyanim? =
    firstOrNull { it.shul.id.toString() == said.trim() } ?: firstOrNull { ShulNames.same(it.shul.name, said) }

/** [days] as the table keeps them: "1,2,3", and empty for every day. */
internal fun daysOf(days: Set<Int>): String = if (days.size == WEEK) "" else days.sorted().joinToString(",")

private const val DAY_MINUTES = 24 * 60
private const val WEEK = 7
