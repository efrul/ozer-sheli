package io.github.efrul.ozersheli.nlu.lexicon

import com.charleskorn.kaml.YamlException
import com.charleskorn.kaml.YamlList
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNode
import com.charleskorn.kaml.YamlScalar
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import java.nio.file.Files
import java.nio.file.Path

/**
 * Spoken names of a common Android app (`nlu-data/he/apps.yaml`): "וייז" → `com.waze`.
 *
 * @property packages Android package names, the usual one first (vendor variants such as Samsung's follow).
 * @property names Hebrew and English names, as people say or type them.
 */
data class AppAlias(val id: String, val packages: List<String>, val names: List<String>)

/**
 * Loads `apps.yaml`. An app slot captures text, resolved when the tool runs against the installed apps ([find]). The CLI
 * also treats every app here as installed ([io.github.efrul.ozersheli.nlu.InstalledApps]), so that a template that is
 * only `{app}` can be tested (docs/nlu/stage1-rules.md §2.3).
 */
object AppAliases {
    /** Parses apps.yaml (`apps: [{ id, packages: [..], he: [..], en: [..] }]`), or the same as JSON. */
    fun parse(text: String): List<AppAlias> = try {
        YamlSource.parse(text, ::aliases)
    } catch (e: YamlException) {
        throw IllegalArgumentException("invalid apps YAML: ${e.message}", e)
    }

    private fun aliases(root: YamlNode): List<AppAlias> {
        val apps = (root as? YamlMap)?.get<YamlNode>("apps") as? YamlList
            ?: throw IllegalArgumentException("apps.yaml must have an 'apps' list")
        return apps.items.map { node ->
            val map = node as? YamlMap ?: throw IllegalArgumentException("an app entry must be a map")
            val id = map.get<YamlScalar>("id")?.content ?: throw IllegalArgumentException("an app entry needs an 'id'")
            AppAlias(
                id = id,
                packages = strings(map.get("packages")),
                names = (strings(map.get("he")) + strings(map.get("en"))).distinct(),
            )
        }
    }

    /** Reads an apps.yaml file. */
    fun load(file: Path): List<AppAlias> = parse(Files.readString(file))

    /** The app whose name matches [spoken] (normalized, final letters folded, an article or ל/ב dropped), or null. */
    fun find(aliases: List<AppAlias>, spoken: String): AppAlias? {
        val key = keyOf(spoken)
        if (key.isEmpty()) return null
        val stripped = if (key.length > 3 && key[0] in "הלב") key.substring(1) else null
        return aliases.firstOrNull { a -> a.names.any { keyOf(it) == key } }
            ?: stripped?.let { s -> aliases.firstOrNull { a -> a.names.any { keyOf(it) == s } } }
    }

    private fun keyOf(text: String): String =
        HebrewNormalizer.normalize(text).text.split(' ').filter { it.isNotEmpty() }.joinToString(" ") {
            HebrewNormalizer.key(it)
        }

    private fun strings(node: YamlNode?): List<String> = when (node) {
        is YamlList -> node.items.mapNotNull { (it as? YamlScalar)?.content }
        is YamlScalar -> listOf(node.content)
        else -> emptyList()
    }
}
