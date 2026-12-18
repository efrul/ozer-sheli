package io.github.efrul.ozersheli.builtins

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.File

/**
 * The `engine-builtin` rule of `ozer validate` checks builtin ids, not the values a builtin's argument takes. A pack
 * whose `zman` list offers a zman that `zmanim.get` learned in a later version would be offered to older apps, where
 * asking for it fails. This checks the official packs that list zmanim (`core.automation` has a copy of
 * `core.hebcal`'s list for `trigger.zmanim`): every zman they list exists, and their `engine` range starts at the
 * version that has all of them ([Zman.since]).
 */
class ZmanimPackTest {
    @ParameterizedTest
    @ValueSource(strings = ["core.hebcal", "core.automation"])
    fun `a pack lists only zmanim the engine it declares knows`(id: String) {
        val pack = File("../../skills/$id/pack.yaml").readLines()
        val engine = pack.firstNotNullOf { Regex("""^engine:\s*">=\s*(\d+)\.(\d+)""").find(it) }
            .let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
        val ids = zmanIds(pack)
        assertTrue(ids.isNotEmpty(), "no zman list in $id")
        for (zmanId in ids) {
            val zman = Zman.entries.firstOrNull { it.id == zmanId }
            assertTrue(zman != null, "$id lists '$zmanId', which zmanim.get does not know")
            val (major, minor) = zman!!.since.split('.').map { it.toInt() }
            assertTrue(
                compareValues(engine.first, major).let { if (it != 0) it > 0 else engine.second >= minor },
                "'$zmanId' is in zmanim.get since ${zman.since}, but $id declares engine >=${engine.first}.${engine.second}",
            )
        }
    }

    /** The ids of the pack's `zman` list: the `- id:` lines after `  zman:`, up to the next list. */
    private fun zmanIds(pack: List<String>): List<String> {
        val start = pack.indexOfFirst { it == "  zman:" }
        if (start < 0) return emptyList()
        return pack.drop(start + 1)
            .takeWhile { it.startsWith("    ") || it.isBlank() || it.trimStart().startsWith("#") }
            .mapNotNull { Regex("""^\s+- id:\s*(\w+)""").find(it)?.groupValues?.get(1) }
    }
}
