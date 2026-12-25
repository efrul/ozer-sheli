package io.github.efrul.ozersheli.skills

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.zip.ZipInputStream
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

enum class PackFileKind { DIRECTORY, YAML, JSON, OZPACK }

/**
 * Where a pack came from.
 *
 * @property location the directory, file or archive as given to the loader.
 * @property folderName name of the pack directory (the folder-name rule compares it with the pack id).
 * @property packFile the manifest file, used as the file of issues (`skills/notes/pack.yaml`).
 */
data class PackOrigin(
    val location: String,
    val kind: PackFileKind,
    val packFile: String,
    val folderName: String? = null,
)

/** A pack as read from disk or an archive, with load-time problems. [pack] is null when it could not be read. */
class LoadedPack(
    val origin: PackOrigin,
    val pack: Pack?,
    /** Canonical JSON of the manifest (the future `pack.json`), when the schema check passed. */
    val canonicalJson: String?,
    val issues: List<ValidationIssue>,
    val readme: String? = null,
    val tests: PackTests? = null,
    val testsFile: String? = null,
    /** `pack.json` exactly as stored in an `.ozpack` (signatures are over these bytes). */
    val archivedPackJson: ByteArray? = null,
    /** Decoded `SIGNATURE` of an `.ozpack`. */
    val signature: ByteArray? = null,
    /** Files of the pack directory or archive, relative, `/`-separated. */
    val files: List<String> = emptyList(),
    private val source: SourceTree? = null,
    private val testsSource: SourceTree? = null,
) {
    val id: String? get() = pack?.id

    /** The bytes a signature covers: the archived `pack.json`, or the canonical JSON computed from the source. */
    val signedBytes: ByteArray? get() = archivedPackJson ?: canonicalJson?.toByteArray(Charsets.UTF_8)

    /** 1-based line of a JSON path in the manifest, when known. */
    fun lineOf(path: String): Int? = source?.lineOf(path)

    /** 1-based line of a JSON path in `tests.yaml`, when known. */
    fun testsLineOf(path: String): Int? = testsSource?.lineOf(path)

    override fun toString(): String = "LoadedPack(${pack?.id ?: origin.location})"
}

/** A parsed manifest: the model (null on fatal problems), its canonical JSON and the problems found. */
class ParsedPack(
    val pack: Pack?,
    val canonicalJson: String?,
    val issues: List<ValidationIssue>,
    val source: SourceTree?,
    /** The tree [pack] was decoded from: checked, in the order of the source, without `x-*` keys ([PreparedPacks]). */
    internal val decodable: JsonElement? = null,
)

class ParsedTests(val tests: PackTests?, val issues: List<ValidationIssue>, val source: SourceTree?)

/** Loads packs from pack directories, single `pack.yaml`/`pack.json` files and `.ozpack` archives. */
object PackLoader {
    const val PACK_YAML = "pack.yaml"
    const val PACK_JSON = "pack.json"
    const val README = "README.md"
    const val TESTS_YAML = "tests.yaml"
    const val SIGNATURE = "SIGNATURE"
    const val OZPACK_EXTENSION = "ozpack"

    private const val MAX_ENTRIES = 2_000
    private const val MAX_ENTRY_BYTES = 8L * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 64L * 1024 * 1024

