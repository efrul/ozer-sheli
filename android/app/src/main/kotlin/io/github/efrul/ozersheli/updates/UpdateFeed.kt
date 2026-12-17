package io.github.efrul.ozersheli.updates

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * `update.json`, format `ozer-update/1` (docs/platform/updates.md §3, schemas/ozer-update.schema.json), as written by
 * tools/release/make_update_json.py. Unknown keys are read past, so a newer minor revision still parses; `models`
 * is not read at all, because there is no model installer before stage 2 (docs/nlu/stage2-model.md).
 */
@Serializable
data class UpdateFeed(
    val format: String,
    val channel: String? = null,
    val published: String? = null,
    val app: AppRelease,
    val packs: CatalogRef? = null,
) {
    /**
     * What is wrong with the values (URLs, digests, numbers); empty when the feed can be acted on. The parser only
     * checks the shape, so the documented example parses although its digests are placeholders.
     */
    fun problems(): List<String> = buildList {
        if (app.versionCode < 1) add("app.versionCode")
        if (app.minSdk < 1) add("app.minSdk")
        if (app.size < 1) add("app.size")
        if (!UpdateSources.isAllowed(app.url)) add("app.url")
        if (Digests.normalize(app.sha256) == null) add("app.sha256")
        if (app.signer != null && Digests.normalize(app.signer) == null) add("app.signer")
        if (app.notes != null && !UpdateSources.isAllowed(app.notes)) add("app.notes")
        if (SemVer.parse(app.version) == null) add("app.version")
        packs?.let {
            if (!UpdateSources.isAllowed(it.url)) add("packs.url")
            if (Digests.normalize(it.sha256) == null) add("packs.sha256")
        }
    }
}

@Serializable
data class AppRelease(
    val version: String,
    val versionCode: Long,
    val minSdk: Int,
    val url: String,
    val sha256: String,
    val size: Long,
    /** SHA-256 of the signing certificate, as apksigner prints it. Optional here, required by the schema. */
    val signer: String? = null,
    /** The release page with the release notes. */
    val notes: String? = null,
)

@Serializable
data class CatalogRef(val url: String, val sha256: String)

/** `catalog.json`, format `ozer-catalog/1` (schemas/ozer-catalog.schema.json): the packs a release offers. */
@Serializable
data class PackCatalog(val format: String, val published: String? = null, val packs: List<CatalogPack> = emptyList())

@Serializable
data class CatalogPack(
    val id: String,
    val version: String,
    val engine: String,
    val title: String,
    val category: String? = null,
    val url: String,
    val sha256: String,
    val size: Long,
    /** The `.ozpack` carries a project signature; an unsigned one installs only after the user's review. */
    val signed: Boolean = false,
) {
    /** True when the entry can be acted on: a pack-like id, SemVer, a range, an allowed URL, a digest, a size. */
    fun isUsable(): Boolean = id.matches(ID) && SemVer.parse(version) != null && EngineRange.parse(engine) != null &&
        UpdateSources.isAllowed(url) && Digests.normalize(sha256) != null && size >= 1

    private companion object {
        val ID = Regex("""[a-z0-9][a-z0-9._-]*""")
    }
}

/** Why a feed or catalog could not be read. */
class FeedException(val reason: Reason, message: String) : Exception(message) {
    enum class Reason {
        /** Not JSON, a required field is missing, or a field has the wrong type. */
        MALFORMED,

        /** Another format, or a newer major version of ours (`ozer-update/2`): this app cannot read it. */
        UNSUPPORTED_FORMAT,
    }
}

/** Reads `update.json` and `catalog.json`. Shape only: values are checked by [UpdateFeed.problems]. */
object FeedParser {
    const val UPDATE_FORMAT = "ozer-update/1"
    const val CATALOG_FORMAT = "ozer-catalog/1"

    private val json = Json { ignoreUnknownKeys = true }

    /** Throws [FeedException]. */
    fun parseUpdate(bytes: ByteArray): UpdateFeed =
        decode(bytes, UPDATE_FORMAT) { json.decodeFromJsonElement(UpdateFeed.serializer(), it) }

    /** Throws [FeedException]. */
    fun parseCatalog(bytes: ByteArray): PackCatalog =
        decode(bytes, CATALOG_FORMAT) { json.decodeFromJsonElement(PackCatalog.serializer(), it) }

    private fun <T> decode(bytes: ByteArray, format: String, read: (JsonObject) -> T): T {
        val root = try {
            json.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as? JsonObject
        } catch (e: SerializationException) {
            throw FeedException(FeedException.Reason.MALFORMED, "not JSON: ${e.message}")
        } ?: throw FeedException(FeedException.Reason.MALFORMED, "the root is not an object")
        val found = (root["format"] as? JsonPrimitive)?.contentOrNull
        if (found != format) {
            throw FeedException(FeedException.Reason.UNSUPPORTED_FORMAT, "format is $found, expected $format")
        }
        return try {
            read(root)
        } catch (e: SerializationException) {
            throw FeedException(FeedException.Reason.MALFORMED, e.message ?: "malformed")
        } catch (e: IllegalArgumentException) {
            throw FeedException(FeedException.Reason.MALFORMED, e.message ?: "malformed")
        }
    }
}

/** SHA-256 digests as lowercase hex; `AB:CD:…` (keytool) is accepted too, as make_update_json.py does. */
object Digests {
    private val HEX = Regex("""[0-9a-f]{64}""")

    fun normalize(value: String): String? = value.trim().replace(":", "").lowercase().takeIf { HEX.matches(it) }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}
