package io.github.efrul.ozersheli.packs

import android.content.res.AssetManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** Where an installed pack came from (docs/skills-system/security.md, "רמות מקור"). */
enum class PackTrust {
    /** Imported and signed with the project's key. */
    OFFICIAL,

    /** Imported without a verified signature; installed only after the user saw the warning. */
    IMPORTED,
}

@Serializable
data class InstalledPack(
    val id: String,
    val version: String,
    val name: String,
    val trust: PackTrust,
    val signature: SignatureStatus,
    val tools: Int,
    val installedAt: Long,
    val manifest: String,
)

/**
 * Imported packs on disk: `<root>/<id>/` holds the manifest as received (`pack.json` or `pack.yaml`), its
 * `SIGNATURE` when there was one, and `install.json`. Installing writes a new folder and then swaps it in, so a
 * failed install leaves the previous version in place (docs/platform/updates.md §6).
 *
 * The engine loads [manifests] next to the built-in packs from the APK (see `AppGraph.createEngine`), and is built
 * again when [revision] changes.
 */
class PackStore(private val root: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val changes = MutableStateFlow(0)

    /** Goes up after every install and removal. */
    val revision: StateFlow<Int> = changes.asStateFlow()

    fun installed(): List<InstalledPack> = root.listFiles { file -> file.isDirectory && !file.name.startsWith(".") }
        .orEmpty()
        .mapNotNull { dir ->
            runCatching { json.decodeFromString<InstalledPack>(File(dir, RECORD).readText()) }.getOrNull()
        }
        .sortedBy { it.name }

    fun find(id: String): InstalledPack? = installed().firstOrNull { it.id == id }

    /** The manifest files of all installed packs, for the engine's pack loader. */
    fun manifests(): List<File> = installed().map { File(File(root, it.id), it.manifest) }.filter { it.isFile }

    @Throws(IOException::class)
    fun install(candidate: PackCandidate, now: Long): InstalledPack {
        check(candidate.installable) { "a pack with an invalid signature is never installed" }
        val summary = candidate.summary
        require(PackReader.ID_PATTERN.matches(summary.id)) { "unsafe pack id ${summary.id}" }
        root.mkdirs()
        val record = InstalledPack(
            id = summary.id,
            version = summary.version,
            name = summary.name,
            trust = if (candidate.status == SignatureStatus.VERIFIED) PackTrust.OFFICIAL else PackTrust.IMPORTED,
            signature = candidate.status,
            tools = summary.tools.size,
            installedAt = now,
            manifest = candidate.format.manifestName,
        )
        val staging = File(root, ".${summary.id}.$now.new")
        staging.deleteRecursively()
        if (!staging.mkdirs()) throw IOException("cannot create $staging")
        try {
            File(staging, record.manifest).writeBytes(candidate.manifest)
            candidate.signature?.let { File(staging, SIGNATURE).writeBytes(it) }
            File(staging, RECORD).writeText(json.encodeToString(InstalledPack.serializer(), record))
            val target = File(root, summary.id)
            val previous = File(root, ".${summary.id}.$now.old")
            if (target.exists() &&
                !target.renameTo(previous)
            ) {
                throw IOException("cannot move the installed version aside")
            }
            if (!staging.renameTo(target)) {
                previous.renameTo(target)
                throw IOException("cannot install ${summary.id}")
            }
            previous.deleteRecursively()
        } finally {
            staging.deleteRecursively()
        }
        changes.update { it + 1 }
        return record
    }

    fun remove(id: String): Boolean {
        if (!PackReader.ID_PATTERN.matches(id)) return false
        val removed = File(root, id).deleteRecursively()
        if (removed) changes.update { it + 1 }
        return removed
    }

    private companion object {
        const val RECORD = "install.json"
        const val SIGNATURE = "SIGNATURE"
    }
}

/** The packs inside the APK (`assets/packs/<id>/pack.yaml`, copied by the copyOzerAssets task). No signature needed. */
object BuiltinPacks {
    fun ids(assets: AssetManager): List<String> = runCatching { assets.list("packs") }.getOrNull().orEmpty()
        // A device lists the folders ("core.calc"); Robolectric lists every file below them ("core.calc/pack.yaml").
        .map { it.substringBefore('/') }
        .distinct()
        .filter { name -> runCatching { assets.open("packs/$name/pack.yaml").close() }.isSuccess }
        .sorted()
}
