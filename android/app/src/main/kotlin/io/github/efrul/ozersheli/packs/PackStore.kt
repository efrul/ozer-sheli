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
 * failed install leaves the previous version in place (docs/platform/updates.md §6). The version it replaced moves to
 * `<root>/.previous/<id>/`, one level deep, for "חזרה לגרסה קודמת" ([rollback]).
 *
 * The engine loads these packs next to the built-in ones from the APK (`EngineFactory`), and is built again when
 * [revision] changes. An imported pack with the id of a built-in one is its update: the newer of the two versions is
 * the one in use, and on the same version the imported one (`copyInUse`).
 */
class PackStore(private val root: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val changes = MutableStateFlow(0)

    /** Goes up after every install, removal and rollback. */
    val revision: StateFlow<Int> = changes.asStateFlow()

    private val previousRoot = File(root, PREVIOUS)

    fun installed(): List<InstalledPack> = root.listFiles { file -> file.isDirectory && !file.name.startsWith(".") }
        .orEmpty()
        .mapNotNull(::readRecord)
        .sortedBy { it.name }

    fun find(id: String): InstalledPack? = installed().firstOrNull { it.id == id }

    /** The manifest file of the installed pack [id], or null. */
    fun manifest(id: String): File? {
        val pack = find(id) ?: return null
        return File(File(root, pack.id), pack.manifest).takeIf { it.isFile }
    }

    /** The version kept from before the last update of [id], which [rollback] restores; null when there is none. */
    fun previous(id: String): InstalledPack? {
        if (!PackReader.ID_PATTERN.matches(id)) return null
        return readRecord(File(previousRoot, id))
    }

    /** The manifest files of all installed packs, for the engine's pack loader. */
    fun manifests(): List<File> = installed().map { File(File(root, it.id), it.manifest) }.filter { it.isFile }

    @Throws(IOException::class)
    fun install(candidate: PackCandidate, now: Long): InstalledPack {
        check(candidate.installable) {
            "a pack with an invalid signature, or with a reserved id and no verified signature, is never installed"
        }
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
            val replaced = File(root, ".${summary.id}.$now.old")
            if (target.exists() &&
                !target.renameTo(replaced)
            ) {
                throw IOException("cannot move the installed version aside")
            }
            if (!staging.renameTo(target)) {
                replaced.renameTo(target)
                throw IOException("cannot install ${summary.id}")
            }
            keepAsPrevious(replaced, summary.id, summary.version)
        } finally {
            staging.deleteRecursively()
        }
        changes.update { it + 1 }
        return record
    }

    /**
     * Restores the version kept by the last update of [id] and deletes the current one, and returns the restored
     * version; null when nothing was kept. One level only: there is no way back after a rollback.
     */
    @Throws(IOException::class)
    fun rollback(id: String, now: Long): InstalledPack? {
        val kept = previous(id) ?: return null
        val source = File(previousRoot, id)
        val target = File(root, id)
        val current = File(root, ".$id.$now.old")
        if (target.exists() && !target.renameTo(current)) throw IOException("cannot move the installed version aside")
        if (!source.renameTo(target)) {
            current.renameTo(target)
            throw IOException("cannot restore $id")
        }
        current.deleteRecursively()
        changes.update { it + 1 }
        return kept
    }

    /** Removes [id] and the version kept for rolling it back. */
    fun remove(id: String): Boolean {
        if (!PackReader.ID_PATTERN.matches(id)) return false
        File(previousRoot, id).deleteRecursively()
        val removed = File(root, id).deleteRecursively()
        if (removed) changes.update { it + 1 }
        return removed
    }

    /** Keeps [replaced] (the folder of the version an install replaced) unless it is the version just installed. */
    private fun keepAsPrevious(replaced: File, id: String, installedVersion: String) {
        val record = readRecord(replaced)
        if (record == null || record.version == installedVersion) {
            replaced.deleteRecursively()
            return
        }
        val kept = File(previousRoot, id)
        kept.deleteRecursively()
        previousRoot.mkdirs()
        if (!replaced.renameTo(kept)) replaced.deleteRecursively()
    }

    private fun readRecord(dir: File): InstalledPack? =
        runCatching { json.decodeFromString<InstalledPack>(File(dir, RECORD).readText()) }.getOrNull()

    private companion object {
        const val RECORD = "install.json"
        const val SIGNATURE = "SIGNATURE"
        const val PREVIOUS = ".previous"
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

    /** What each built-in pack declares (id, version, permissions, overrides); packs that do not read are left out. */
    fun summaries(assets: AssetManager, reader: PackReader): List<PackSummary> = ids(assets).mapNotNull { name ->
        runCatching { reader.read(assets.open("packs/$name/pack.yaml").use { it.readBytes() }).summary }.getOrNull()
    }
}
