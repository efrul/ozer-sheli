package io.github.efrul.ozersheli.minyan

import io.github.efrul.ozersheli.builtins.MinyanRule
import io.github.efrul.ozersheli.builtins.Minyanim
import io.github.efrul.ozersheli.builtins.Prayer
import io.github.efrul.ozersheli.builtins.ShulNames
import io.github.efrul.ozersheli.builtins.ShulPosition
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.model.ShulWithMinyanim
import io.github.efrul.ozersheli.data.repo.MinyanimRepository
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
        area = shul.area,
        position = shul.latitude?.let { latitude -> shul.longitude?.let { ShulPosition(latitude, it) } },
    )
}

/** All the prayers of these synagogues, for `MinyanTimes`. */
fun List<ShulWithMinyanim>.rules(): List<MinyanRule> = flatMap { of -> of.minyanim.mapNotNull { it.rule(of.shul) } }

/** What the user saved, for the core. A synagogue with no prayers yet has a name too. */
class SavedMinyanim(private val saved: MinyanimRepository) : Minyanim {
    override suspend fun all() = saved.all().rules()

    override suspend fun name(id: String) = saved.all().firstOrNull { it.shul.id.toString() == id }?.shul?.name
}

/**
 * The synagogues as the packs' lists take them: "מתי מנחה באוהל משה" names one of them, and "מתי מנחה בגבעת הזית" the
 * neighborhood of some. A neighborhood is its own id, and a synagogue of the same name goes before it.
 */
fun List<ShulWithMinyanim>.names(): Map<KnownKind, List<KnownName>> {
    val areas = mapNotNull { it.shul.area }.filter { area -> none { ShulNames.same(it.shul.name, area) } }.distinct()
    return mapOf(
        KnownKind.SHULS to map { KnownName(it.shul.id.toString(), ShulNames.bare(it.shul.name)) } +
            areas.map { KnownName(it, it) },
    )
}

/** The synagogue that [said] is: by its id, or by its name as it is said. */
fun List<ShulWithMinyanim>.called(said: String): ShulWithMinyanim? =
    firstOrNull { it.shul.id.toString() == said.trim() } ?: firstOrNull { ShulNames.same(it.shul.name, said) }

/** The synagogue that [said] is ([called]), or else those of the neighborhood [said]; empty when it is neither. */
fun List<ShulWithMinyanim>.at(said: String): List<ShulWithMinyanim> = called(said)?.let(::listOf)
    ?: filter { of -> of.shul.area?.let { ShulNames.same(it, said) } == true }

/** "באוהל משה", or "בגבעת הזית" when [said] is a neighborhood: where [at] found. */
internal fun List<ShulWithMinyanim>.whereIs(said: String): String = called(said)?.let { ShulNames.at(it.shul.name) }
    ?: at(said).firstOrNull()?.shul?.area?.let(ShulNames::inArea) ?: ShulNames.at(said)

/** What a map app looks for to get to it: the address as it was written, or else where it was saved; null without both. */
val Shul.destination: String?
    get() = address?.ifBlank { null } ?: latitude?.let { latitude -> longitude?.let { "$latitude,$it" } }

/** [days] as the table keeps them: "1,2,3", and empty for every day. */
internal fun daysOf(days: Set<Int>): String = if (days.size == WEEK) "" else days.sorted().joinToString(",")

private const val DAY_MINUTES = 24 * 60
private const val WEEK = 7
