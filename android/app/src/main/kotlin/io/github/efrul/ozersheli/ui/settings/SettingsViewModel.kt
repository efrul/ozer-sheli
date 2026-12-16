package io.github.efrul.ozersheli.ui.settings

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import io.github.efrul.ozersheli.packs.BuiltinPacks
import io.github.efrul.ozersheli.packs.InstalledPack
import io.github.efrul.ozersheli.packs.PackCandidate
import io.github.efrul.ozersheli.packs.PackImportException
import io.github.efrul.ozersheli.packs.PackReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream

/** The import review flow (docs/platform/updates.md §8): reading → review (or an error) → installed. */
sealed interface PackImportUi {
    data object Reading : PackImportUi

    data class Review(val candidate: PackCandidate, val replaces: InstalledPack?) : PackImportUi

    data class Failed(@StringRes val message: Int) : PackImportUi

    data class Installed(val name: String) : PackImportUi
}

class SettingsViewModel(private val graph: AppGraph) : ViewModel() {
    private val refreshes = MutableStateFlow(0)
    private val mutableImport = MutableStateFlow<PackImportUi?>(null)
    val packImport: StateFlow<PackImportUi?> = mutableImport.asStateFlow()

    val state: StateFlow<SettingsUiState> = combine(
        graph.settings.assistant,
        graph.settings.updateChannel,
        refreshes,
    ) { assistant, channel, _ ->
        SettingsUiState(
            isDefaultAssistant = graph.capabilities.isDefaultAssistant(),
            engines = graph.speechEngines.installed(),
            engine = assistant.speechEngine,
            autoListen = assistant.autoListen,
            micGranted = graph.capabilities.canRecordAudio(),
            historyEnabled = assistant.historyEnabled,
            updateChannel = channel,
            version = versionName(graph.context),
            builtinPacks = BuiltinPacks.ids(graph.context.assets).size,
            importedPacks = graph.packStore.installed(),
            packKey = graph.packVerifier.hasKey,
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /** Re-reads what can change outside the app: the default assistant, the mic permission, speech engines. */
    fun refresh() {
        refreshes.update { it + 1 }
    }

    fun setEngine(flattened: String?) {
        viewModelScope.launch { graph.settings.setSpeechEngine(flattened) }
    }

    fun setAutoListen(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setAutoListen(enabled) }
    }

    fun setHistory(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setHistoryEnabled(enabled) }
    }

    fun clearHistory() {
        viewModelScope.launch { graph.history.clear() }
    }

    fun setChannel(channel: UpdateChannel) {
        viewModelScope.launch { graph.settings.setUpdateChannel(channel) }
    }

    fun importPack(uri: Uri) {
        mutableImport.value = PackImportUi.Reading
        viewModelScope.launch {
            mutableImport.value = withContext(Dispatchers.IO) {
                try {
                    val bytes =
                        graph.context.contentResolver.openInputStream(uri)?.use {
                            it.readAtMost(PackReader.MAX_FILE_BYTES + 1)
                        }
                            ?: return@withContext PackImportUi.Failed(R.string.pack_error_read)
                    val candidate = PackReader(graph.packVerifier).read(bytes)
                    PackImportUi.Review(candidate, graph.packStore.find(candidate.summary.id))
                } catch (e: PackImportException) {
                    PackImportUi.Failed(
                        when (e.reason) {
                            PackImportException.Reason.TOO_LARGE -> R.string.pack_error_too_large
                            PackImportException.Reason.NOT_A_PACK -> R.string.pack_error_not_a_pack
                            PackImportException.Reason.BAD_MANIFEST -> R.string.pack_error_manifest
                        },
                    )
                } catch (_: IOException) {
                    PackImportUi.Failed(R.string.pack_error_read)
                } catch (_: SecurityException) {
                    PackImportUi.Failed(R.string.pack_error_read)
                }
            }
        }
    }

    fun installPack() {
        val review = mutableImport.value as? PackImportUi.Review ?: return
        if (!review.candidate.installable) return
        viewModelScope.launch {
            mutableImport.value = withContext(Dispatchers.IO) {
                try {
                    graph.packStore.install(review.candidate, graph.clock.millis())
                    PackImportUi.Installed(review.candidate.summary.name)
                } catch (_: IOException) {
                    PackImportUi.Failed(R.string.pack_error_install)
                }
            }
            refresh()
        }
    }

    fun dismissImport() {
        mutableImport.value = null
    }

    fun removePack(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { graph.packStore.remove(id) }
            refresh()
        }
    }

    private companion object {
        fun versionName(context: Context): String = runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            info.versionName.orEmpty()
        }.getOrDefault("")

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
