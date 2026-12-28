@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.words
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.data.prefs.HomeZmanChip
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import io.github.efrul.ozersheli.data.prefs.UpdateMode
import io.github.efrul.ozersheli.data.prefs.VoiceReplies
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupSwitchRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowButton
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.SearchPill
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.ChoiceStore
import io.github.efrul.ozersheli.nlu.HeardFix
import io.github.efrul.ozersheli.platform.HeadsetAnswer
import io.github.efrul.ozersheli.platform.HeadsetPress
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.platform.VoiceOutput
import io.github.efrul.ozersheli.stt.SpeechEngine
import io.github.efrul.ozersheli.tts.HebrewVoice
import io.github.efrul.ozersheli.ui.backup.BackupActions
import io.github.efrul.ozersheli.ui.backup.BackupRows
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.NoticeCard
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.places.PlaceActions
import io.github.efrul.ozersheli.ui.places.PlacePanel
import io.github.efrul.ozersheli.ui.places.icon
import io.github.efrul.ozersheli.ui.skills.AlsoSay
import io.github.efrul.ozersheli.updates.UpdateSources
import io.github.efrul.ozersheli.wiki.WikiFile
import kotlin.math.roundToInt

@Immutable
data class SettingsUiState(
    /**
     * False until the settings and the phone's state were read. Nothing of them shows before that: with the defaults
     * first, switches turned and rows moved by themselves each time settings opened.
     */
    val loaded: Boolean = false,
    /** What the page of speech asks other apps ([engines], [voiceOutputs], [headset]) is still being read. */
    val speechPending: Boolean = false,
    /** The app was force-stopped, and its alarms cleared (docs/platform/automation.md §2): a warning on top. */
    val forceStopped: Boolean = false,
    /** That warning was hidden: what it says stays only as a row of "הרשאות ופרטיות". */
    val stopWarningHidden: Boolean = false,
    /** The phone has Unihertz's "App blocker": the explanation names what to turn off there, and opens it. */
    val appBlocker: Boolean = false,
    val isDefaultAssistant: Boolean = false,
    val engines: List<SpeechEngine> = emptyList(),
    val engine: String? = null,
    val autoListen: Boolean = true,
    /** "אפשר גם לומר" at the end of a topic: a sentence that passes its pack's tests (docs/design/screens.md §8). */
    val alsoSay: Map<SettingsTopic, String> = emptyMap(),
    /** "ברירות מחדל" (U28): which app navigation, music, messages and the calendar open. Null until they were read. */
    val defaultApps: List<DefaultAppChoice>? = null,
    /** The apps kept for [defaultApps], as saved: `key` → an id, or [ChoiceStore.ASK]. */
    val keptAnswers: Map<String, String> = emptyMap(),
    /** "תשובה בקול" (U29): always, to a spoken request, only with one of [voiceDevices] connected, or never. */
    val voiceReplies: VoiceReplies = VoiceReplies.SPOKEN,
    /** Whether the phone can speak Hebrew; null until it was checked, on the page of speech. */
    val hebrewVoice: HebrewVoice? = null,
    /** What the calendar shows ("לוח שנה"), and whether the phone's own calendars may be read. */
    val calendar: CalendarSettings = CalendarSettings(),
    val calendarReadable: Boolean = false,
    /** How reminders and events alert, unless one says otherwise, and whether an alert may take the whole screen. */
    val alertStyle: AlertStyle = AlertStyle.SOUND,
    val fullScreenAllowed: Boolean = true,
    val voiceDevices: Set<String> = emptySet(),
    /** "תיקוני שמיעה" (docs/platform/speech.md §5.2), the newest first. */
    val hearing: List<HeardFix> = emptyList(),
    /** Wired headphones, then the paired Bluetooth devices, each with whether it is connected now. */
    val voiceOutputs: List<VoiceOutput> = emptyList(),
    /** False from Android 12 until Bluetooth access is given: the paired devices cannot be listed. */
    val bluetoothListed: Boolean = true,
    /** "הקשבה אחרי שאלה", and the signs that listening started and ended (docs/platform/speech.md §4.1 and §8). */
    val listenAfterQuestion: Boolean = true,
    val listeningSound: Boolean = true,
    val listeningVibration: Boolean = false,
    /** "כפתור האוזניות": which app each kind of headset opens (docs/platform/assistant.md §3.1). */
    val headset: Map<HeadsetPress, HeadsetAnswer> = HeadsetPress.entries.associateWith { HeadsetAnswer.Ours },
    val micGranted: Boolean = false,
    /** Whether the app may show notifications; reminders need it. */
    val notificationsAllowed: Boolean = true,
    /** What active automations need and do not have: "נא לא להפריע", location. Their names, for the list. */
    val automationsMissing: Int = 0,
    /** Automations that are on. */
    val automationsOn: Int = 0,
    /** "בקשות פרטיות בטלפון נעול" (docs/platform/assistant.md §3.1). */
    val privateWhileLocked: Boolean = false,
    val historyEnabled: Boolean = true,
    /** "חיוג ישיר": on only with the setting and `CALL_PHONE` both. */
    val directCalls: Boolean = false,
    /** "מציאת הטלפון": on only with the setting and its permissions both. */
    val findPhone: Boolean = false,
    /** Notification access, given in the system settings: notifications.read, notifications.reply, media.session. */
    val notificationAccess: Boolean = false,
    /** Whether the phone has `su`; without it the root row only explains. */
    val rootAvailable: Boolean = false,
    /** "פעולות רוט" (docs/adr/0017-root-and-secure-settings.md). */
    val rootActions: Boolean = false,
    /** "להאזין לטלפון גם כשהאפליקציה סגורה" (docs/platform/automation.md §2). */
    val listenInBackground: Boolean = true,
    /** "השהיית כל האוטומציות" (docs/platform/automation.md §6). */
    val automationsPaused: Boolean = false,
    val rootRefused: Boolean = false,
    /** The root commands that ran, newest first. */
    val rootLog: List<String> = emptyList(),
    /** Whether the app holds `WRITE_SECURE_SETTINGS`, and the command that gives it. */
    val secureSettings: Boolean = false,
    val grantCommand: String = "",
    /** Root was asked for it and said no. */
    val secureRefused: Boolean = false,
    /** Home and work, and the places that were added. */
    val places: List<SavedPlace> = emptyList(),
    /** How many automations wait for arriving at a place or leaving it, by its id. */
    val placesWaitedFor: Map<String, Int> = emptyMap(),
    /** The file of Wikipedia, and what is wrong with one that was just picked and was not taken. */
    val wiki: WikiFile = WikiFile.None,
    val wikiRefused: WikiFile? = null,
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    val updateMode: UpdateMode = UpdateMode.AUTOMATIC,
    val version: String = "",
    /** The packs in use: those inside the APK, and those that were added. */
    val packs: Int = 0,
    /** Where zmanim are calculated when a request names no city (candle lighting, havdalah, the Hebrew date). */
    val zmanimCity: ZmanimPlace = ZmanimPlaces.JERUSALEM,
    /** Zmanim "לפי המיקום": [zmanimCity] is then where the phone was last found (Jerusalem until it is found). */
    val zmanimHere: Boolean = false,
    /** The height that the app knows for [zmanimCity], in meters; the one in use may be the user's own. */
    val zmanimHeightKnown: Int = ZmanimPlaces.JERUSALEM.elevation.roundToInt(),
    /** What the dashboard's zmanim chip shows (docs/design/screens.md §1). */
    val homeZmanChip: HomeZmanChip = HomeZmanChip.NEXT,
)

