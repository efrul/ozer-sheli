package io.github.efrul.ozersheli.ui.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.prefs.HomeZmanChip
import io.github.efrul.ozersheli.data.prefs.VoiceReplies
import io.github.efrul.ozersheli.engine.ChoiceStore
import io.github.efrul.ozersheli.packs.BuiltinPacks
import io.github.efrul.ozersheli.packs.InstalledPack
import io.github.efrul.ozersheli.packs.PackCandidate
import io.github.efrul.ozersheli.packs.PackImportException
import io.github.efrul.ozersheli.packs.PackReader
import io.github.efrul.ozersheli.platform.HeadsetPress
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.platform.SecureSettings
import io.github.efrul.ozersheli.skills.SkillRegistry
import io.github.efrul.ozersheli.ui.skills.AlsoSayTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream

/**
 * The import review flow (docs/platform/updates.md §8): reading → review (or an error) → installed. A file from
 * settings, "open with" or "share", and a pack update that needs a review, all go through it.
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

    /** A toast, then the dialog closes: "חזרתי לגרסה 1.0.0 של „…”". */
    data class Done(val message: String) : PackImportUi
}

class SettingsViewModel(private val graph: AppGraph) : ViewModel() {
    private val refreshes = MutableStateFlow(0)

    /** Root was asked and said no (or the root manager was not approved): the row says so until it is asked again. */
    private val rootRefused = MutableStateFlow(false)
    private val mutableImport = MutableStateFlow<PackImportUi?>(null)
    val packImport: StateFlow<PackImportUi?> = mutableImport.asStateFlow()
    private var reading: Job? = null

    val state: StateFlow<SettingsUiState> = combine(
        graph.settings.assistant,
        graph.settings.updates,
        graph.settings.zmanimCity,
        graph.settings.homeZmanChip,
        combine(
            refreshes,
            graph.settings.listenInBackground,
            graph.settings.automationsPaused,
            graph.settings.keptAnswers,
        ) { _, listen, paused, kept -> Triple(listen, paused, kept) },
    ) { assistant, updates, city, chip, (listenInBackground, automationsPaused, kept) ->
        val imported = graph.packStore.installed()
        val builtin = BuiltinPacks.summaries(graph.context.assets, PackReader(graph.packVerifier))
        SettingsUiState(
            forceStopped = graph.lastExit.wasForceStop(),
            isDefaultAssistant = graph.capabilities.isDefaultAssistant(),
            engines = graph.speechEngines.installed(),
            engine = assistant.speechEngine,
            autoListen = assistant.autoListen,
            voiceReplies = assistant.voiceReplies,
            voiceDevices = assistant.voiceDevices,
            voiceOutputs = graph.voiceOutputs.choices(),
            // Before Android 9 there is nothing to ask for: the devices are not offered at all.
            bluetoothListed = !graph.voiceOutputs.canMatchBluetooth() || graph.voiceOutputs.canListBluetooth(),
            listenAfterQuestion = assistant.listenAfterQuestion,
            listeningSound = assistant.listeningSound,
            listeningVibration = assistant.listeningVibration,
            privateWhileLocked = assistant.privateWhileLocked,
            headset = HeadsetPress.entries.associateWith(graph.headsetButton::answer),
            micGranted = graph.capabilities.canRecordAudio(),
            historyEnabled = assistant.historyEnabled,
            directCalls = assistant.directCalls && ContextCompat.checkSelfPermission(
                graph.context,
                Manifest.permission.CALL_PHONE,
            ) == PackageManager.PERMISSION_GRANTED,
            notificationAccess = graph.notifications.allowed(),
            rootAvailable = graph.root.available(),
            rootActions = assistant.rootActions,
            listenInBackground = listenInBackground,
            automationsPaused = automationsPaused,
            rootRefused = rootRefused.value,
            rootLog = graph.rootLog.read().takeLast(ROOT_LOG_SHOWN).reversed(),
            secureSettings = graph.secureSettings.granted(),
            grantCommand = SecureSettings.grantCommand(graph.context),
            homeAddress = assistant.homeAddress,
            workAddress = assistant.workAddress,
            updateChannel = updates.channel,
            updateMode = updates.mode,
            version = versionName(graph.context),
            builtinPacks = builtin.size,
            importedPacks = imported,
            packKey = graph.packVerifier.hasKey,
            previousVersions = imported.mapNotNull { pack ->
                graph.packStore.previous(pack.id)?.let { pack.id to it.version }
            }.toMap(),
            builtinVersions = builtin.associate { it.id to it.version },
            zmanimCity = graph.zmanimPlaceFor(city),
            zmanimHere = city == ZmanimPlaces.HERE,
            homeZmanChip = chip,
            defaultApps = DefaultAppChoice.of(registry(), kept),
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /** The packs' tools and lists, for "ברירות מחדל": loaded once per change of the installed packs. */
    private var loaded: Pair<Int, SkillRegistry>? = null

    private fun registry(): SkillRegistry {
        val revision = graph.packStore.revision.value
        loaded?.takeIf { it.first == revision }?.let { return it.second }
        val registry = EngineFactory(graph.context.assets, graph.packStore).loadRegistry().registry
        loaded = revision to registry
        return registry
    }

    /** "אפשר גם לומר" of each topic: read once, from the sentences that pass their packs' tests. */
    val alsoSay: StateFlow<Map<SettingsTopic, String>> = flow {
        emit(
            AlsoSayTools.SETTINGS.mapNotNull { (name, tool) ->
                val topic = SettingsTopic.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
                graph.skills.sentenceFor(tool)?.let { topic to it }
            }.toMap(),
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Keeps [value] as the app of [key] ("ברירות מחדל"): an id, [ChoiceStore.ASK], or null for the default. */
    fun setDefaultApp(key: String, value: String?) {
        viewModelScope.launch { graph.settings.setKeptAnswer(key, value) }
    }

    /** Re-reads what can change outside the app: the default assistant, who answers a headset, the mic permission. */
    fun refresh() {
        refreshes.update { it + 1 }
    }

    fun setEngine(flattened: String?) {
        viewModelScope.launch { graph.settings.setSpeechEngine(flattened) }
    }

    fun setAutoListen(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setAutoListen(enabled) }
    }

    fun setVoiceReplies(mode: VoiceReplies) {
        viewModelScope.launch { graph.settings.setVoiceReplies(mode) }
    }

    fun setVoiceDevice(key: String, chosen: Boolean) {
        viewModelScope.launch { graph.settings.setVoiceDevice(key, chosen) }
    }

    fun setListenAfterQuestion(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setListenAfterQuestion(enabled) }
    }

    fun setListeningSound(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setListeningSound(enabled) }
    }

    fun setListeningVibration(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setListeningVibration(enabled) }
    }

