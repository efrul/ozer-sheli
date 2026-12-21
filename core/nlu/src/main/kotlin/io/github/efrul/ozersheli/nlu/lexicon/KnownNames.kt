package io.github.efrul.ozersheli.nlu.lexicon

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlException
import com.charleskorn.kaml.YamlList
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlScalar
import io.github.efrul.ozersheli.nlu.InstalledApps
import java.nio.file.Files
import java.nio.file.Path

/**
 * Names the CLI treats as known on the device (`nlu-data/he/known.yaml`), by kind ([io.github.efrul.ozersheli.nlu.Known]):
 * `automations: [בוקר טוב, …]`. On the phone the app gives the real ones; here they let `ozer test` and `ozer bench`
 * check a `known:` param (U64, docs/nlu/stage1-rules.md §2.3).
 */
object KnownNames {
    /** Parses known.yaml: each top-level key is a kind, with a list of names. */
    fun parse(text: String): Map<String, InstalledApps> {
        val root = try {
            Yaml.default.parseToYamlNode(text)
        } catch (e: YamlException) {
            throw IllegalArgumentException("invalid known names YAML: ${e.message}", e)
        }
        val map = root as? YamlMap ?: throw IllegalArgumentException("known.yaml must be a map of kind → names")
        return map.entries.entries.associate { (key, value) ->
            val names = (value as? YamlList)?.items?.map {
                (it as? YamlScalar)?.content ?: throw IllegalArgumentException("a name must be text")
            } ?: throw IllegalArgumentException("'${key.content}' must be a list of names")
            key.content to InstalledApps(names)
        }
    }

    fun load(file: Path): Map<String, InstalledApps> = parse(Files.readString(file))
}
