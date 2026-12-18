package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.skills.EngineVersion
import io.github.efrul.ozersheli.skills.SemVer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The catalog's `since` against docs/skills-system/builtins.md: the "גרסה" column is what pack authors and the
 * ozer-pack-author checker read, and `since` is what `ozer validate` checks a pack's `engine` against (rule
 * engine-builtin). When they disagree, a pack can be offered to apps that cannot run it.
 */
class BuiltinCatalogTest {
    /** Each builtin id in the doc's tables, with the version in the row's last column. */
    private fun documentedVersions(): Map<String, String> {
        val doc = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "docs/skills-system/builtins.md") }
            .first { it.isFile }
        val id = Regex("""`([a-z_]+(?:\.[a-z_]+)+)`""")
        return doc.readLines()
            .filter { it.startsWith("| `") }
            .flatMap { row ->
                val cells = row.trim().trim('|').split('|').map { it.trim() }
                id.findAll(cells.first()).map { it.groupValues[1] to cells.last() }.toList()
            }.toMap()
    }

    @Test
    fun `the catalog and builtins md agree on when each builtin came`() {
        val documented = documentedVersions()
        for (spec in BuiltinCatalog.PURE + BuiltinCatalog.PLATFORM) {
            assertEquals(documented[spec.id], spec.since, "${spec.id}: since in BuiltinCatalog vs builtins.md")
        }
        for (id in listOf("ringer.set", "dnd.set", "brightness.set")) {
            assertEquals("0.2", PureBuiltins.catalog.getValue(id).since, id)
        }
    }

    @Test
    fun `no builtin comes from a version that is not out yet`() {
        val engine = EngineVersion.semVer.release
        for (spec in PureBuiltins.catalog.values) {
            assertTrue(spec.sinceVersion <= engine, "${spec.id} has since ${spec.since}, but VERSION is $engine")
        }
    }

    @Test
    fun `the automation builtins stay out of the catalog until their version`() {
        val automation = setOf(
            "trigger.time.at",
            "trigger.zmanim",
            "condition.time.between",
            "condition.weekday",
            "condition.is_shabbat",
        )
        val specs = BuiltinCatalog.PURE.filter { it.id in automation }
        assertEquals(automation, specs.map { it.id }.toSet())
        for (spec in specs) {
            assertEquals("0.4", spec.since, spec.id)
            assertFalse(BuiltinCatalog.isReleased(spec, SemVer(0, 3, 0)), spec.id)
            assertTrue(BuiltinCatalog.isReleased(spec, SemVer(0, 4, 0)), spec.id)
            // In the catalog, and so callable from packs, once VERSION is 0.4.0; the code is there before.
            assertEquals(BuiltinCatalog.isReleased(spec), spec.id in PureBuiltins.catalog, spec.id)
            assertEquals(spec.id in PureBuiltins.catalog, PureBuiltins.all().any { it.id == spec.id }, spec.id)
        }
    }
}