    fun setZmanimCity(id: String) {
        viewModelScope.launch { graph.settings.setZmanimCity(id) }
    }

    fun setHomeZmanChip(chip: HomeZmanChip) {
        viewModelScope.launch { graph.settings.setHomeZmanChip(chip) }
    }

    fun setDirectCalls(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setDirectCalls(enabled) }
    }

    /** "השהיית כל האוטומציות" (docs/platform/automation.md §6). */
    fun setAutomationsPaused(paused: Boolean) {
        viewModelScope.launch { graph.settings.setAutomationsPaused(paused) }
    }

    fun setListenInBackground(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setListenInBackground(enabled) }
    }

    /** Turning root actions on asks root once (`id`), so the root manager asks the user now, not mid-request. */
    fun setRootActions(enabled: Boolean) {
        viewModelScope.launch {
            val allowed = enabled && graph.root.run("id").ok
            rootRefused.value = enabled && !allowed
            graph.settings.setRootActions(allowed)
            refresh()
        }
    }

    /** With `WRITE_SECURE_SETTINGS` the listener is turned on here; otherwise false, and the system screen opens. */
    fun allowNotificationsDirectly(): Boolean = graph.secureSettings.allowNotificationListener().also { refresh() }

    /** Saves the address of `home` or `work`; blank removes it. */
    fun setPlaceAddress(place: String, address: String?) {
        viewModelScope.launch { graph.settings.setPlaceAddress(place, address) }
    }

    fun setPrivateWhileLocked(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setPrivateWhileLocked(enabled) }
    }

    fun setHistory(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setHistoryEnabled(enabled) }
    }

    fun clearHistory() {
        viewModelScope.launch { graph.history.clear() }
    }

    /** Reads the pack at [uri] for its review. One that is still being read, from the cloud for example, gives way. */
    fun importPack(uri: Uri) {
        reading?.cancel()
        mutableImport.value = PackImportUi.Reading
        reading = viewModelScope.launch {
            mutableImport.value = withContext(Dispatchers.IO) {
                try {
                    val bytes =
                        graph.context.contentResolver.openInputStream(uri)?.use {
                            it.readAtMost(PackReader.MAX_FILE_BYTES + 1)
                        }
                            ?: return@withContext PackImportUi.Failed(R.string.pack_error_read)
                    val candidate = PackReader(graph.packVerifier).read(bytes)
                    val id = candidate.summary.id
                    val replaces = graph.packStore.find(id)
                    val builtin = BuiltinPacks.summaries(graph.context.assets, PackReader(graph.packVerifier))
                        .firstOrNull { it.id == id }
                    PackImportUi.Review(candidate, replaces, replaces?.version ?: builtin?.version)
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
        reading?.cancel()
        mutableImport.value = null
    }

    fun removePack(id: String) {
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) {
                graph.packStore.find(id)?.takeIf { graph.packStore.remove(id) }
            }
            // Removing the update of a built-in pack goes back to the built-in version: keep it that way.
            removed?.let { graph.updates.declinePack(id, it.version) }
            refresh()
        }
    }

    /**
     * "חזרה לגרסה קודמת" (docs/platform/updates.md §6): restores the version the last update of [id] replaced, and
     * keeps automatic updates from installing the newer one again.
     */
    fun rollbackPack(id: String) {
        viewModelScope.launch {
            mutableImport.value = withContext(Dispatchers.IO) {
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
            refresh()
        }
    }

    private companion object {
        /** The root log lines the settings show, newest first. */
        const val ROOT_LOG_SHOWN = 20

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

/** The installed app's version name ("0.3.0-alpha.2"), or empty. */
internal fun versionName(context: Context): String = runCatching {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    info.versionName.orEmpty()
}.getOrDefault("")