    /** Parses a manifest. [file] is used for issue locations; `.json` selects JSON, anything else YAML. */
    fun parsePack(text: String, file: String = PACK_YAML, json: Boolean = file.endsWith(".json")): ParsedPack {
        val tree =
            try {
                if (json) SourceTrees.parseJson(text) else SourceTrees.parseYaml(text)
            } catch (e: SourceFormatException) {
                return ParsedPack(
                    null,
                    null,
                    listOf(issue("schema", e.message ?: "unreadable file", "$", file, e.line)),
                    null,
                )
            }
        val checked = SchemaChecker.check(tree.root, PackSchema.pack)
        val issues = checked.issues.map {
            issue("schema", it.message, it.path, file, tree.lineOf(it.path))
        }.toMutableList()
        val canonical = checked.canonical?.let { CanonicalJson.encode(it) }
        var pack: Pack? = null
        if (checked.isDecodable) {
            try {
                pack = PackJson.decodeFromJsonElement(Pack.serializer(), checked.decodable!!)
            } catch (e: SerializationException) {
                issues +=
                    issue(
                        "schema",
                        "cannot read the pack: ${e.message?.lineSequence()?.firstOrNull()}",
                        "$",
                        file,
                        null,
                    )
            } catch (e: IllegalArgumentException) {
                issues += issue("schema", "cannot read the pack: ${e.message}", "$", file, null)
            }
        }
        val packId = pack?.id ?: (tree.root as? JsonObject)?.get("id")?.let { (it as? JsonPrimitive)?.content }
        return ParsedPack(pack, canonical, issues.map { it.copy(packId = packId) }, tree, checked.decodable)
    }

    /** Parses a `tests.yaml`. */
    fun parseTests(text: String, file: String = TESTS_YAML, packId: String? = null): ParsedTests {
        val tree =
            try {
                if (file.endsWith(".json")) SourceTrees.parseJson(text) else SourceTrees.parseYaml(text)
            } catch (e: SourceFormatException) {
                return ParsedTests(
                    null,
                    listOf(issue("tests", e.message ?: "unreadable file", "$", file, e.line, packId)),
                    null,
                )
            }
        val checked = SchemaChecker.check(tree.root, PackSchema.testsFile)
        val issues = checked.issues.map {
            issue("tests", it.message, it.path, file, tree.lineOf(it.path), packId)
        }.toMutableList()
        var tests: PackTests? = null
        if (checked.isDecodable) {
            try {
                tests = PackJson.decodeFromJsonElement(PackTests.serializer(), checked.decodable!!)
            } catch (e: SerializationException) {
                issues +=
                    issue(
                        "tests",
                        "cannot read the tests: ${e.message?.lineSequence()?.firstOrNull()}",
                        "$",
                        file,
                        null,
                        packId,
                    )
            }
        }
        return ParsedTests(tests, issues, tree)
    }

    /** Loads a pack directory, a manifest file or an `.ozpack`, chosen by what [path] is. */
    fun load(path: Path): LoadedPack = when {
        path.isDirectory() -> loadDirectory(path)

        path.extension == OZPACK_EXTENSION || path.extension == "zip" -> loadOzpack(
            Files.readAllBytes(path),
            path.toString(),
        )

        else -> loadFile(path)
    }

    /** Loads a single `pack.yaml` or `pack.json` (no README, no tests). */
    fun loadFile(file: Path): LoadedPack {
        val json = file.extension == "json"
        val parsed = parsePack(Files.readString(file), file.toString(), json)
        val origin = PackOrigin(file.toString(), if (json) PackFileKind.JSON else PackFileKind.YAML, file.toString())
        return LoadedPack(origin, parsed.pack, parsed.canonicalJson, parsed.issues, source = parsed.source)
    }

