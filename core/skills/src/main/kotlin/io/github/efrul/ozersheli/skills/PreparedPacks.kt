package io.github.efrul.ozersheli.skills

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement

/**
 * The packs that come with the app, made ready when it is built (ADR-0022). Reading a `pack.yaml` and checking it
 * against the schema took about a third of the time the engine needs to start, at every start of the app's process, for
 * files that change only with a new build. So the build does both, and the APK has JSON that is decoded straight into a
 * [Pack].
 *
 * Prepared JSON is written and read by the same version of the code: it is no exchange format. It keeps the order of
 * the source, as a [Pack] does (a tool asks for its missing params in their order), while the `pack.json` of an
 * `.ozpack` is canonical, with sorted keys ([CanonicalJson]).
 */
object PreparedPacks {
    /**
     * The manifest [yaml] as prepared JSON. Throws [IllegalArgumentException] when the pack does not load, or would not
     * be the same pack when it is read back.
     */
    fun prepare(yaml: String): String {
        val parsed = PackLoader.parsePack(yaml, json = false)
        val pack = requireNotNull(parsed.pack) { parsed.issues.joinToString("; ") { "${it.path}: ${it.message}" } }
        val json = encode(checkNotNull(parsed.decodable))
        // The text says more than equality: it has the order of the maps too.
        require(read(json).toString() == pack.toString()) { "the prepared pack is not the same as its source" }
        return json
    }

    /** Reads prepared JSON. Throws [SerializationException] when it is anything else. */
    fun read(json: String): Pack = PackJson.decodeFromString(Pack.serializer(), json)

    /** The YAML document [yaml] (the categories, a lexicon file) as JSON, in the same order. */
    fun toJson(yaml: String): String = encode(SourceTrees.parseYaml(yaml).root)

    private fun encode(tree: JsonElement): String = PackJson.encodeToString(JsonElement.serializer(), tree)
}
