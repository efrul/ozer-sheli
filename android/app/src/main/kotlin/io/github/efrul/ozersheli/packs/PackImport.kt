package io.github.efrul.ozersheli.packs

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlList
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNode
import com.charleskorn.kaml.YamlNull
import com.charleskorn.kaml.YamlScalar
import com.charleskorn.kaml.YamlTaggedNode
import io.github.efrul.ozersheli.skills.PackPatterns
import io.github.efrul.ozersheli.skills.PackValidator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.zip.ZipInputStream

/** How the pack arrived (docs/platform/updates.md §8): an `.ozpack` zip, or a bare manifest. */
enum class PackFormat(val manifestName: String) {
    OZPACK("pack.json"),
    JSON("pack.json"),
    YAML("pack.yaml"),
}

data class ToolSummary(
    val id: String,
    val name: String?,
    val builtin: String?,
    val runsIntent: Boolean,
    /** Apps the tool reads data from through `app.query` (docs/skills-system/app-query.md). */
    val queries: List<String> = emptyList(),
    /** Content providers the tool reads through `content.query`, by authority. */
    val providers: List<String> = emptyList(),
    /** The `<package>/<class>` its intent goes to, when it names one (`run.intent.component`). */
    val component: String? = null,
    /** Its first example: a sentence to say. A trigger's or a condition's is part of an automation, and not one. */
    val example: String? = null,
)

/** What the import review shows (docs/design/screens.md §8): what the pack adds and what it may do. */
data class PackSummary(
    val id: String,
    val version: String,
    val name: String,
    val description: String?,
    val author: String?,
    val tools: List<ToolSummary>,
    val permissions: List<String>,
    val overrides: List<String>,
) {
    val builtins: List<String> get() = tools.mapNotNull { it.builtin }.distinct().sorted()
    val queriedApps: List<String> get() = tools.flatMap { it.queries }.distinct().sorted()
    val providers: List<String> get() = tools.flatMap { it.providers }.distinct().sorted()
    val components: List<String> get() = tools.mapNotNull { it.component }.distinct().sorted()
    val intentTools: Int get() = tools.count { it.runsIntent }
}

/** A read and checked pack, ready for review. [manifest] is `pack.json` or `pack.yaml` exactly as received. */
class PackCandidate(
    val summary: PackSummary,
    val format: PackFormat,
    val manifest: ByteArray,
    val signature: ByteArray?,
    val status: SignatureStatus,
) {
    /**
     * Uses a reserved `core.*` id without a signature this build verified. Those ids belong to the project's own packs
     * (pack-format.md §2), so an import may use one only as a signed update of a built-in pack.
     */
    val claimsReservedId: Boolean
        get() = PackValidator.isReservedId(summary.id) && status != SignatureStatus.VERIFIED

    /** False for a signature that does not match, and for [claimsReservedId]: neither is ever installed. */
    val installable: Boolean get() = status != SignatureStatus.INVALID && !claimsReservedId
}

class PackImportException(val reason: Reason, message: String) : IOException(message) {
    enum class Reason {
        TOO_LARGE,
        NOT_A_PACK,
        BAD_MANIFEST,

        /** An `.ozmodel` (a zip with `manifest.json`): a model, which this version cannot import yet. */
        MODEL,
    }
}

/**
 * Reads a file the user picked, opened with the app, or shared to it: `.ozpack` (zip with `pack.json` and, for official
 * packs, `SIGNATURE`), `pack.json` or `pack.yaml`. The kind is told from the content, not the name, because
 * `content://` names may have no extension (docs/platform/updates.md §8). The pack updater reads `.ozpack` downloads
 * the same way.
 * Only the manifest is read here; full validation (schema, engine range, conflicts) is core:skills' job when the
 * engine loads the pack.
 */
class PackReader(private val verifier: PackVerifier) {
    fun read(bytes: ByteArray): PackCandidate {
        if (bytes.size >
            MAX_FILE_BYTES
        ) {
            throw PackImportException(PackImportException.Reason.TOO_LARGE, "file too large")
        }
        return when {
            bytes.isZip() -> readZip(bytes)

            bytes.firstNonSpace() == '{'.code -> {
                val summary = summarize(parseJson(bytes))
                PackCandidate(summary, PackFormat.JSON, bytes, null, SignatureStatus.UNSIGNED)
            }

            else -> {
                val summary = summarize(parseYaml(bytes))
                PackCandidate(summary, PackFormat.YAML, bytes, null, SignatureStatus.UNSIGNED)
            }
        }
    }

