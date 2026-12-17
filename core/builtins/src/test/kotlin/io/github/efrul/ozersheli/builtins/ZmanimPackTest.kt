package io.github.efrul.ozersheli.builtins

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The `engine-builtin` rule of `ozer validate` checks builtin ids, not the values a builtin's argument takes. A pack
 * whose `zman` list offers a zman that `zmanim.get` learned in a later version would be offered to older apps, where
 * asking for it fails. This checks the official pack: every zman it lists exists, and its `engine` range starts at
 * the version that has all of them ([Zman.since]).
 */
class ZmanimPackTest {
    private val pack = File("../../skills/core.hebcal/pack.yaml").readLines()

    @Test
    fun `core hebcal lists only zmanim the engine it declares knows`() {
        val engine = pack.firstNotNullOf { Regex("""^engine:\s*">=\s*(\d+)\.(\d+)""").find(it) }
            .let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
        val ids = zmanIds()
        assertTrue(ids.isNotEmpty(), "no zman list in the pack")
        for (id in ids) {
            val zman = Zman.entries.firstOrNull { it.id == id }
            assertTrue(zman != null, "the pack lists '$id', which zmanim.get does not know")
            val (major, minor) = zman!!.since.split('.').map { it.toInt() }
            assertTrue(
                compareValues(engine.first, major).let { if (it != 0) it > 0 else engine.second >= minor },
                "'$id' is in zmanim.get since ${zman.since}, but the pack declares engine >=${engine.first}.${engine.second}",
            )
        }
    }

    /** The ids of the pack's `zman` list: the `- id:` lines after `  zman:`, up to the next list. */
    private fun zmanIds(): List<String> {
        val start = pack.indexOfFirst { it == "  zman:" }
        if (start < 0) return emptyList()
        return pack.drop(start + 1)
            .takeWhile { it.startsWith("    ") }
            .mapNotNull { Regex("""^\s+- id:\s*(\w+)""").find(it)?.groupValues?.get(1) }
    }
}
