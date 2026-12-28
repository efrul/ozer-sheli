package io.github.efrul.ozersheli.ui.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.calls.PhoneCallReceiver
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.data.prefs.HomeZmanChip
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.VoiceReplies
import io.github.efrul.ozersheli.engine.ChoiceStore
import io.github.efrul.ozersheli.nlu.HeardFix
import io.github.efrul.ozersheli.packs.BuiltinPacks
import io.github.efrul.ozersheli.platform.HeadsetPress
import io.github.efrul.ozersheli.platform.SecureSettings
import io.github.efrul.ozersheli.platform.SystemSettings
import io.github.efrul.ozersheli.skills.SkillRegistry
import io.github.efrul.ozersheli.tts.AndroidSpeaker
import io.github.efrul.ozersheli.tts.HebrewVoice
import io.github.efrul.ozersheli.tts.SpeakerPort
import io.github.efrul.ozersheli.ui.automations.AutomationPieces
import io.github.efrul.ozersheli.ui.skills.AlsoSayTools
import io.github.efrul.ozersheli.wiki.WikiFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * [opened] is the page that the settings open at, or null for the list of topics. What takes a while to read, and only one
 * page shows, is not read while another opens, but once that is open and still: the first [refresh] comes then.
 */
class SettingsViewModel(private val graph: AppGraph, private val opened: SettingsTopic? = null) : ViewModel() {
    private val refreshes = MutableStateFlow(0)

    /** Root was asked and said no (or the root manager was not approved): the row says so until it is asked again. */
    private val rootRefused = MutableStateFlow(false)

    /** The same for "הגדרות מאובטחות", which root gives. */
    private val secureRefused = MutableStateFlow(false)

    /** What is wrong with a file of Wikipedia that was picked and does not open, until another is picked. */
    private val wikiRefused = MutableStateFlow<WikiFile?>(null)

    private val pieces = AutomationPieces(graph.context)

    /** Whether the phone has a Hebrew voice: null until the page of speech asked ([checkVoice]). */
    private val voice = MutableStateFlow<HebrewVoice?>(null)
    private var speaker: SpeakerPort? = null

