package io.github.efrul.ozersheli.ui.packs

import android.net.Uri
import androidx.annotation.StringRes
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.packs.BuiltinPacks
import io.github.efrul.ozersheli.packs.InstalledPack
import io.github.efrul.ozersheli.packs.PackCandidate
import io.github.efrul.ozersheli.packs.PackImportException
import io.github.efrul.ozersheli.packs.PackReader
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.updates.PackPreparation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream

/**
 * The import review flow (docs/platform/updates.md §8): reading → review (or an error) → installed. A file from the
 * packs screen, "open with" or "share", and a pack update that needs a review, all go through it.
 */
sealed interface PackImportUi {
    data object Reading : PackImportUi

    /** [replacesVersion]: the version in use that this one replaces, imported or built in; null for a new pack. */
    data class Review(
        val candidate: PackCandidate,
        val replaces: InstalledPack?,
        val replacesVersion: String? = replaces?.version,
    ) : PackImportUi

    data class Failed(@StringRes val message: Int) : PackImportUi

    data class Installed(val name: String) : PackImportUi

    /** A toast, then the sheet closes: "חזרתי לגרסה 1.0.0 של „…”". */
    data class Done(val message: String) : PackImportUi
}

/**
 * Adds, updates and removes packs, for every screen that does it: the packs, a pack's own page, and the updates. What
 * needs the user, or has something to tell them, is in [ui] ([PackImportSheet]).
 */
class PackInstaller(private val graph: AppGraph, private val scope: CoroutineScope) {
    private val mutableUi = MutableStateFlow<PackImportUi?>(null)
    val ui: StateFlow<PackImportUi?> = mutableUi.asStateFlow()

    private var reading: Job? = null

    /** The update under review, when the review is of an update and not of a file. */
    private var pending: PackPreparation.Ready? = null

    /** Reads the pack at [uri] for its review. One that is still being read, from the cloud for example, gives way. */
    fun read(uri: Uri) {
        reading?.cancel()
        pending = null
        mutableUi.value = PackImportUi.Reading
        reading = scope.launch { mutableUi.value = withContext(Dispatchers.IO) { review(uri) } }
    }

    private fun review(uri: Uri): PackImportUi = try {
        val bytes = graph.context.contentResolver.openInputStream(uri)?.use {
            it.readAtMost(PackReader.MAX_FILE_BYTES + 1)
        }
        if (bytes == null) {
            PackImportUi.Failed(R.string.pack_error_read)
        } else {
            val candidate = PackReader(graph.packVerifier).read(bytes)
            val id = candidate.summary.id
            val replaces = graph.packStore.find(id)
            val builtin = BuiltinPacks.summaries(graph.context.assets, PackReader(graph.packVerifier))
                .firstOrNull { it.id == id }
            PackImportUi.Review(candidate, replaces, replaces?.version ?: builtin?.version)
        }
    } catch (e: PackImportException) {
        PackImportUi.Failed(
            when (e.reason) {
                PackImportException.Reason.TOO_LARGE -> R.string.pack_error_too_large
                PackImportException.Reason.NOT_A_PACK -> R.string.pack_error_not_a_pack
                PackImportException.Reason.BAD_MANIFEST -> R.string.pack_error_manifest
                PackImportException.Reason.MODEL -> R.string.pack_error_model
            },
        )
    } catch (_: IOException) {
        PackImportUi.Failed(R.string.pack_error_read)
    } catch (_: SecurityException) {
        PackImportUi.Failed(R.string.pack_error_read)
    }

    /**
     * Downloads and checks the updates of [ids], one after the other, and installs each at once unless it needs a
     * review (docs/platform/updates.md §6.3). A review stops here: the ones after it wait for the next tap.
     */
    fun update(ids: List<String>) {
        scope.launch {
            val updated = mutableListOf<String>()
            for (id in ids) {
                val prepared = graph.updates.preparePack(id) as? PackPreparation.Ready ?: continue
                if (prepared.review.isNotEmpty()) {
                    pending = prepared
                    mutableUi.value = PackImportUi.Review(
                        candidate = prepared.candidate,
                        replaces = graph.packStore.find(id),
                        replacesVersion = prepared.update.installed.version,
                    )
                    return@launch
                }
                if (graph.updates.installPack(prepared) != null) updated += prepared.candidate.summary.name
            }
            mutableUi.value = when (updated.size) {
                // The row of the update says what went wrong (UpdateManager's state).
                0 -> null

                1 -> PackImportUi.Done(graph.context.getString(R.string.packs_updated_one, updated.single()))

                else -> PackImportUi.Done(graph.context.getString(R.string.packs_updated_many, updated.size))
            }
        }
    }

    /** Installs what is under review. */
    fun install() {
        val review = mutableUi.value as? PackImportUi.Review ?: return
        if (!review.candidate.installable) return
        val prepared = pending
        pending = null
        mutableUi.value = PackImportUi.Reading
        scope.launch {
            val installed = if (prepared != null) {
                graph.updates.installPack(prepared) != null
            } else {
                withContext(Dispatchers.IO) {
                    try {
                        graph.packStore.install(review.candidate, graph.clock.millis())
                        true
                    } catch (_: IOException) {
                        false
                    }
                }
            }
            mutableUi.value = if (installed) {
                PackImportUi.Installed(review.candidate.summary.name)
            } else {
                PackImportUi.Failed(R.string.pack_error_install)
            }
        }
    }

    fun dismiss() {
        reading?.cancel()
        pending = null
        mutableUi.value = null
    }

    fun remove(id: String) {
        scope.launch {
            val removed = withContext(Dispatchers.IO) {
                graph.packStore.find(id)?.takeIf { graph.packStore.remove(id) }
            } ?: return@launch
            // Removing the update of a built-in pack goes back to the built-in version: keep it that way.
            graph.updates.declinePack(id, removed.version)
            mutableUi.value = PackImportUi.Done(graph.context.getString(R.string.pack_removed, removed.name))
        }
    }

    /**
     * "חזרה לגרסה קודמת" (docs/platform/updates.md §6): restores the version the last update of [id] replaced, and
     * keeps automatic updates from installing the newer one again.
     */
    fun rollback(id: String) {
        scope.launch {
            mutableUi.value = withContext(Dispatchers.IO) {
                try {
                    val from = graph.packStore.find(id)?.version
                    graph.packStore.rollback(id, graph.clock.millis())?.let { restored ->
                        from?.let { graph.updates.declinePack(id, it) }
                        PackImportUi.Done(
                            graph.context.getString(R.string.pack_rolled_back, ltr(restored.version), restored.name),
                        )
                    }
                } catch (_: IOException) {
                    PackImportUi.Failed(R.string.pack_error_install)
                }
            }
        }
    }

    private companion object {
        /** Reads up to [limit] bytes, so a huge file is refused without loading it all. */
        fun InputStream.readAtMost(limit: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (out.size() < limit) {
                val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
                if (read < 0) break
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }
}