    /** Loads `<dir>/pack.yaml` (or `pack.json`) with `README.md` and `tests.yaml` when present. */
    fun loadDirectory(dir: Path): LoadedPack {
        val yamlFile = dir.resolve(PACK_YAML)
        val jsonFile = dir.resolve(PACK_JSON)
        val files = listFiles(dir)
        val manifest =
            when {
                yamlFile.isRegularFile() -> yamlFile

                jsonFile.isRegularFile() -> jsonFile

                else -> {
                    val origin =
                        PackOrigin(dir.toString(), PackFileKind.DIRECTORY, dir.resolve(PACK_YAML).toString(), dir.name)
                    val missing = issue("schema", "no $PACK_YAML or $PACK_JSON in $dir", "$", dir.toString(), null)
                    return LoadedPack(origin, null, null, listOf(missing), files = files)
                }
            }
        val parsed = parsePack(Files.readString(manifest), manifest.toString(), manifest == jsonFile)
        val issues = parsed.issues.toMutableList()
        val packId = parsed.pack?.id
        if (manifest == yamlFile && jsonFile.isRegularFile()) {
            issues +=
                issue(
                    "pack-json",
                    "$PACK_JSON next to $PACK_YAML is ignored; it is generated by `ozer pack`",
                    "$",
                    jsonFile.toString(),
                    null,
                    packId,
                    Severity.WARNING,
                )
        }
        val readme = dir.resolve(README).takeIf { it.isRegularFile() }?.let { Files.readString(it) }
        val testsPath = dir.resolve(TESTS_YAML)
        var tests: ParsedTests? = null
        if (testsPath.isRegularFile()) {
            tests = parseTests(Files.readString(testsPath), testsPath.toString(), packId)
            issues += tests.issues
        }
        val origin = PackOrigin(dir.toString(), PackFileKind.DIRECTORY, manifest.toString(), dir.name)
        return LoadedPack(
            origin = origin,
            pack = parsed.pack,
            canonicalJson = parsed.canonicalJson,
            issues = issues,
            readme = readme,
            tests = tests?.tests,
            testsFile = testsPath.toString().takeIf { tests != null },
            files = files,
            source = parsed.source,
            testsSource = tests?.source,
        )
    }

    /**
     * Loads an `.ozpack` from memory. `pack.json` is the manifest when present (it must be canonical, and must equal
     * the canonical form of `pack.yaml` when both exist); otherwise `pack.yaml` is read.
     */
    fun loadOzpack(bytes: ByteArray, name: String = "pack.$OZPACK_EXTENSION"): LoadedPack {
        val entries =
            try {
                readZip(bytes)
            } catch (e: OzpackException) {
                val origin = PackOrigin(name, PackFileKind.OZPACK, name)
                return LoadedPack(
                    origin,
                    null,
                    null,
                    listOf(issue("schema", e.message ?: "unreadable archive", "$", name, null)),
                )
            }
        val issues = mutableListOf<ValidationIssue>()
        val jsonBytes = entries[PACK_JSON]
        val yamlBytes = entries[PACK_YAML]
        val manifestName = if (jsonBytes != null) PACK_JSON else PACK_YAML
        val packFile = "$name!/$manifestName"
        val origin = PackOrigin(name, PackFileKind.OZPACK, packFile)
        if (jsonBytes == null && yamlBytes == null) {
            return LoadedPack(
                origin,
                null,
                null,
                listOf(issue("schema", "the archive has no $PACK_JSON or $PACK_YAML", "$", name, null)),
                files = entries.keys.sorted(),
            )
        }
        val parsed =
            if (jsonBytes != null) {
                parsePack(String(jsonBytes, Charsets.UTF_8), packFile, json = true)
            } else {
                parsePack(String(yamlBytes!!, Charsets.UTF_8), packFile, json = false)
            }
        issues += parsed.issues
        val packId = parsed.pack?.id
        if (jsonBytes != null) {
            val jsonText = String(jsonBytes, Charsets.UTF_8)
            if (!CanonicalJson.isCanonical(jsonText)) {
                issues +=
                    issue(
                        "pack-json",
                        "$PACK_JSON is not canonical JSON (sorted keys, no whitespace)",
                        "$",
                        packFile,
                        null,
                        packId,
                    )
            }
            if (yamlBytes != null) {
                val fromYaml = parsePack(String(yamlBytes, Charsets.UTF_8), "$name!/$PACK_YAML").canonicalJson
                if (fromYaml != null && fromYaml != CanonicalJson.canonicalize(jsonText)) {
                    issues += issue("pack-json", "$PACK_JSON does not match $PACK_YAML", "$", packFile, null, packId)
                }
            }
        } else {
            issues +=
                issue(
                    "pack-json",
                    "the archive has no $PACK_JSON; it was not made by `ozer pack`",
                    "$",
                    name,
                    null,
                    packId,
                    Severity.WARNING,
                )
        }
        var signature: ByteArray? = null
        entries[SIGNATURE]?.let { raw ->
            signature = runCatching { Base64.getDecoder().decode(String(raw, Charsets.US_ASCII).trim()) }.getOrNull()
            if (signature == null) {
                issues += issue("signature", "$SIGNATURE is not valid Base64", "$", "$name!/$SIGNATURE", null, packId)
            }
        }
        var tests: ParsedTests? = null
        entries[TESTS_YAML]?.let {
            tests = parseTests(String(it, Charsets.UTF_8), "$name!/$TESTS_YAML", packId)
            issues += tests!!.issues
        }
        return LoadedPack(
            origin = origin,
            pack = parsed.pack,
            canonicalJson = parsed.canonicalJson,
            issues = issues,
            readme = entries[README]?.let { String(it, Charsets.UTF_8) },
            tests = tests?.tests,
            testsFile = tests?.let { "$name!/$TESTS_YAML" },
            archivedPackJson = jsonBytes,
            signature = signature,
            files = entries.keys.sorted(),
            source = parsed.source,
            testsSource = tests?.source,
        )
    }