@Immutable
data class SettingsActions(
    /** "גיבוי" (docs/platform/backup.md). */
    val backup: BackupActions = BackupActions(),
    /** Opens the app's own page in the system settings, where its use of the battery is. */
    val onAppDetails: () -> Unit = {},
    /** Opens "App blocker" ([SettingsUiState.appBlocker]). */
    val onAppBlocker: () -> Unit = {},
    /** Hides the warning that the phone stops the app, for good. */
    val onHideStopWarning: () -> Unit = {},
    val onSetDefaultAssistant: () -> Unit = {},
    val onEngine: (String?) -> Unit = {},
    val onAutoListen: (Boolean) -> Unit = {},
    val onVoiceReplies: (VoiceReplies) -> Unit = {},
    val onCheckVoice: () -> Unit = {},
    /** Says a text aloud, as an answer is said. */
    val onSpeakSample: (String) -> Unit = {},
    /** Opens the phone's own settings of text-to-speech. */
    val onSpeechOutput: () -> Unit = {},
    /** Keeps the app of a "ברירות מחדל" row: an id, [ChoiceStore.ASK], or null for the default. */
    val onDefaultApp: (key: String, value: String?) -> Unit = { _, _ -> },
    val onVoiceDevice: (key: String, chosen: Boolean) -> Unit = { _, _ -> },
    /** Asks for Bluetooth access, so that the paired devices can be listed. */
    val onGrantBluetooth: () -> Unit = {},
    val onListenAfterQuestion: (Boolean) -> Unit = {},
    /** Keeps a hearing fix in place of another one; null for either is none. */
    val onHearing: (before: HeardFix?, after: HeardFix?) -> Unit = { _, _ -> },
    val onListeningSound: (Boolean) -> Unit = {},
    val onListeningVibration: (Boolean) -> Unit = {},
    /** Opens what chooses who answers this kind of headset. */
    val onHeadset: (HeadsetPress) -> Unit = {},
    val onOnboarding: () -> Unit = {},
    val onGrantMic: () -> Unit = {},
    val onGrantNotifications: () -> Unit = {},
    /** The zmanim of the day, from the page of their settings. */
    val onOpenZmanim: () -> Unit = {},
    val onOpenCalendar: () -> Unit = {},
    val onCalendar: (CalendarSettings) -> Unit = {},
    /** Asks to read the phone's own calendars. */
    val onGrantCalendar: () -> Unit = {},
    val onAlertStyle: (AlertStyle) -> Unit = {},
    /** Opens where the phone lets the app show an alert over the whole screen. */
    val onAllowFullScreen: () -> Unit = {},
    /** The packs, with their own search, updates and files (docs/design/screens.md §8). */
    val onOpenPacks: () -> Unit = {},
    val onPrivateWhileLocked: (Boolean) -> Unit = {},
    val onHistory: (Boolean) -> Unit = {},
    val onClearHistory: () -> Unit = {},
    val onOpenHistory: () -> Unit = {},
    val onDirectCalls: (Boolean) -> Unit = {},
    val onFindPhone: (Boolean) -> Unit = {},
    /** Opens the system screen of notification access. */
    val onNotificationAccess: () -> Unit = {},
    val onRootActions: (Boolean) -> Unit = {},
    /** Takes `WRITE_SECURE_SETTINGS` through root, with no computer. */
    val onTakeSecureSettings: () -> Unit = {},
    val onListenInBackground: (Boolean) -> Unit = {},
    val onOpenAutomations: () -> Unit = {},
    val onPauseAutomations: (Boolean) -> Unit = {},
    val places: PlaceActions = PlaceActions(),
    /** Opens the picker of files, for the file of Wikipedia. */
    val onPickWiki: () -> Unit = {},
    val onForgetWiki: () -> Unit = {},
    /** Opens in the browser the address that a file of Wikipedia is downloaded from. */
    val onDownloadWiki: (WikiDownload) -> Unit = {},
    val onUpdates: () -> Unit = {},
    val onChangelog: () -> Unit = {},
    val onUnderstanding: () -> Unit = {},
    val onLicenses: () -> Unit = {},
    /** Opens the code of the app, on the web. */
    val onSource: () -> Unit = {},
    val onCustomize: () -> Unit = {},
    /** "המסך הראשי": the dashboard's order, and what is in each part. */
    val onDashboard: () -> Unit = {},
    val onIcons: () -> Unit = {},
    val onZmanimCity: (String) -> Unit = {},
    val onZmanimByElevation: (Boolean) -> Unit = {},
    /** The height of the city in meters, or null for the one the app knows. */
    val onZmanimElevation: (Int?) -> Unit = {},
    val onHomeZmanChip: (HomeZmanChip) -> Unit = {},
)