    private fun readZip(bytes: ByteArray): PackCandidate {
        val entries = mutableMapOf<String, ByteArray>()
        var modelManifest = false
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var count = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (++count > MAX_ENTRIES) throw notAPack("too many entries")
                    val name = entry.name.removePrefix("./")
                    val depth = name.count { it == '/' }
                    val base = name.substringAfterLast('/')
                    if (!entry.isDirectory && depth <= 1 && base in WANTED) {
                        entries.putIfAbsent(name, zip.readCapped())
                    }
                    if (!entry.isDirectory && depth <= 1 && base == MODEL_MANIFEST) modelManifest = true
                }
            }
        } catch (e: PackImportException) {
            throw e
        } catch (e: IOException) {
            throw notAPack("unreadable zip: ${e.message}")
        } catch (e: IllegalArgumentException) {
            throw notAPack("unreadable zip: ${e.message}") // e.g. malformed entry names
        }
        // pack.json at the root, or inside the one folder the zip was made from. Any zip can be opened with the app
        // or shared to it, so a zip without one is "not a pack" rather than a broken pack.
        val manifestPath = entries.keys.filter { it.substringAfterLast('/') == "pack.json" }.minByOrNull { it.length }
            ?: throw if (modelManifest) {
                PackImportException(PackImportException.Reason.MODEL, "an .ozmodel, not a pack")
            } else {
                notAPack("no pack.json in the zip")
            }
        val folder = manifestPath.substringBeforeLast('/', missingDelimiterValue = "")
        val signaturePath = if (folder.isEmpty()) "SIGNATURE" else "$folder/SIGNATURE"
        val manifest = entries.getValue(manifestPath)
        val signature = entries[signaturePath]
        val summary = summarize(parseJson(manifest))
        return PackCandidate(summary, PackFormat.OZPACK, manifest, signature, verifier.check(manifest, signature))
    }

    private fun ZipInputStream.readCapped(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() >
                MAX_ENTRY_BYTES
            ) {
                throw PackImportException(PackImportException.Reason.TOO_LARGE, "entry too large")
            }
        }
        return out.toByteArray()
    }

    companion object {
        const val MAX_FILE_BYTES = 8 * 1024 * 1024
        private const val MAX_ENTRY_BYTES = 4 * 1024 * 1024
        private const val MAX_ENTRIES = 2_000
        private val WANTED = setOf("pack.json", "SIGNATURE")

        /** The manifest of an `.ozmodel` (docs/nlu/stage2-model.md §5), told apart so the user hears what it is. */
        private const val MODEL_MANIFEST = "manifest.json"

        /** Pack ids are also folder names in the store, so this pattern (pack-format.md §2) keeps them path-safe. */
        val ID_PATTERN = Regex("""[a-z0-9]+(\.[a-z0-9_-]+)+""")
        private val VERSION_PATTERN = Regex("""\d+\.\d+\.\d+(?:[-+][0-9A-Za-z.+-]+)?""")
        private const val MAX_ID_LENGTH = 100
        private val json = Json { ignoreUnknownKeys = true }

        private fun notAPack(message: String) = PackImportException(PackImportException.Reason.NOT_A_PACK, message)

        private fun ByteArray.isZip() = size >= 4 && this[0] == 'P'.code.toByte() && this[1] == 'K'.code.toByte() &&
            this[2] == 3.toByte() && this[3] == 4.toByte()

        private fun ByteArray.firstNonSpace(): Int {
            var i = if (size >= 3 && this[0] == 0xEF.toByte() && this[1] == 0xBB.toByte() &&
                this[2] == 0xBF.toByte()
            ) {
                3
            } else {
                0
            }
            while (i < size && this[i].toInt().toChar().isWhitespace()) i++
            return if (i < size) this[i].toInt() else -1
        }

        private fun parseJson(bytes: ByteArray): JsonObject = try {
            json.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as? JsonObject
        } catch (e: IllegalArgumentException) {
            throw PackImportException(PackImportException.Reason.NOT_A_PACK, "not JSON: ${e.message}")
        } ?: throw PackImportException(PackImportException.Reason.NOT_A_PACK, "JSON root is not an object")

        private fun parseYaml(bytes: ByteArray): JsonObject {
            val node = try {
                Yaml.default.parseToYamlNode(bytes.toString(Charsets.UTF_8))
            } catch (e: Exception) {
                // kaml throws its own YamlException subtypes (and IllegalStateException for odd input).
                throw PackImportException(PackImportException.Reason.NOT_A_PACK, "not YAML: ${e.message}")
            }
            return node.toJson() as? JsonObject
                ?: throw PackImportException(PackImportException.Reason.NOT_A_PACK, "YAML root is not a map")
        }

        private fun YamlNode.toJson(): JsonElement = when (this) {
            is YamlMap -> JsonObject(entries.entries.associate { (key, value) -> key.content to value.toJson() })
            is YamlList -> JsonArray(items.map { it.toJson() })
            is YamlScalar -> JsonPrimitive(content)
            is YamlNull -> JsonNull
            is YamlTaggedNode -> innerNode.toJson()
        }

        /** The argument [name] of every call to [builtin] in the tool, as `run.builtin` or as a step. */
        private fun argsOf(run: JsonObject?, builtin: String, name: String): List<String> {
            if (run == null) return emptyList()
            val direct = if (run.string("builtin") == builtin) (run["args"] as? JsonObject)?.string(name) else null
            val steps = (run["steps"] as? JsonArray).orEmpty().mapNotNull { element ->
                val step = element as? JsonObject ?: return@mapNotNull null
                if (step.string("call") == builtin) (step["args"] as? JsonObject)?.string(name) else null
            }
            return listOfNotNull(direct) + steps
        }

        /** The review's facts from the manifest; throws [PackImportException] when it is not an ozer-pack manifest. */
        fun summarize(root: JsonObject): PackSummary {
            fun bad(message: String) = PackImportException(PackImportException.Reason.BAD_MANIFEST, message)
            val format = root.string("format") ?: throw bad("no format")
            if (!format.startsWith("ozer-pack/")) throw bad("format is $format, not ozer-pack")
            val id = root.string("id")?.takeIf { it.length <= MAX_ID_LENGTH && ID_PATTERN.matches(it) }
                ?: throw bad("missing or invalid id")
            val version = root.string("version")?.takeIf { VERSION_PATTERN.matches(it) }
                ?: throw bad("missing or invalid version")
            val tools = (root["tools"] as? JsonArray).orEmpty().mapNotNull { element ->
                val tool = element as? JsonObject ?: return@mapNotNull null
                val toolId = tool.string("id") ?: return@mapNotNull null
                val run = tool["run"] as? JsonObject
                ToolSummary(
                    id = toolId,
                    name = tool.localized("name"),
                    builtin = run?.string("builtin"),
                    runsIntent = run?.get("intent") != null,
                    queries = argsOf(run, "app.query", "app"),
                    providers = argsOf(run, "content.query", "uri").mapNotNull(PackPatterns::contentAuthority),
                    component = (run?.get("intent") as? JsonObject)?.string("component"),
                    example = tool.firstExample(),
                )
            }
            if (tools.isEmpty()) throw bad("no tools")
            return PackSummary(
                id = id,
                version = version,
                name = root.localized("name") ?: id,
                description = root.localized("description"),
                author = root.string("author"),
                tools = tools,
                permissions = root.strings("permissions"),
                overrides = root.strings("overrides"),
            )
        }

        /** An example is a sentence, or a map with the sentence as its `text`. */
        private fun JsonObject.firstExample(): String? {
            if (string("kind") in NOT_REQUESTS) return null
            return when (val first = (this["examples"] as? JsonArray)?.firstOrNull()) {
                is JsonPrimitive -> first.contentOrNull?.trim()
                is JsonObject -> first.string("text")
                else -> null
            }?.takeIf { it.isNotEmpty() }
        }

        private val NOT_REQUESTS = setOf("trigger", "condition")

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()

        private fun JsonObject.strings(key: String): List<String> =
            (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }

        /** `{ he: "…", en: "…" }` → Hebrew first; a plain string is accepted too. */
        private fun JsonObject.localized(key: String): String? = when (val value = this[key]) {
            is JsonObject -> value.string("he") ?: value.string("en")
            is JsonPrimitive -> value.contentOrNull?.trim()
            else -> null
        }?.takeIf { it.isNotEmpty() }
    }
}