    /**
     * Finds packs under [path]: the path itself when it is a pack directory or a file, otherwise pack directories and
     * `.ozpack` files below it (up to three levels; hidden, `build` and `dist` directories are skipped).
     */
    fun discover(path: Path): List<Path> {
        if (!path.isDirectory()) return listOf(path)
        if (isPackDirectory(path)) return listOf(path)
        val found = mutableListOf<Path>()
        fun walk(dir: Path, depth: Int) {
            Files.list(dir).use { stream -> stream.sorted().toList() }.forEach { child ->
                val childName = child.name
                when {
                    childName.startsWith(".") -> Unit

                    child.isDirectory() && isPackDirectory(child) -> found.add(child)

                    child.isDirectory() && depth < 3 && childName != "build" && childName != "dist" -> walk(
                        child,
                        depth + 1,
                    )

                    child.isRegularFile() && child.extension == OZPACK_EXTENSION -> found.add(child)
                }
            }
        }
        walk(path, 1)
        return found
    }

    fun isPackDirectory(dir: Path): Boolean =
        dir.resolve(PACK_YAML).isRegularFile() || dir.resolve(PACK_JSON).isRegularFile()

    private fun listFiles(dir: Path): List<String> = Files.walk(dir).use { stream ->
        stream
            .filter { it.isRegularFile() }
            .map { dir.relativize(it).toString().replace('\\', '/') }
            .filter { rel -> rel.split('/').none { it.startsWith(".") } }
            .sorted()
            .toList()
    }

    private class OzpackException(message: String) : Exception(message)

    private fun readZip(bytes: ByteArray): Map<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val entryName = entry.name.replace('\\', '/')
                    if (entryName.startsWith("/") || entryName.split('/').any { it == ".." } ||
                        entryName.contains(':')
                    ) {
                        throw OzpackException("unsafe entry name '$entryName' in the archive")
                    }
                    if (entries.size >= MAX_ENTRIES) throw OzpackException("the archive has too many entries")
                    val content = readLimited(zip, entryName)
                    total += content.size
                    if (total > MAX_TOTAL_BYTES) throw OzpackException("the archive is too large when unpacked")
                    entries[entryName] = content
                }
            }
        } catch (e: java.util.zip.ZipException) {
            throw OzpackException("not a valid zip archive: ${e.message}")
        }
        if (entries.isEmpty()) throw OzpackException("the archive is empty or not a zip file")
        return entries
    }

    private fun readLimited(zip: ZipInputStream, entryName: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var size = 0L
        while (true) {
            val n = zip.read(buffer)
            if (n < 0) break
            size += n
            if (size > MAX_ENTRY_BYTES) throw OzpackException("entry '$entryName' is too large")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    internal fun issue(
        rule: String,
        message: String,
        path: String,
        file: String?,
        line: Int?,
        packId: String? = null,
        severity: Severity = Severity.ERROR,
    ): ValidationIssue = ValidationIssue(severity, rule, message, path, packId = packId, file = file, line = line)
}