/**
 * Settings (docs/design/screens.md §12): assistant role, speech, appearance, the city for zmanim, skill packs (import
 * with review, docs/platform/updates.md §8), privacy, updates and about.
 */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    actions: SettingsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialTopic: SettingsTopic? = null,
) {
    var topic by rememberSaveable { mutableStateOf(initialTopic) }
    var query by rememberSaveable { mutableStateOf("") }

    // Opened at a topic ("התאמה" on a skill's page), back from it leaves settings, to where it was opened from.
    fun up() {
        val shown = topic
        if (shown != null && shown == initialTopic) onBack() else topic = shown?.parent
    }
    val back = {
        when {
            query.isNotEmpty() -> query = ""
            topic != null -> up()
            else -> onBack()
        }
    }
    BackHandler(enabled = topic != null || query.isNotEmpty(), onBack = back)
    var explainStop by rememberSaveable { mutableStateOf(false) }
    var pickEngine by rememberSaveable { mutableStateOf(false) }
    var pickApp by rememberSaveable { mutableStateOf<DefaultAppKind?>(null) }
    var pickHeadset by rememberSaveable { mutableStateOf(false) }
    var pickCity by rememberSaveable { mutableStateOf(false) }
    // What is heard, of the fix that is open; empty for a new one.
    var openFix by rememberSaveable { mutableStateOf<String?>(null) }
    var pickChip by rememberSaveable { mutableStateOf(false) }
    var editPlace by rememberSaveable { mutableStateOf<String?>(null) }
    var showRootLog by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    // A topic that is a screen of its own opens it at once; the others are pages here.
    fun open(chosen: SettingsTopic) {
        query = ""
        when (chosen) {
            SettingsTopic.HOME -> actions.onCustomize()
            SettingsTopic.DASHBOARD -> actions.onDashboard()
            SettingsTopic.ICONS -> actions.onIcons()
            SettingsTopic.AUTOMATIONS -> actions.onOpenAutomations()
            SettingsTopic.SKILLS -> actions.onOpenPacks()
            else -> topic = chosen
        }
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            val shown = topic
            if (shown == null) {
                OzerTopBar(title = stringResource(R.string.home_settings), onBack = back)
            } else {
                OzerTopBar(title = stringResource(shown.title), onBack = back)
            }
        },
    ) { padding ->
        // A page opens at its top, and back from it the list of topics is where it was.
        val topics = rememberLazyListState()
        val page = rememberSaveable(topic, query, saver = LazyListState.Saver) { LazyListState() }
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Its own line, with room under it: the first row never touches the search. It is measured with the list, and
            // not in the top bar: there the list of topics was once measured without it on the way back, and moved.
            if (topic == null) {
                SearchPill(
                    query = query,
                    onQuery = { query = it },
                    placeholder = stringResource(R.string.settings_search),
                    clearLabel = stringResource(R.string.skills_search_clear),
                    modifier = Modifier
                        .padding(horizontal = OzerTheme.spacing.screen)
                        .padding(bottom = SEARCH_GAP),
                )
            }
            if (!state.loaded || (topic == SettingsTopic.VOICE && state.speechPending)) {
                LoadingPage()
                return@Column
            }
            LazyColumn(
                state = if (topic == null && query.isBlank()) topics else page,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                when (val shown = topic) {
                    null -> if (query.isBlank()) {
                        // One item with everything in it: a warning may come while the screen is open, and a list keeps its
                        // first item in place when one comes before it, which would leave the warning above the screen.
                        item("topics") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (state.forceStopped && !state.stopWarningHidden) {
                                    NoticeCard(
                                        icon = OzerIcons.Notifications,
                                        title = stringResource(R.string.settings_stopped_title),
                                        body = stringResource(R.string.settings_stopped_body),
                                        actionLabel = stringResource(R.string.settings_stopped_action),
                                        onAction = { explainStop = true },
                                        dismissLabel = stringResource(R.string.settings_stopped_hide),
                                        onDismiss = actions.onHideStopWarning,
                                        warning = true,
                                        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
                                    )
                                }
                                if (!state.isDefaultAssistant) {
                                    RowGroup { DefaultAssistantRow(false, actions.onSetDefaultAssistant) }
                                }
                                SettingsTopic.groups.forEach { group ->
                                    RowGroup { group.forEach { TopicRow(it, state) { open(it) } } }
                                }
                            }
                        }
                    } else {
                        settingsSearchResults(query, ::open)
                    }

                    SettingsTopic.VOICE -> item("voice") {
                        VoicePage(
                            state = state,
                            actions = actions,
                            onPickEngine = { pickEngine = true },
                            onPickHeadset = { pickHeadset = true },
                            onHearing = { topic = SettingsTopic.HEARING },
                        )
                    }

                    SettingsTopic.HEARING -> item("hearing") {
                        HearingPage(state.hearing) { openFix = it?.heard.orEmpty() }
                    }

                    SettingsTopic.DEFAULTS -> item("defaults") {
                        DefaultAppRows(state.defaultApps) { pickApp = it }
                        GroupTitle(stringResource(R.string.settings_calls))
                        RowGroup {
                            SwitchRow(
                                title = stringResource(R.string.settings_direct_calls),
                                body = stringResource(R.string.settings_direct_calls_body),
                                checked = state.directCalls,
                                onChange = actions.onDirectCalls,
                            )
                            SwitchRow(
                                title = stringResource(R.string.settings_find_phone),
                                body = stringResource(R.string.settings_find_phone_body),
                                checked = state.findPhone,
                                onChange = actions.onFindPhone,
                            )
                        }
                        GroupTitle(stringResource(R.string.settings_places))
                        PlaceRows(state.places, onPlace = { editPlace = it?.id ?: NEW_PLACE })
                    }

                    SettingsTopic.CALENDAR -> item("calendar") {
                        CalendarPage(state, actions, onPickCity = { pickCity = true }, onPickChip = { pickChip = true })
                    }

                    SettingsTopic.WIKI -> item("wiki") { WikiPage(state, actions) }

                    // Screens of their own ([open]); a route to one of them goes to its screen too.
                    SettingsTopic.HOME, SettingsTopic.DASHBOARD, SettingsTopic.ICONS, SettingsTopic.AUTOMATIONS,
                    SettingsTopic.SKILLS,
                    -> Unit

                    SettingsTopic.PRIVACY -> item("privacy") {
                        PrivacyPage(
                            state = state,
                            actions = actions,
                            onExplainStop = { explainStop = true },
                            onClear = { confirmClear = true },
                            onAdvanced = { topic = SettingsTopic.ADVANCED },
                        )
                    }

                    SettingsTopic.ADVANCED -> item("advanced") {
                        AdvancedPage(state, actions, onRootLog = { showRootLog = true })
                    }

                    SettingsTopic.ABOUT -> item("about") { AboutPage(state, actions) }
                }
                topic?.let { shown -> item("also-say") { AlsoSay(state.alsoSay[shown]) } }
            }
        }
    }
    if (explainStop) {
        ForceStopDialog(
            warned = state.forceStopped && !state.stopWarningHidden,
            onAppDetails = {
                explainStop = false
                actions.onAppDetails()
            },
            onAppBlocker = {
                explainStop = false
                actions.onAppBlocker()
            }.takeIf { state.appBlocker },
            onDismiss = { explainStop = false },
        )
    }
    state.defaultApps?.firstOrNull { it.kind == pickApp }?.let { choice ->
        DefaultAppDialog(
            choice = choice,
            onPick = { value ->
                actions.onDefaultApp(choice.key, value)
                pickApp = null
            },
            onDismiss = { pickApp = null },
        )
    }
    if (pickEngine) {
        EngineDialog(
            engines = state.engines,
            selected = state.engine,
            onPick = {
                pickEngine = false
                actions.onEngine(it)
            },
            onDismiss = { pickEngine = false },
        )
    }
    openFix?.let { heard ->
        val fix = state.hearing.firstOrNull { it.heard == heard }
        val keep = { after: HeardFix? ->
            openFix = null
            actions.onHearing(fix, after)
        }
        HearingDialog(fix, onSave = keep, onDelete = { keep(null) }, onDismiss = { openFix = null })
    }
    if (pickHeadset) {
        // It stays open while Android asks, and then shows who was chosen.
        HeadsetDialog(state.headset, onChoose = actions.onHeadset, onDismiss = { pickHeadset = false })
    }
    if (pickChip) {
        AlertDialog(
            onDismissRequest = { pickChip = false },
            title = { Text(stringResource(R.string.settings_home_chip)) },
            text = {
                Column {
                    HomeZmanChip.entries.forEach { chip ->
                        RadioRow(stringResource(chipLabel(chip)), chip == state.homeZmanChip) {
                            pickChip = false
                            actions.onHomeZmanChip(chip)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickChip = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
    if (showRootLog) {
        AlertDialog(
            onDismissRequest = { showRootLog = false },
            title = { Text(stringResource(R.string.settings_root_log)) },
            text = {
                val lines = state.rootLog.ifEmpty { listOf(stringResource(R.string.settings_root_log_empty)) }
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(lines) { line -> Text(line, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRootLog = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
    editPlace?.let { id ->
        val close = { editPlace = null }
        PlacePanel(
            place = state.places.firstOrNull { it.id == id },
            places = state.places,
            actions = actions.places.andThen(close),
            onDismiss = close,
            waiting = state.placesWaitedFor[id] ?: 0,
        )
    }
    if (pickCity) {
        CityDialog(
            selected = if (state.zmanimHere) ZmanimPlaces.HERE else state.zmanimCity.id,
            onPick = {
                pickCity = false
                actions.onZmanimCity(it)
            },
            onDismiss = { pickCity = false },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.settings_clear_history)) },
            text = { Text(stringResource(R.string.settings_clear_history_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    actions.onClearHistory()
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/**
 * How to keep the phone from stopping the app: Android's own setting, and the list that many manufacturers add. On a
 * phone whose list is known ([onAppBlocker]) that one comes first, by its own words and with a button that opens it.
 * When the dialog was opened from the warning ([warned]), also when that goes away.
 */
@Composable
private fun ForceStopDialog(
    warned: Boolean,
    onAppDetails: () -> Unit,
    onAppBlocker: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_stopped_how)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (onAppBlocker != null) Text(stringResource(R.string.settings_stopped_blocker))
                Text(stringResource(R.string.settings_stopped_battery))
                if (onAppBlocker == null) Text(stringResource(R.string.settings_stopped_maker))
                if (warned) Text(stringResource(R.string.settings_stopped_until))
            }
        },
        confirmButton = {
            if (onAppBlocker != null) {
                TextButton(onClick = onAppBlocker) { Text(stringResource(R.string.settings_stopped_open_blocker)) }
            }
            TextButton(onClick = onAppDetails) { Text(stringResource(R.string.settings_stopped_open)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

/** Whether this app is the phone's assistant; while it is not, a row that stands out and opens Android's choice of one. */
@Composable
private fun DefaultAssistantRow(isDefault: Boolean, onSetDefault: () -> Unit) {
    if (isDefault) {
        GroupRow(
            icon = OzerIcons.CheckCircle,
            title = stringResource(R.string.settings_default_title),
            detail = stringResource(R.string.settings_default_yes),
            trailingIcon = OzerIcons.Forward,
            onClick = onSetDefault,
        )
    } else {
        GroupRow(
            icon = OzerIcons.Sparkle,
            title = stringResource(R.string.settings_default_action),
            detail = stringResource(R.string.settings_default_body),
            tone = RowTone.NOTICE,
            strong = true,
            trailingIcon = OzerIcons.Forward,
            onClick = onSetDefault,
        )
    }
}

/** "דיבור והקשבה": the assistant's role, how it listens, and when it answers aloud. */
@Composable
private fun VoicePage(
    state: SettingsUiState,
    actions: SettingsActions,
    onPickEngine: () -> Unit,
    onPickHeadset: () -> Unit,
    onHearing: () -> Unit,
) {
    RowGroup {
        DefaultAssistantRow(state.isDefaultAssistant, actions.onSetDefaultAssistant)
        if (!state.micGranted) {
            AccessRow(
                title = stringResource(R.string.settings_mic),
                detail = stringResource(R.string.settings_mic_body),
                onGrant = actions.onGrantMic,
            )
        }
    }
    GroupTitle(stringResource(R.string.settings_group_listening))
    RowGroup {
        SwitchRow(
            title = stringResource(R.string.settings_auto_listen),
            body = stringResource(R.string.settings_auto_listen_body),
            checked = state.autoListen,
            onChange = actions.onAutoListen,
        )
        SwitchRow(
            title = stringResource(R.string.settings_listen_after_question),
            body = stringResource(R.string.settings_listen_after_question_body),
            checked = state.listenAfterQuestion,
            onChange = actions.onListenAfterQuestion,
        )
        SwitchRow(
            title = stringResource(R.string.settings_listening_sound),
            body = stringResource(R.string.settings_listening_sound_body),
            checked = state.listeningSound,
            onChange = actions.onListeningSound,
        )
        SwitchRow(
            title = stringResource(R.string.settings_listening_vibration),
            body = stringResource(R.string.settings_listening_vibration_body),
            checked = state.listeningVibration,
            onChange = actions.onListeningVibration,
        )
        val ours = state.headset.values.all { it == HeadsetAnswer.Ours }
        SettingRow(
            title = stringResource(R.string.settings_headset),
            body = headsetSummary(state.headset),
            onClick = if (ours) null else onPickHeadset,
        )
        SettingRow(
            title = stringResource(R.string.settings_engine),
            body = state.engines.firstOrNull { it.flattened == state.engine }?.label
                ?: stringResource(R.string.settings_engine_default),
            onClick = onPickEngine,
        )
        SettingRow(
            title = stringResource(R.string.hearing_title),
            body = when (val count = state.hearing.size) {
                0 -> stringResource(R.string.hearing_none)
                1 -> stringResource(R.string.hearing_count_one)
                else -> stringResource(R.string.hearing_count, count)
            },
            onClick = onHearing,
        )
    }
    LaunchedEffect(Unit) { actions.onCheckVoice() }
    GroupTitle(stringResource(R.string.settings_speak_replies))
    RowGroup {
        if (state.voiceReplies != VoiceReplies.NEVER) {
            HebrewVoiceRow(state.hebrewVoice, actions.onSpeakSample, actions.onSpeechOutput)
        }
        VoiceReplies.entries.forEach { mode ->
            VoiceRepliesRow(mode, selected = state.voiceReplies == mode) { actions.onVoiceReplies(mode) }
        }
        if (state.voiceReplies == VoiceReplies.DEVICES) {
            state.voiceOutputs.forEach { output ->
                VoiceDeviceRow(output, chosen = output.key in state.voiceDevices) { chosen ->
                    actions.onVoiceDevice(output.key, chosen)
                }
            }
            if (!state.bluetoothListed) {
                SettingRow(
                    title = stringResource(R.string.settings_voice_bluetooth),
                    body = stringResource(R.string.settings_voice_bluetooth_body),
                    onClick = actions.onGrantBluetooth,
                )
            }
        }
    }
}

/** "הרשאות ופרטיות": what the app may use, what it keeps, and the page of advanced access. */
@Composable
private fun PrivacyPage(
    state: SettingsUiState,
    actions: SettingsActions,
    onExplainStop: () -> Unit,
    onClear: () -> Unit,
    onAdvanced: () -> Unit,
) {
    GroupTitle(stringResource(R.string.settings_group_access))
    RowGroup {
        AccessRow(
            title = stringResource(R.string.onboarding_mic),
            detail = stringResource(
                if (state.micGranted) R.string.settings_access_mic else R.string.settings_mic_body,
            ),
            given = state.micGranted,
            onGrant = actions.onGrantMic,
        )
        AccessRow(
            title = stringResource(R.string.onboarding_notifications),
            detail = stringResource(
                if (state.notificationsAllowed) {
                    R.string.settings_access_post
                } else {
                    R.string.settings_access_post_missing
                },
            ),
            given = state.notificationsAllowed,
            onGrant = actions.onGrantNotifications,
        )
        if (state.automationsMissing > 0) {
            AccessRow(
                title = stringResource(R.string.settings_topic_automations),
                detail = if (state.automationsMissing == 1) {
                    stringResource(R.string.settings_access_automation)
                } else {
                    stringResource(R.string.settings_access_automations, state.automationsMissing)
                },
                action = stringResource(R.string.settings_access_show),
                onGrant = actions.onOpenAutomations,
            )
        }
        SettingRow(
            title = stringResource(R.string.settings_notifications),
            body = stringResource(
                if (state.notificationAccess) {
                    R.string.settings_notifications_on
                } else {
                    R.string.settings_notifications_off
                },
            ),
            onClick = actions.onNotificationAccess,
        )
        SettingRow(
            title = stringResource(R.string.settings_background),
            body = stringResource(
                if (state.forceStopped) R.string.settings_background_stopped else R.string.settings_background_body,
            ),
            onClick = onExplainStop,
        )
    }
    GroupTitle(stringResource(R.string.settings_privacy))
    RowGroup {
        SwitchRow(
            title = stringResource(R.string.settings_private_locked),
            body = stringResource(R.string.settings_private_locked_body),
            checked = state.privateWhileLocked,
            onChange = actions.onPrivateWhileLocked,
        )
        SwitchRow(
            title = stringResource(R.string.settings_history),
            body = stringResource(R.string.settings_history_body),
            checked = state.historyEnabled,
            onChange = actions.onHistory,
        )
        SettingRow(
            title = stringResource(R.string.settings_open_history),
            body = stringResource(R.string.settings_open_history_body),
            onClick = actions.onOpenHistory,
        )
        SettingRow(title = stringResource(R.string.settings_clear_history), body = null, onClick = onClear)
    }
    Spacer(Modifier.height(12.dp))
    RowGroup {
        SettingRow(
            title = stringResource(R.string.settings_advanced),
            body = stringResource(R.string.settings_advanced_body),
            onClick = onAdvanced,
        )
    }
}

@Composable
private fun AdvancedPage(state: SettingsUiState, actions: SettingsActions, onRootLog: () -> Unit) {
    RowGroup {
        if (state.rootAvailable) {
            SwitchRow(
                title = stringResource(R.string.settings_root),
                body = stringResource(
                    if (state.rootRefused) R.string.settings_root_refused else R.string.settings_root_body,
                ),
                checked = state.rootActions,
                onChange = actions.onRootActions,
            )
            SettingRow(
                title = stringResource(R.string.settings_root_log),
                body = state.rootLog.firstOrNull() ?: stringResource(R.string.settings_root_log_empty),
                onClick = onRootLog,
            )
        } else {
            SettingRow(
                title = stringResource(R.string.settings_root),
                body = stringResource(R.string.settings_root_none),
                onClick = null,
            )
        }
        val takes = !state.secureSettings && state.rootAvailable
        SettingRow(
            title = stringResource(R.string.settings_secure),
            body = stringResource(
                when {
                    state.secureSettings -> R.string.settings_secure_on
                    takes && state.secureRefused -> R.string.settings_root_refused
                    takes -> R.string.settings_secure_root
                    else -> R.string.settings_secure_off
                },
            ),
            onClick = actions.onTakeSecureSettings.takeIf { takes },
        )
    }
    // The adb command, only here and only without root, with a button that copies it (docs/design/screens.md §12).
    if (!state.secureSettings && !state.rootAvailable && state.grantCommand.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        AdbCommand(state.grantCommand)
    }
}

@Composable
private fun AboutPage(state: SettingsUiState, actions: SettingsActions) {
    AboutApp(state.version)
    RowGroup {
        val channel = stringResource(
            if (state.updateChannel == UpdateChannel.STABLE) {
                R.string.settings_channel_stable
            } else {
                R.string.settings_channel_beta
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_updates_row),
            body = when (state.updateMode) {
                UpdateMode.OFF -> stringResource(R.string.settings_updates_off)

                UpdateMode.AUTOMATIC -> stringResource(
                    R.string.settings_updates_body,
                    channel,
                    stringResource(R.string.settings_updates_automatic),
                )

                UpdateMode.ASK -> stringResource(
                    R.string.settings_updates_body,
                    channel,
                    stringResource(R.string.settings_updates_ask),
                )
            },
            onClick = actions.onUpdates,
        )
        SettingRow(
            title = stringResource(R.string.changelog_title),
            body = stringResource(R.string.changelog_body),
            onClick = actions.onChangelog,
        )
        SettingRow(
            title = stringResource(R.string.understanding_title),
            body = stringResource(R.string.understanding_body),
            onClick = actions.onUnderstanding,
        )
        SettingRow(
            title = stringResource(R.string.settings_onboarding),
            body = stringResource(R.string.settings_onboarding_body),
            onClick = actions.onOnboarding,
        )
        SettingRow(
            title = stringResource(R.string.licenses_title),
            body = stringResource(R.string.licenses_body),
            onClick = actions.onLicenses,
        )
        GroupRow(
            title = stringResource(R.string.about_source),
            detail = ltr(UpdateSources.REPOSITORY.removePrefix("https://")),
            trailingIcon = OzerIcons.OpenInNew,
            onClick = actions.onSource,
        )
        SettingRow(
            title = stringResource(R.string.settings_offline),
            body = stringResource(R.string.settings_offline_body),
            onClick = null,
        )
    }
    BackupRows(actions.backup)
}

/** The app itself: its icon, its name, its [version] and what it is. */
@Composable
private fun AboutApp(version: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(top = 10.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(colorResource(R.color.launcher_background)),
            contentAlignment = Alignment.Center,
        ) {
            // The picture of an adaptive icon is half as large again as what is seen of it.
            Image(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.requiredSize(108.dp),
            )
        }
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 10.dp),
        )
        // "0.4.0-beta.1" starts in digits and goes on in Latin letters: Hebrew text would turn it around.
        Text(
            stringResource(R.string.about_version, ltr(version)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.about_what),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** An access the app asks for: a check once it is [given], and until then a row in the error colors that asks for it. */
@Composable
private fun AccessRow(
    title: String,
    detail: String,
    onGrant: () -> Unit,
    given: Boolean = false,
    action: String = stringResource(R.string.onboarding_allow),
) {
    if (given) {
        GroupRow(
            title = title,
            detail = detail,
            trailing = {
                Icon(
                    painterResource(OzerIcons.CheckCircle),
                    contentDescription = stringResource(R.string.settings_access_given),
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
        )
    } else {
        GroupRow(
            title = title,
            detail = detail,
            tone = RowTone.ERROR,
            trailing = { RowButton(action, RowTone.ERROR) },
            onClick = onGrant,
        )
    }
}

/** A setting that opens something, inside a [RowGroup]; without [onClick], a fact. */
@Composable
internal fun SettingRow(title: String, body: String?, onClick: (() -> Unit)?) {
    GroupRow(
        title = title,
        detail = body,
        trailingIcon = OzerIcons.Forward.takeIf { onClick != null },
        onClick = onClick,
    )
}

/** A setting turned on and off by the whole row, inside a [RowGroup]. */
@Composable
internal fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    GroupSwitchRow(title = title, detail = body, checked = checked, onChange = onChange)
}

@Composable
private fun EngineDialog(
    engines: List<SpeechEngine>,
    selected: String?,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_engine)) },
        text = {
            Column {
                RadioRow(stringResource(R.string.settings_engine_default), selected == null) { onPick(null) }
                engines.forEach { engine ->
                    RadioRow(engine.label, selected == engine.flattened) { onPick(engine.flattened) }
                }
                if (engines.isEmpty()) {
                    Text(
                        stringResource(R.string.settings_engine_none),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

/** The second line of a "ברירות מחדל" row. */
@Composable
private fun defaultAppLabel(choice: DefaultAppChoice): String = when (val current = choice.current) {
    is DefaultAppChoice.Current.App -> current.label
    DefaultAppChoice.Current.Asks -> stringResource(R.string.settings_default_ask)
    DefaultAppChoice.Current.Android -> stringResource(choice.kind.unset)
    DefaultAppChoice.Current.Nothing -> stringResource(R.string.settings_default_nothing)
}

/**
 * The apps of one kind. A pack with a default lists it among them; one without starts with Android's own choice. "לשאול
 * בכל פעם" only where the pack has a question to ask.
 */
@Composable
private fun DefaultAppDialog(choice: DefaultAppChoice, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val chosen = choice.chosen?.takeIf { id -> id == ChoiceStore.ASK || choice.options.any { it.id == id } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(choice.kind.title)) },
        text = {
            Column {
                if (choice.defaultId == null) {
                    RadioRow(stringResource(choice.kind.unset), chosen == null) { onPick(null) }
                }
                choice.options.forEach { option ->
                    val selected = chosen == option.id || (chosen == null && option.id == choice.defaultId)
                    RadioRow(option.label, selected) { onPick(option.id) }
                }
                if (choice.canAsk) {
                    RadioRow(stringResource(R.string.settings_default_ask), chosen == ChoiceStore.ASK) {
                        onPick(ChoiceStore.ASK)
                    }
                }
                Text(
                    stringResource(
                        if (choice.kind.apps) {
                            R.string.settings_default_installed
                        } else {
                            R.string.settings_default_music_kind_body
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@StringRes
internal fun chipLabel(chip: HomeZmanChip): Int = when (chip) {
    HomeZmanChip.NEXT -> R.string.settings_home_chip_next
    HomeZmanChip.CANDLES -> R.string.settings_home_chip_candles
    HomeZmanChip.OFF -> R.string.settings_home_chip_off
}

/** "לפי המיקום: טייבה", or the city's name. */
@Composable
internal fun cityLabel(state: SettingsUiState): String = when {
    !state.zmanimHere -> state.zmanimCity.name
    state.zmanimCity.name.isBlank() -> stringResource(R.string.settings_zmanim_here)
    else -> stringResource(R.string.settings_zmanim_here_at, state.zmanimCity.name)
}

/** "לפי המיקום", then the places of `:core:builtins` in Israel and abroad, scrolled to the chosen one. */
@Composable
private fun CityDialog(selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val groups = ZmanimPlaces.ALL.partition { it.inIsrael }
    val rows: List<ZmanimPlace?> = listOf(null) + groups.first + listOf(null) + groups.second
    val start = rows.indexOfFirst { it?.id == selected }.coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (start - 1).coerceAtLeast(0))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_zmanim_city)) },
        text = {
            LazyColumn(state = list, modifier = Modifier.heightIn(max = 420.dp)) {
                item(ZmanimPlaces.HERE) {
                    RadioRow(stringResource(R.string.settings_zmanim_here), selected == ZmanimPlaces.HERE) {
                        onPick(ZmanimPlaces.HERE)
                    }
                }
                itemsIndexed(rows, key = { index, place -> place?.id ?: "group-$index" }) { index, place ->
                    if (place == null) {
                        val group = if (index == 0) R.string.settings_zmanim_israel else R.string.settings_zmanim_abroad
                        Text(
                            stringResource(group),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(top = if (index == 0) 0.dp else 12.dp, bottom = 4.dp)
                                .semantics { heading() },
                        )
                    } else {
                        RadioRow(place.name, place.id == selected) { onPick(place.id) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

/** The place that is being added, among the ids of those that are there. */
private const val NEW_PLACE = ""

/**
 * The apps that are opened, each kind with the one that is chosen. Until they were read ([choices] is null) the rows
 * hold their place without it, so that what is under them does not move away from a finger.
 */
@Composable
private fun DefaultAppRows(choices: List<DefaultAppChoice>?, onPick: (DefaultAppKind) -> Unit) {
    if (choices?.isEmpty() == true) return
    GroupTitle(stringResource(R.string.settings_default_apps))
    RowGroup {
        if (choices == null) {
            for (kind in DefaultAppKind.entries) SettingRow(stringResource(kind.title), body = " ", onClick = null)
        } else {
            for (choice in choices) {
                SettingRow(
                    title = stringResource(choice.kind.title),
                    body = defaultAppLabel(choice),
                    onClick = { onPick(choice.kind) }.takeIf { choice.possible },
                )
            }
        }
    }
}

/** The saved places, each with what is saved for it, and a new one. */
@Composable
private fun PlaceRows(places: List<SavedPlace>, onPlace: (SavedPlace?) -> Unit) {
    RowGroup {
        for (place in places) {
            val position = stringResource(R.string.place_position).takeIf { place.position != null }
            GroupRow(
                title = place.words.name,
                detail = listOfNotNull(place.address, position).joinToString(" · ")
                    .ifEmpty { stringResource(R.string.place_unknown) },
                plainIcon = place.icon,
                trailingIcon = OzerIcons.Forward,
                onClick = { onPlace(place) },
            )
        }
        GroupRow(
            title = stringResource(R.string.place_add),
            plainIcon = OzerIcons.Add,
            tone = RowTone.ACTION,
            onClick = { onPlace(null) },
        )
    }
}

/**
 * Says a sample of the answers' voice, or what the phone is missing for one. The sample is there while that is checked
 * ([voice] is null), which takes the phone's engine a while: the rows under it do not move when it answers.
 */
@Composable
private fun HebrewVoiceRow(voice: HebrewVoice?, onSample: (String) -> Unit, onOpen: () -> Unit) {
    when (voice) {
        null, HebrewVoice.READY -> {
            val sample = stringResource(R.string.settings_voice_sample_text)
            GroupRow(
                title = stringResource(R.string.settings_voice_sample),
                icon = OzerIcons.Volume,
                onClick = { onSample(sample) },
            )
        }

        HebrewVoice.NO_HEBREW, HebrewVoice.NO_ENGINE -> {
            val none = voice == HebrewVoice.NO_ENGINE
            GroupRow(
                title = stringResource(
                    if (none) R.string.settings_voice_no_engine else R.string.settings_voice_no_hebrew,
                ),
                detail = stringResource(
                    if (none) R.string.settings_voice_no_engine_body else R.string.settings_voice_no_hebrew_body,
                ),
                icon = OzerIcons.Report,
                tone = RowTone.NOTICE,
                trailingIcon = OzerIcons.Forward,
                onClick = onOpen,
            )
        }
    }
}

/** One choice of "תשובה בקול", with what it means under it. */
@Composable
private fun VoiceRepliesRow(mode: VoiceReplies, selected: Boolean, onClick: () -> Unit) {
    val (title, body) = when (mode) {
        VoiceReplies.ALWAYS -> R.string.settings_voice_always to R.string.settings_voice_always_body
        VoiceReplies.SPOKEN -> R.string.settings_voice_spoken to R.string.settings_voice_spoken_body
        VoiceReplies.DEVICES -> R.string.settings_voice_devices to R.string.settings_voice_devices_body
        VoiceReplies.NEVER -> R.string.settings_voice_never to R.string.settings_voice_never_body
    }
    GroupRow(
        title = stringResource(title),
        detail = stringResource(body),
        leading = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    )
}

/** An output "תשובה בקול" can be limited to, chosen by the whole row, and whether it is connected now. */
@Composable
private fun VoiceDeviceRow(output: VoiceOutput, chosen: Boolean, onChange: (Boolean) -> Unit) {
    val icon = when {
        output.key == VoiceReplies.WIRED -> OzerIcons.Headphones
        output.kind == "car" -> OzerIcons.Car
        output.kind == "headphones" -> OzerIcons.Headphones
        else -> OzerIcons.Bluetooth
    }
    GroupRow(
        title = output.name ?: stringResource(R.string.settings_voice_wired),
        detail = if (output.connected) stringResource(R.string.settings_voice_connected) else null,
        leading = { Checkbox(checked = chosen, onCheckedChange = null) },
        trailingIcon = icon,
        modifier = Modifier.toggleable(value = chosen, role = Role.Checkbox, onValueChange = onChange),
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Under the search of settings, over the first row. */
private val SEARCH_GAP = 16.dp

/** A topic in the list: its icon and name, what is set there now at the end, and under the name what is missing. */
@Composable
private fun TopicRow(topic: SettingsTopic, state: SettingsUiState, onOpen: () -> Unit) {
    GroupRow(
        icon = topic.icon,
        title = stringResource(topic.title),
        detail = topicProblem(topic, state),
        detailColor = MaterialTheme.colorScheme.error,
        value = topicValue(topic, state),
        onClick = onOpen,
    )
}

/** The settings a search found, each with its topic; a tap opens the topic. */
private fun LazyListScope.settingsSearchResults(query: String, onOpen: (SettingsTopic) -> Unit) {
    item("search") {
        val context = LocalContext.current
        val found = remember(query) { searchSettings(query, context::getString) }
        if (found.isEmpty()) {
            EmptyState(
                icon = OzerIcons.Search,
                title = stringResource(R.string.settings_search_none),
                body = stringResource(R.string.settings_search_none_body),
            )
        } else {
            RowGroup {
                found.forEach { entry ->
                    val topic = entry.topic.parent ?: entry.topic
                    val where = if (entry.topic.parent == null) {
                        stringResource(topic.title)
                    } else {
                        stringResource(
                            R.string.settings_search_in,
                            stringResource(topic.title),
                            stringResource(entry.topic.title),
                        )
                    }
                    SettingRow(title = stringResource(entry.title), body = where, onClick = { onOpen(entry.topic) })
                }
            }
        }
    }
}

/** A command to run from a computer, left to right in a monospaced box, with a button that copies it. */
@Composable
private fun AdbCommand(command: String) {
    val clipboard = LocalClipboardManager.current
    Surface(
        shape = OzerTheme.shapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                // One line, which scrolls: a command broken in the middle of a word is hard to read and to type.
                Text(
                    command,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    softWrap = false,
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                )
            }
            TextButton(onClick = { clipboard.setText(AnnotatedString(command)) }) {
                Text(stringResource(R.string.settings_copy))
            }
        }
    }
}
