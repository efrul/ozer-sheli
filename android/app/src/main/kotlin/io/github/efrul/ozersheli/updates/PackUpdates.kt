package io.github.efrul.ozersheli.updates

import android.content.res.AssetManager
import io.github.efrul.ozersheli.packs.BuiltinPacks
import io.github.efrul.ozersheli.packs.PackCandidate
import io.github.efrul.ozersheli.packs.PackFormat
import io.github.efrul.ozersheli.packs.PackImportException
import io.github.efrul.ozersheli.packs.PackReader
import io.github.efrul.ozersheli.packs.PackStore
import io.github.efrul.ozersheli.packs.PackTrust
import io.github.efrul.ozersheli.packs.SignatureStatus
import io.github.efrul.ozersheli.skills.PackValidator
import java.io.File
import java.io.IOException

/** The version of a pack that is in use: the newer of the copy inside the APK and an imported one. */
data class InstalledPackVersion(
    val id: String,
    val version: String,
    val permissions: List<String> = emptyList(),
    val overrides: List<String> = emptyList(),
    /** The copy in use is the one inside the APK. */
    val builtin: Boolean = false,
)

fun interface InstalledPacks {
    fun list(): List<InstalledPackVersion>
}

/** Built-in packs from the APK's assets and imported ones from [store]; the newer copy of each id wins. */
class AndroidInstalledPacks(
    private val assets: AssetManager,
    private val store: PackStore,
    private val reader: PackReader,
) : InstalledPacks {
    override fun list(): List<InstalledPackVersion> {
        val builtin = BuiltinPacks.summaries(assets, reader).map {
            InstalledPackVersion(it.id, it.version, it.permissions, it.overrides, builtin = true)
        }
        // An unsigned import with a core.* id is never installed, and the engine would not load one: not in use.
        val usable = store.installed().filter { it.trust == PackTrust.OFFICIAL || !PackValidator.isReservedId(it.id) }
        val imported = usable.mapNotNull { pack ->
            val summary = store.manifest(pack.id)?.let { file ->
                runCatching { reader.read(file.readBytes()).summary }.getOrNull()
            } ?: return@mapNotNull null
            InstalledPackVersion(summary.id, summary.version, summary.permissions, summary.overrides)
        }
        return newest(builtin + imported)
    }

    companion object {
        /** One entry per id, the copy in use ([copyInUse]): an import of the built-in version counts as the import. */
        fun newest(copies: List<InstalledPackVersion>): List<InstalledPackVersion> = copies.groupBy { it.id }
            .map { (_, same) -> copyInUse(same, { it.version }, { it.builtin }) }
            .sortedBy { it.id }
    }
}

/** A newer version of an installed pack, offered by `catalog.json`. */
data class PackUpdate(val entry: CatalogPack, val installed: InstalledPackVersion)

/** Why an update shows the review screen instead of installing by itself (docs/platform/updates.md §6.3). */
enum class ReviewReason {
    NEW_PERMISSIONS,
    NEW_OVERRIDES,

    /** Not signed with the project's key, or this build cannot check the signature. */
    NOT_VERIFIED,
}

/** Why a downloaded update was thrown away. */
enum class PackRejection {
    /** The download failed, or its size or SHA-256 did not match the catalog. */
    DOWNLOAD,

    /** Not a pack, or not the pack and version the catalog named. */
    MISMATCH,

    /** The signature is invalid, or missing although the catalog says the pack is signed. */
    SIGNATURE,
}

sealed interface PackPreparation {
    val update: PackUpdate

    /** Downloaded and verified; installs at once when [review] is empty and the mode allows it. */
    data class Ready(override val update: PackUpdate, val candidate: PackCandidate, val review: Set<ReviewReason>) :
        PackPreparation

    data class Rejected(override val update: PackUpdate, val reason: PackRejection) : PackPreparation
}

object PackUpdates {
    /**
     * The catalog entries that update an installed pack: a higher version than the one in use, an engine range that
     * includes [engine], and valid values. Packs that are not installed are not updates, and are left out.
     */
    fun available(catalog: PackCatalog, installed: List<InstalledPackVersion>, engine: SemVer): List<PackUpdate> {
        val byId = installed.associateBy { it.id }
        return catalog.packs.asSequence()
            .filter { it.isUsable() }
            .mapNotNull { entry ->
                val current = byId[entry.id] ?: return@mapNotNull null
                val offered = SemVer.parse(entry.version) ?: return@mapNotNull null
                val inUse = SemVer.parse(current.version) ?: return@mapNotNull null
                val range = EngineRange.parse(entry.engine) ?: return@mapNotNull null
                if (offered <= inUse || engine !in range) null else PackUpdate(entry, current)
            }
            .groupBy { it.entry.id }
            .map { (_, offers) -> offers.maxWith(compareBy { SemVer.parse(it.entry.version) }) }
            .sortedBy { it.entry.id }
    }

    /** What makes [candidate] need the user's review before it replaces [installed]. */
    fun reviewReasons(candidate: PackCandidate, installed: InstalledPackVersion): Set<ReviewReason> = buildSet {
        if (candidate.status != SignatureStatus.VERIFIED) add(ReviewReason.NOT_VERIFIED)
        if ((candidate.summary.permissions - installed.permissions.toSet()).isNotEmpty()) {
            add(ReviewReason.NEW_PERMISSIONS)
        }
        if ((candidate.summary.overrides - installed.overrides.toSet()).isNotEmpty()) add(ReviewReason.NEW_OVERRIDES)
    }

    /**
     * Downloads [update] into [dir], checks its size, SHA-256 and signature, and reads it with [reader], the same
     * reader that imports from a file (docs/platform/updates.md §6.1-§6.2). The download is deleted afterwards.
     */
    fun prepare(update: PackUpdate, downloader: Downloader, reader: PackReader, dir: File): PackPreparation {
        val entry = update.entry
        fun rejected(reason: PackRejection) = PackPreparation.Rejected(update, reason)
        if (entry.size > PackReader.MAX_FILE_BYTES) return rejected(PackRejection.DOWNLOAD)
        val file = File(dir, "${entry.id}-${entry.version}.ozpack")
        val result = downloader.download(entry.url, entry.size, entry.sha256, file)
        if (result !is DownloadResult.Done) return rejected(PackRejection.DOWNLOAD)
        val candidate = try {
            reader.read(file.readBytes())
        } catch (_: PackImportException) {
            return rejected(PackRejection.MISMATCH)
        } catch (_: IOException) {
            return rejected(PackRejection.DOWNLOAD)
        } finally {
            file.delete()
        }
        val summary = candidate.summary
        return when {
            candidate.format != PackFormat.OZPACK || summary.id != entry.id || summary.version != entry.version ->
                rejected(PackRejection.MISMATCH)

            !candidate.installable -> rejected(PackRejection.SIGNATURE)

            entry.signed && candidate.status == SignatureStatus.UNSIGNED -> rejected(PackRejection.SIGNATURE)

            else -> PackPreparation.Ready(update, candidate, reviewReasons(candidate, update.installed))
        }
    }
}