    /** The packs' tools and lists, for "ברירות מחדל": null until they were read. */
    private val packs: StateFlow<SkillRegistry?> = graph.packStore.revision.map {
        graph.engineFactory.loadRegistry().registry
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The rows of "ברירות מחדל", by the apps that are on the phone now: null until the packs were read. */
    private val defaultApps = combine(
        packs,
        graph.settings.keptAnswers,
        refreshes.filter { it > 0 || opened == SettingsTopic.DEFAULTS },
    ) { packs, kept, _ ->
        packs?.let { DefaultAppChoice.of(it, kept, graph.availability(), otherApps(), appNames()::get) }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * What the phone says, without what is saved. It is read as soon as the settings open, while the screen is composed,
     * and again on every [refresh]. What only the page of speech shows is asked of other apps, which takes most of the
     * time: it comes after the rest, and does not hold it.
     */
    private val phone: SharedFlow<SettingsUiState> = flow {
        var read = SettingsUiState(speechPending = true)
        refreshes.collect { refresh ->
            read = withPhone(read)
            emit(read)
            if (refresh > 0 || opened == SettingsTopic.VOICE) {
                read = withSpeech(read)
                emit(read)
            }
        }
    }.flowOn(Dispatchers.IO).shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

    val state: StateFlow<SettingsUiState> = combine(
        phone,
        graph.settings.assistant,
        graph.settings.updates,
        combine(graph.settings.zmanim, graph.settings.homeZmanChip, ::Pair),
        combine(
            graph.settings.listenInBackground,
            graph.settings.automationsPaused,
            graph.settings.keptAnswers,
            ::Triple,
        ),
    ) { phone, assistant, updates, (zmanim, chip), (listenInBackground, automationsPaused, kept) ->
        phone.copy(
            engine = assistant.speechEngine,
            autoListen = assistant.autoListen,
            voiceReplies = assistant.voiceReplies,
            voiceDevices = assistant.voiceDevices,
            listenAfterQuestion = assistant.listenAfterQuestion,
            listeningSound = assistant.listeningSound,
            listeningVibration = assistant.listeningVibration,
            privateWhileLocked = assistant.privateWhileLocked,
            historyEnabled = assistant.historyEnabled,
            directCalls = assistant.directCalls && ContextCompat.checkSelfPermission(
                graph.context,
                Manifest.permission.CALL_PHONE,
            ) == PackageManager.PERMISSION_GRANTED,
            findPhone = assistant.findPhone && PhoneCallReceiver.allowed(graph.context),
            rootActions = assistant.rootActions,
            listenInBackground = listenInBackground,
            automationsPaused = automationsPaused,
            updateChannel = updates.channel,
            updateMode = updates.mode,
            zmanimCity = graph.zmanimPlaceFor(zmanim),
            zmanimHere = zmanim.city == ZmanimPlaces.HERE,
            zmanimHeightKnown = graph.zmanimPlaceFor(zmanim.copy(elevation = null)).elevation.roundToInt(),
            homeZmanChip = chip,
            keptAnswers = kept,
        )
    }.combine(graph.settings.places) { state, places ->
        state.copy(places = places)
    }.combine(graph.automations.automations) { state, automations ->
        val on = automations.filter { it.enabled }
        state.copy(
            placesWaitedFor = automations.mapNotNull { pieces.of(it).place }.groupingBy { it }.eachCount(),
            automationsOn = on.count { !SaidCommands.isCommand(it) },
            automationsMissing = on.count { automation ->
                pieces.of(automation).access.any { !it.granted(graph.context, graph.capabilities) }
            },
        )
    }.combine(graph.settings.stopWarningHidden) { state, hidden ->
        state.copy(stopWarningHidden = hidden)
    }.combine(voice) { state, voice ->
        state.copy(hebrewVoice = voice)
    }.combine(graph.settings.calendar) { state, calendar ->
        state.copy(calendar = calendar, calendarReadable = graph.phoneCalendar.canRead())
    }.combine(graph.settings.alertStyle) { state, style ->
        state.copy(alertStyle = style, fullScreenAllowed = graph.capabilities.canShowFullScreen())
    }.combine(combine(graph.settings.wikiFile, refreshes) { _, _ -> graph.wiki.file() }) { state, wiki ->
        state.copy(wiki = wiki)
    }.combine(graph.settings.hearing) { state, hearing ->
        state.copy(hearing = hearing.map { (heard, meant) -> HeardFix(heard, meant) })
    }.combine(wikiRefused) { state, refused ->
        state.copy(wikiRefused = refused)
    }.flowOn(Dispatchers.IO).combine(defaultApps) { state, apps ->
        // The packs' files take a while to read: the rest of the screen does not wait for them.
        state.copy(defaultApps = apps)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /** "אפשר גם לומר" of each topic, at the end of its page: read once, from the sentences that pass their packs' tests. */
    val alsoSay: StateFlow<Map<SettingsTopic, String>> = flow {
        refreshes.first { it > 0 }
        emit(
            AlsoSayTools.SETTINGS.mapNotNull { (name, tool) ->
                val topic = SettingsTopic.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
                graph.skills.sentenceFor(tool)?.let { topic to it }
            }.toMap(),
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        // While the screen is composed, and not only once it asks: nothing is on it until this is here.
        viewModelScope.launch { state.first { it.loaded } }
    }

    /** [state] with what is quick to ask of the phone and of the app itself. */
    private fun withPhone(state: SettingsUiState) = state.copy(
        loaded = true,
        forceStopped = graph.lastExit.wasForceStop(),
        appBlocker = SystemSettings.hasAppBlocker(graph.context),
        isDefaultAssistant = graph.capabilities.isDefaultAssistant(),
        // Before Android 9 there is nothing to ask for: the devices are not offered at all.
        bluetoothListed = !graph.voiceOutputs.canMatchBluetooth() || graph.voiceOutputs.canListBluetooth(),
        micGranted = graph.capabilities.canRecordAudio(),
        notificationsAllowed = graph.capabilities.canPostNotifications(),
        notificationAccess = graph.notifications.allowed(),
        rootAvailable = graph.root.available(),
        rootRefused = rootRefused.value,
        rootLog = graph.rootLog.read().takeLast(ROOT_LOG_SHOWN).reversed(),
        secureSettings = graph.secureSettings.granted(),
        secureRefused = secureRefused.value,
        grantCommand = SecureSettings.grantCommand(graph.context),
        version = versionName(graph.context),
        packs = (BuiltinPacks.ids(graph.context.assets) + graph.packStore.installed().map { it.id }).distinct().size,
    )

    /** [state] with what other apps say: which of them recognize speech, and who answers a headset. */
    private fun withSpeech(state: SettingsUiState) = state.copy(
        speechPending = false,
        engines = graph.speechEngines.installed(),
        voiceOutputs = graph.voiceOutputs.choices(),
        headset = HeadsetPress.entries.associateWith(graph.headsetButton::answer),
    )

    private suspend fun appNames(): Map<String, String> = graph.appIndex.all().associate { it.packageName to it.label }

    /** The apps that take what a default app opens, also those no pack knows. */
    private suspend fun otherApps(): Map<DefaultAppKind, List<DefaultAppOption>> =
        DefaultAppKind.entries.associateWith { kind ->
            kind.opens?.let { graph.appIndex.taking(it()) }.orEmpty().map { DefaultAppOption(it.packageName, it.label) }
        }

    /** Keeps [value] as the app of [key] ("ברירות מחדל"): an id, [ChoiceStore.ASK], or null for the default. */
    fun setDefaultApp(key: String, value: String?) {
        viewModelScope.launch { graph.settings.setKeptAnswer(key, value) }
    }

    /** "הסתרה" on the warning that the phone stops the app. */
    fun hideStopWarning() {
        viewModelScope.launch { graph.settings.setStopWarningHidden(true) }
    }

    /** Re-reads what can change outside the app: the default assistant, who answers a headset, the mic permission. */
    fun refresh() {
        refreshes.update { it + 1 }
        // Back from the phone's speech settings, where a voice may have been added.
        if (voice.value != null) checkVoice()
    }

    /** Looks for a Hebrew voice. It starts the phone's engine, so only the page of speech does it. */
    fun checkVoice() {
        viewModelScope.launch { voice.value = HebrewVoice.check(graph.context) }
    }

    /** Says [text] as an answer is said. */
    fun speakSample(text: String) {
        val speaker = speaker ?: AndroidSpeaker(graph.context).also { speaker = it }
        speaker.speak(text)
    }

    override fun onCleared() {
        speaker?.release()
    }

    fun setEngine(flattened: String?) {
        viewModelScope.launch { graph.settings.setSpeechEngine(flattened) }
    }

    fun setAutoListen(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setAutoListen(enabled) }
    }

    fun setCalendar(calendar: CalendarSettings) {
        viewModelScope.launch { graph.settings.editCalendar { calendar } }
    }

    fun setAlertStyle(style: AlertStyle) {
        viewModelScope.launch { graph.settings.setAlertStyle(style) }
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

    /** Keeps [after] in place of [before]; null for either is none. */
    fun setHearing(before: HeardFix?, after: HeardFix?) {
        viewModelScope.launch {
            if (before != null && before.heard != after?.heard) graph.settings.setHearing(before.heard, null)
            if (after != null) graph.settings.setHearing(after.heard, after.meant)
        }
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

    fun setZmanimByElevation(byElevation: Boolean) {
        viewModelScope.launch { graph.settings.setZmanimByElevation(byElevation) }
    }

    fun setZmanimElevation(meters: Int?) {
        viewModelScope.launch { graph.settings.setZmanimElevation(meters) }
    }

    fun setHomeZmanChip(chip: HomeZmanChip) {
        viewModelScope.launch { graph.settings.setHomeZmanChip(chip) }
    }

    fun setDirectCalls(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setDirectCalls(enabled) }
    }

    fun setFindPhone(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setFindPhone(enabled) }
    }

    /** "השהיית כל האוטומציות" (docs/platform/automation.md §6). */
    fun setAutomationsPaused(paused: Boolean) {
        viewModelScope.launch { graph.settings.setAutomationsPaused(paused) }
    }

    fun setListenInBackground(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setListenInBackground(enabled) }
    }

    /**
     * Turning root actions on asks root once (`id`), so the root manager asks the user now, not mid-request. What root
     * was turned on for needs no computer, so the secure settings come with it.
     */
    fun setRootActions(enabled: Boolean) {
        viewModelScope.launch {
            val allowed = enabled && graph.root.run("id").ok
            rootRefused.value = enabled && !allowed
            graph.settings.setRootActions(allowed)
            if (allowed) secureRefused.value = !graph.secureSettings.takeWith(graph.root)
            refresh()
        }
    }

    /** "הגדרות מאובטחות" on a phone with root. */
    fun takeSecureSettings() {
        viewModelScope.launch {
            secureRefused.value = !graph.secureSettings.takeWith(graph.root)
            refresh()
        }
    }

    /**
     * Turns the notification listener on from here with `WRITE_SECURE_SETTINGS`, which root gives when the user turned
     * root actions on. Without it, [orElse] opens the system screen.
     */
    fun allowNotifications(orElse: () -> Unit) {
        viewModelScope.launch {
            val secure = graph.secureSettings
            if (!secure.granted() && graph.settings.assistant.first().rootActions) secure.takeWith(graph.root)
            if (!secure.allowNotificationListener()) orElse()
            refresh()
        }
    }

    /** Takes the file at [uri] as Wikipedia, or says what is wrong with it. */
    fun chooseWiki(uri: Uri) {
        viewModelScope.launch { wikiRefused.value = graph.wiki.choose(uri).takeIf { it !is WikiFile.Ready } }
    }

    fun forgetWiki() {
        wikiRefused.value = null
        viewModelScope.launch { graph.wiki.forget() }
    }

    fun savePlace(place: SavedPlace) {
        viewModelScope.launch { graph.savePlace(place) }
    }

    fun removePlace(place: SavedPlace) {
        viewModelScope.launch { graph.removePlace(place.id) }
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

    private companion object {
        /** The root log lines the settings show, newest first. */
        const val ROOT_LOG_SHOWN = 20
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
