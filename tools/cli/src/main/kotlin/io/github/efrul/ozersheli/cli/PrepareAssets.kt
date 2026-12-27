package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.lexicon.AppAliases
import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import io.github.efrul.ozersheli.skills.CategoriesLoader
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.PreparedPacks
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Writes the packs, the categories and the Hebrew lexicon as JSON, which the app reads at every start (ADR-0022):
 *
 *     skills/<id>/pack.yaml  → packs/<id>/pack.json
 *     skills/categories.yaml → packs/categories.json
 *     nlu-data/he/<x>.yaml   → nlu/he/<x>.json
 *     nlu-data/benchmark/he  → nlu/check.tsv
 *
 * Each of the first three is read back and compared with its source, so a difference stops the build and never reaches a phone. The
 * app's build runs this (prepareOzerAssets in android/app/build.gradle.kts); it is no command of `ozer`.
 */
object PrepareAssets {
    /** `<skills> <nlu-data/he> <nlu-data/benchmark/he> <output directory>` */
    @JvmStatic
    fun main(args: Array<String>) {
        val (skills, lexicon, benchmark, out) = args.map(Path::of)
        prepare(skills, lexicon, out)
        check(benchmark, out)
    }

    /**
     * The requests of the benchmark for "בדיקת ההבנה" in the app, one in a line: `text`, a tab, and the tool that it is
     * for. That is empty for a request that no tool does, and for one of several parts it is "+" and the tools of its
     * steps with commas between them.
     */
    fun check(benchmark: Path, out: Path) {
        val lines = BenchData.load(benchmark).filterNot { it.isFuture }.map { case ->
            val meant = case.plan?.steps?.joinToString(",", prefix = "+") ?: case.tool.orEmpty()
            "${case.text}\t$meant"
        }
        out.resolve("nlu").createDirectories().resolve("check.tsv").writeText(lines.joinToString("\n"))
    }

    /** Throws [IllegalStateException], naming the file, when one cannot be read or would change on the way. */
    fun prepare(skills: Path, lexicon: Path, out: Path) {
        val packs = out.resolve("packs")
        for (dir in skills.listDirectoryEntries()) {
            val source = dir.resolve(PackLoader.PACK_YAML)
            if (source.isRegularFile()) write(source, packs.resolve(dir.name), PreparedPacks::prepare)
        }
        write(skills.resolve("categories.yaml"), packs) { yaml ->
            PreparedPacks.toJson(yaml).also { same(categories(it, "categories.json"), categories(yaml)) }
        }
        val words = out.resolve("nlu/he")
        for (name in LexiconYaml.FILES) {
            write(lexicon.resolve(name), words) { yaml ->
                PreparedPacks.toJson(yaml).also { same(LexiconYaml.parse(it), LexiconYaml.parse(yaml)) }
            }
        }
        write(lexicon.resolve(Workspace.APPS), words) { yaml ->
            PreparedPacks.toJson(yaml).also { same(AppAliases.parse(it), AppAliases.parse(yaml)) }
        }
    }

    private fun categories(text: String, file: String = "categories.yaml") =
        CategoriesLoader.parse(text, file).let { parsed ->
            checkNotNull(parsed.tree) { parsed.issues.joinToString("; ") { it.message } }.categories
        }

    /** Compares the texts, which have the order of the maps too. */
    private fun same(prepared: Any, source: Any) =
        check("$prepared" == "$source") { "the prepared file is not the same as its source" }

    /** Writes [source], made JSON by [toJson], to [folder] under its own name. */
    private fun write(source: Path, folder: Path, toJson: (yaml: String) -> String) {
        val json = try {
            toJson(source.readText())
        } catch (e: Exception) {
            throw IllegalStateException("$source: ${e.message}", e)
        }
        folder.createDirectories().resolve("${source.nameWithoutExtension}.json").writeText(json)
    }
}
