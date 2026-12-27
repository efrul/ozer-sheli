package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.PreparedPacks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.appendText
import kotlin.io.path.name
import kotlin.io.path.readText

/** The files the app's build writes from the repository's packs and lexicon. */
class PrepareAssetsTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `the app gets every pack and every word the CLI reads`() {
        val root = Path.of("../..")
        PrepareAssets.prepare(root.resolve("skills"), root.resolve("nlu-data/he"), dir)
        val sources = PackLoader.discover(root.resolve("skills"))
        assertTrue(sources.size >= 29, "packs: ${sources.size}")
        for (source in sources) {
            val prepared = PreparedPacks.read(dir.resolve("packs/${source.name}/pack.json").readText())
            assertEquals("${PackLoader.load(source).pack}", "$prepared")
        }
        val lexicon = LexiconYaml.FILES.fold(Lexicon()) { merged, file ->
            merged.merge(LexiconYaml.parse(dir.resolve("nlu/he/${file.replace(".yaml", ".json")}").readText()))
        }
        assertEquals("${LexiconYaml.loadDir(root.resolve("nlu-data/he"))}", "$lexicon")
    }

    @Test
    fun `the app gets the requests of the benchmark, each with what it is for`() {
        PrepareAssets.check(Path.of("../..").resolve("nlu-data/benchmark/he"), dir)
        val lines = dir.resolve("nlu/check.tsv").readText().lines().map { it.split("\t") }
        assertTrue(lines.size > 500 && lines.all { it.size == 2 && it[0].isNotBlank() }, "lines: ${lines.size}")
        assertTrue(listOf("תפתח וייז", "apps.open") in lines)
        assertTrue(lines.any { it[1].isEmpty() } && lines.any { it[1].startsWith("+") && "," in it[1] })
    }

    @Test
    fun `a pack that does not load stops the build and is named`() {
        val repo = Fixtures.repo(dir.resolve("repo"))
        val pack = repo.resolve("skills/core.sample/pack.yaml")
        pack.appendText("\nno_such_key: 1\n")
        val error = assertThrows(IllegalStateException::class.java) {
            PrepareAssets.prepare(repo.resolve("skills"), repo.resolve("nlu-data/he"), dir.resolve("out"))
        }
        assertTrue(error.message!!.startsWith("$pack: ") && "no_such_key" in error.message!!, error.message)
    }
}
