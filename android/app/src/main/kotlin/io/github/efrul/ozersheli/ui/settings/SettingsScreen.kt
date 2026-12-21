@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.prefs.HomeZmanChip
import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import io.github.efrul.ozersheli.data.prefs.UpdateMode
import io.github.efrul.ozersheli.data.prefs.VoiceReplies
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.ChoiceStore
import io.github.efrul.ozersheli.packs.InstalledPack
import io.github.efrul.ozersheli.platform.HeadsetAnswer
import io.github.efrul.ozersheli.platform.HeadsetPress
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.platform.VoiceOutput
import io.github.efrul.ozersheli.stt.SpeechEngine
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.NoticeCard
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.SectionTitle
import io.github.efrul.ozersheli.ui.skills.AlsoSay

@Immutable
data class SettingsUiState(
    /** The app was force-stopped, and its alarms cleared (docs/platform/automation.md §2): a warning on top. */
    val forceStopped: Boolean = false,
    val isDefaultAssistant: Boolean = false,
    val engines: List<SpeechEngine> = emptyList(),
    val engine: String? = null,
    val autoListen: Boolean = true,
    /** "אפשר גם לומר" at the end of a topic: a sentence that passes its pack's tests (docs/design/screens.md §8). */
    val alsoSay: Map<SettingsTopic, String> = emptyMap(),
    /** "ברירות מחדל" (U28): which app navigation, music, messages and the calendar open. */
    val defaultApps: List<DefaultAppChoice> = emptyList(),
    /** "תשובה בקול" (U29): always, only with one of [voiceDevices] connected, or never. */
    val voiceReplies: VoiceReplies = VoiceReplies.ALWAYS,
    val voiceDevices: Set<String> = emptySet(),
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
    /** "בקשות פרטיות בטלפון נעול" (docs/platform/assistant.md §3.1). */
    val privateWhileLocked: Boolean = false,
    val historyEnabled: Boolean = true,
    /** "חיוג ישיר": on only with the setting and `CALL_PHONE` both. */
    val directCalls: Boolean = false,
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
    /** The saved addresses "נווט הביתה" and "נווט לעבודה" go to without Waze. */
    val homeAddress: String? = null,
    val workAddress: String? = null,
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    val updateMode: UpdateMode = UpdateMode.AUTOMATIC,
    val version: String = "",
    /** Packs inside the APK; they load without a signature check. */
    val builtinPacks: Int = 0,
    val importedPacks: List<InstalledPack> = emptyList(),
    /** Whether this build has the packs' public key (assets/keys/packs.pub). */
    val packKey: Boolean = true,
    /** Imported pack id → the version its last update replaced, for "חזרה לגרסה קודמת". */
    val previousVersions: Map<String, String> = emptyMap(),
    /** Built-in pack id → its version: removing an import with such an id brings the built-in version back. */
    val builtinVersions: Map<String, String> = emptyMap(),
    /** Where zmanim are calculated when a request names no city (candle lighting, havdalah, the Hebrew date). */
    val zmanimCity: ZmanimPlace = ZmanimPlaces.JERUSALEM,
    /** Zmanim "לפי המיקום": [zmanimCity] is then where the phone was last found (Jerusalem until it is found). */
    val zmanimHere: Boolean = false,
    /** What the dashboard's zmanim chip shows (docs/design/screens.md §1). */
    val homeZmanChip: HomeZmanChip = HomeZmanChip.NEXT,
)

@Immutable
data class SettingsActions(
    /** Opens the app's own page in the system settings, where its use of the battery is. */
    val onAppDetails: () -> Unit = {},
    val onSetDefaultAssistant: () -> Unit = {},
    val onEngine: (String?) -> Unit = {},
    val onAutoListen: (Boolean) -> Unit = {},
    val onVoiceReplies: (VoiceReplies) -> Unit = {},
    /** Keeps the app of a "ברירות מחדל" row: an id, [ChoiceStore.ASK], or null for the default. */
    val onDefaultApp: (key: String, value: String?) -> Unit = { _, _ -> },
    val onVoiceDevice: (key: String, chosen: Boolean) -> Unit = { _, _ -> },
    /** Asks for Bluetooth access, so that the paired devices can be listed. */
    val onGrantBluetooth: () -> Unit = {},
    val onListenAfterQuestion: (Boolean) -> Unit = {},
    val onListeningSound: (Boolean) -> Unit = {},
    val onListeningVibration: (Boolean) -> Unit = {},
    /** Opens what chooses who answers this kind of headset. */
    val onHeadset: (HeadsetPress) -> Unit = {},
    val onOnboarding: () -> Unit = {},
    val onGrantMic: () -> Unit = {},
    val onPrivateWhileLocked: (Boolean) -> Unit = {},
    val onHistory: (Boolean) -> Unit = {},
    val onClearHistory: () -> Unit = {},
    val onOpenHistory: () -> Unit = {},
    val onDirectCalls: (Boolean) -> Unit = {},
    /** Opens the system screen of notification access. */
    val onNotificationAccess: () -> Unit = {},
    val onRootActions: (Boolean) -> Unit = {},
    val onListenInBackground: (Boolean) -> Unit = {},
    val onOpenAutomations: () -> Unit = {},
    val onPauseAutomations: (Boolean) -> Unit = {},
    /** `home` or `work`, and the address; blank removes it. */
    val onPlaceAddress: (String, String?) -> Unit = { _, _ -> },
    val onUpdates: () -> Unit = {},
    val onCustomize: () -> Unit = {},
    val onOpenSkills: () -> Unit = {},
    val onImportPack: () -> Unit = {},
    val onRemovePack: (String) -> Unit = {},
    val onRollbackPack: (String) -> Unit = {},
    val onInstallPack: () -> Unit = {},
    val onDismissImport: () -> Unit = {},
    val onZmanimCity: (String) -> Unit = {},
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
    packImport: PackImportUi? = null,
    initialTopic: SettingsTopic? = null,
) {
    var topic by rememberSaveable { mutableStateOf(initialTopic) }
    var query by rememberSaveable { mutableStateOf("") }

    // Opened at a topic ("התאמה" on a skill's page), back from it leaves settings, to where it was opened from.
    fun up() {
        val shown = topic
        if (shown != null && shown == initialTopic) onBack() else topic = shown?.parent
    }
    BackHandler(enabled = topic != null || query.isNotEmpty()) {
        if (query.isNotEmpty()) query = "" else up()
    }
    var explainStop by remember { mutableStateOf(false) }
    var pickEngine by remember { mutableStateOf(false) }
    var pickApp by remember { mutableStateOf<DefaultAppKind?>(null) }
    var pickHeadset by remember { mutableStateOf(false) }
    var pickCity by remember { mutableStateOf(false) }
    var pickChip by remember { mutableStateOf(false) }
    var editPlace by remember { mutableStateOf<String?>(null) }
    var showRootLog by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<InstalledPack?>(null) }
    var confirmRollback by remember { mutableStateOf<InstalledPack?>(null) }
    Scaffold(
        modifier = modifier,
        topBar = {
            val shown = topic
            if (shown == null) {
                SettingsSearchBar(query = query, onQuery = { query = it }, onBack = onBack)
            } else {
                OzerTopBar(title = stringResource(shown.title), onBack = ::up)
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            when (val shown = topic) {
                null -> if (query.isBlank()) {
                    item("warnings") {
                        Column {
                            // One item with the warnings in it: the state is read after the screen opens, and a list keeps
                            // its first item in place when one comes before it, which would leave a warning above the screen.
                            if (state.forceStopped) ForceStopWarning(onExplain = { explainStop = true })
                            if (!state.isDefaultAssistant) DefaultAssistantCard(false, actions.onSetDefaultAssistant)
                        }
                    }
                    itemsIndexed(SettingsTopic.listed, key = { _, it -> "topic-" + it.name }) { index, listed ->
                        TopicRow(listed, topicSummary(listed, state), index, SettingsTopic.listed.size) {
                            topic = listed
                        }
                    }
                } else {
                    settingsSearchResults(query) { found ->
                        query = ""
                        topic = found
                    }
                }

                SettingsTopic.VOICE -> {
                    item("assistant") { DefaultAssistantCard(state.isDefaultAssistant, actions.onSetDefaultAssistant) }
                    item("engine") {
                        val label = state.engines.firstOrNull { it.flattened == state.engine }?.label
                            ?: stringResource(R.string.settings_engine_default)
                        SettingRow(
                            title = stringResource(R.string.settings_engine),
                            body = label,
                            onClick = { pickEngine = true },
                        )
                    }
                    item("auto-listen") {
                        SwitchRow(
                            title = stringResource(R.string.settings_auto_listen),
                            body = stringResource(R.string.settings_auto_listen_body),
                            checked = state.autoListen,
                            onChange = actions.onAutoListen,
                        )
                    }
                    item("voice-replies-title") { SectionTitle(stringResource(R.string.settings_speak_replies)) }
                    items(VoiceReplies.entries, key = { "voice-replies-${it.name}" }) { mode ->
                        VoiceRepliesRow(mode, selected = state.voiceReplies == mode) { actions.onVoiceReplies(mode) }
                    }
                    if (state.voiceReplies == VoiceReplies.DEVICES) {
                        items(state.voiceOutputs, key = { "voice-device-${it.key}" }) { output ->
                            VoiceDeviceRow(output, chosen = output.key in state.voiceDevices) { chosen ->
                                actions.onVoiceDevice(output.key, chosen)
                            }
                        }
                        if (!state.bluetoothListed) {
                            item("voice-bluetooth") {
                                SettingRow(
                                    title = stringResource(R.string.settings_voice_bluetooth),
                                    body = stringResource(R.string.settings_voice_bluetooth_body),
                                    onClick = actions.onGrantBluetooth,
                                )
                            }
                        }
                    }
                    item("listen-after-question") {
                        SwitchRow(
                            title = stringResource(R.string.settings_listen_after_question),
                            body = stringResource(R.string.settings_listen_after_question_body),
                            checked = state.listenAfterQuestion,
                            onChange = actions.onListenAfterQuestion,
                        )
                    }
                    item("listening-sound") {
                        SwitchRow(
                            title = stringResource(R.string.settings_listening_sound),
                            body = stringResource(R.string.settings_listening_sound_body),
                            checked = state.listeningSound,
                            onChange = actions.onListeningSound,
                        )
                    }
                    item("listening-vibration") {
                        SwitchRow(
                            title = stringResource(R.string.settings_listening_vibration),
                            body = stringResource(R.string.settings_listening_vibration_body),
                            checked = state.listeningVibration,
                            onChange = actions.onListeningVibration,
                        )
                    }
                    item("headset") {
                        val ours = state.headset.values.all { it == HeadsetAnswer.Ours }
                        SettingRow(
                            title = stringResource(R.string.settings_headset),
                            body = headsetSummary(state.headset),
                            onClick = if (ours) null else ({ pickHeadset = true }),
                        )
                    }
                    if (!state.micGranted) {
                        item("mic") {
                            SettingRow(
                                title = stringResource(R.string.settings_mic),
                                body = stringResource(R.string.settings_mic_body),
                                onClick = actions.onGrantMic,
                            )
                        }
                    }
                }

                SettingsTopic.DEFAULTS -> {
                    if (state.defaultApps.isNotEmpty()) {
                        item("apps-title") { SectionTitle(stringResource(R.string.settings_default_apps)) }
                    }
                    items(state.defaultApps, key = { "default-app-" + it.kind.name }) { choice ->
                        SettingRow(
                            title = stringResource(choice.kind.title),
                            body = defaultAppLabel(choice.current),
                            onClick = { pickApp = choice.kind },
                        )
                    }
                    item("calls-title") { SectionTitle(stringResource(R.string.settings_calls)) }
                    item("direct-calls") {
                        SwitchRow(
                            title = stringResource(R.string.settings_direct_calls),
                            body = stringResource(R.string.settings_direct_calls_body),
                            checked = state.directCalls,
                            onChange = actions.onDirectCalls,
                        )
                    }
                    item("places-title") { SectionTitle(stringResource(R.string.settings_places)) }
                    item("place-home") {
                        SettingRow(
                            title = stringResource(R.string.settings_place_home),
                            body = state.homeAddress ?: stringResource(R.string.settings_place_none),
                            onClick = { editPlace = HOME },
                        )
                    }
                    item("place-work") {
                        SettingRow(
                            title = stringResource(R.string.settings_place_work),
                            body = state.workAddress ?: stringResource(R.string.settings_place_none),
                            onClick = { editPlace = WORK },
                        )
                    }
                }

                SettingsTopic.HOME -> {
                    item("customize") {
                        SettingRow(
                            title = stringResource(R.string.customize_title),
                            body = stringResource(R.string.settings_appearance_body),
                            onClick = actions.onCustomize,
                        )
                    }
                }

                SettingsTopic.CALENDAR -> {
                    item("zmanim-city") {
                        SettingRow(
                            title = stringResource(R.string.settings_zmanim_city),
                            body = stringResource(R.string.settings_zmanim_city_body, cityLabel(state)),
                            onClick = { pickCity = true },
                        )
                    }
                    item("zmanim-chip") {
                        SettingRow(
                            title = stringResource(R.string.settings_home_chip),
                            body = stringResource(chipLabel(state.homeZmanChip)),
                            onClick = { pickChip = true },
                        )
                    }
                }

                SettingsTopic.AUTOMATIONS -> {
                    item("automations-open") {
                        SettingRow(
                            title = stringResource(R.string.automations_open),
                            body = null,
                            onClick = actions.onOpenAutomations,
                        )
                    }
                    item("automations-pause") {
                        SwitchRow(
                            title = stringResource(R.string.automations_pause_all),
                            body = stringResource(R.string.automations_pause_all_body),
                            checked = state.automationsPaused,
                            onChange = actions.onPauseAutomations,
                        )
                    }
                    item("listen-in-background") {
                        SwitchRow(
                            title = stringResource(R.string.settings_listen),
                            body = stringResource(
                                if (state.isDefaultAssistant) {
                                    R.string.settings_listen_assistant
                                } else {
                                    R.string.settings_listen_body
                                },
                            ),
                            checked = state.listenInBackground,
                            onChange = actions.onListenInBackground,
                        )
                    }
                }

                SettingsTopic.SKILLS -> {
                    item("packs-builtin") {
                        SettingRow(
                            title = stringResource(R.string.skills_all_skills),
                            body = stringResource(R.string.settings_packs_all_body, state.builtinPacks),
                            onClick = actions.onOpenSkills,
                        )
                    }
                    items(state.importedPacks, key = { "pack-" + it.id }) { pack ->
                        InstalledPackRow(
                            pack = pack,
                            onRemove = { confirmRemove = pack },
                            onRollback = if (pack.id in state.previousVersions) ({ confirmRollback = pack }) else null,
                        )
                    }
                    item("packs-import") {
                        SettingRow(
                            title = stringResource(R.string.settings_packs_import),
                            body = stringResource(
                                if (state.packKey) {
                                    R.string.settings_packs_import_body
                                } else {
                                    R.string.settings_packs_no_key
                                },
                            ),
                            onClick = actions.onImportPack,
                        )
                    }
                }

                SettingsTopic.PRIVACY -> {
                    item("notifications-title") { SectionTitle(stringResource(R.string.settings_notifications_title)) }
                    item("notification-access") {
                        val body = if (state.notificationAccess) {
                            R.string.settings_notifications_on
                        } else {
                            R.string.settings_notifications_off
                        }
                        SettingRow(
                            title = stringResource(R.string.settings_notifications),
                            body = stringResource(body),
                            onClick = actions.onNotificationAccess,
                        )
                    }
                    item("privacy-title") { SectionTitle(stringResource(R.string.settings_privacy)) }
                    item("private-while-locked") {
                        SwitchRow(
                            title = stringResource(R.string.settings_private_locked),
                            body = stringResource(R.string.settings_private_locked_body),
                            checked = state.privateWhileLocked,
                            onChange = actions.onPrivateWhileLocked,
                        )
                    }
                    item("history") {
                        SwitchRow(
                            title = stringResource(R.string.settings_history),
                            body = stringResource(R.string.settings_history_body),
                            checked = state.historyEnabled,
                            onChange = actions.onHistory,
                        )
                    }
                    item("open-history") {
                        SettingRow(
                            title = stringResource(R.string.settings_open_history),
                            body = stringResource(R.string.settings_open_history_body),
                            onClick = actions.onOpenHistory,
                        )
                    }
                    item("clear-history") {
                        SettingRow(
                            title = stringResource(R.string.settings_clear_history),
                            body = null,
                            onClick = { confirmClear = true },
                        )
                    }
                    item("advanced-open") {
                        SettingRow(
                            title = stringResource(R.string.settings_advanced),
                            body = topicSummary(SettingsTopic.ADVANCED, state),
                            onClick = { topic = SettingsTopic.ADVANCED },
                        )
                    }
                }

                SettingsTopic.ADVANCED -> {
                    item("root-actions") {
                        if (state.rootAvailable) {
                            SwitchRow(
                                title = stringResource(R.string.settings_root),
                                body = stringResource(
                                    if (state.rootRefused) {
                                        R.string.settings_root_refused
                                    } else {
                                        R.string.settings_root_body
                                    },
                                ),
                                checked = state.rootActions,
                                onChange = actions.onRootActions,
                            )
                        } else {
                            SettingRow(
                                title = stringResource(R.string.settings_root),
                                body = stringResource(R.string.settings_root_none),
                                onClick = null,
                            )
                        }
                    }
                    if (state.rootAvailable) {
                        item("root-log") {
                            SettingRow(
                                title = stringResource(R.string.settings_root_log),
                                body = state.rootLog.firstOrNull() ?: stringResource(R.string.settings_root_log_empty),
                                onClick = { showRootLog = true },
                            )
                        }
                    }
                    item("secure-settings") {
                        SettingRow(
                            title = stringResource(R.string.settings_secure),
                            body = stringResource(
                                if (state.secureSettings) R.string.settings_secure_on else R.string.settings_secure_off,
                            ),
                            onClick = null,
                        )
                        // The adb command, only here, with a button that copies it (docs/design/screens.md §12).
                        if (!state.secureSettings && state.grantCommand.isNotEmpty()) AdbCommand(state.grantCommand)
                    }
                }

                SettingsTopic.ABOUT -> {
                    item("updates-title") { SectionTitle(stringResource(R.string.settings_updates)) }
                    item("updates") {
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
                    }
                    item("about-title") { SectionTitle(stringResource(R.string.settings_about)) }
                    item("version") {
                        SettingRow(
                            title = stringResource(R.string.settings_version),
                            // "0.4.0-beta.1" starts in digits and goes on in Latin letters: Hebrew text would turn it around.
                            body = ltr(state.version),
                            onClick = null,
                        )
                    }
                    item("offline") {
                        SettingRow(
                            title = stringResource(R.string.settings_offline),
                            body = stringResource(R.string.settings_offline_body),
                            onClick = null,
                        )
                    }
                    item("onboarding") {
                        SettingRow(
                            title = stringResource(R.string.settings_onboarding),
                            body = stringResource(R.string.settings_onboarding_body),
                            onClick = actions.onOnboarding,
                        )
                    }
                }
            }
            topic?.let { shown -> item("also-say") { AlsoSay(state.alsoSay[shown]) } }
        }
    }
    if (explainStop) {
        ForceStopDialog(
            onAppDetails = {
                explainStop = false
                actions.onAppDetails()
            },
            onDismiss = { explainStop = false },
        )
    }
    state.defaultApps.firstOrNull { it.kind == pickApp }?.let { choice ->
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
    editPlace?.let { place ->
        PlaceDialog(
            place = place,
            current = if (place == WORK) state.workAddress else state.homeAddress,
            onSave = { address ->
                editPlace = null
                actions.onPlaceAddress(place, address)
            },
            onDismiss = { editPlace = null },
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
    confirmRemove?.let { pack ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text(stringResource(R.string.pack_remove_title, pack.name)) },
            text = {
                val builtin = state.builtinVersions[pack.id]
                Text(
                    if (builtin == null) {
                        stringResource(R.string.pack_remove_body)
                    } else {
                        stringResource(R.string.pack_remove_body_builtin, ltr(builtin))
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = null
                    actions.onRemovePack(pack.id)
                }) { Text(stringResource(R.string.pack_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    confirmRollback?.let { pack ->
        val previous = state.previousVersions[pack.id].orEmpty()
        AlertDialog(
            onDismissRequest = { confirmRollback = null },
            title = { Text(stringResource(R.string.pack_rollback_title, ltr(previous), pack.name)) },
            text = { Text(stringResource(R.string.pack_rollback_body, ltr(pack.version))) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRollback = null
                    actions.onRollbackPack(pack.id)
                }) { Text(stringResource(R.string.pack_rollback)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRollback = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    packImport?.let { PackImportDialog(it, onInstall = actions.onInstallPack, onDismiss = actions.onDismissImport) }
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

@Composable
private fun ForceStopWarning(onExplain: () -> Unit) {
    NoticeCard(
        icon = OzerIcons.Notifications,
        title = stringResource(R.string.settings_stopped_title),
        body = stringResource(R.string.settings_stopped_body),
        actionLabel = stringResource(R.string.settings_stopped_action),
        onAction = onExplain,
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
        warning = true,
    )
}

/** How to keep the phone from stopping the app: Android's own setting, and the list that many manufacturers add. */
@Composable
private fun ForceStopDialog(onAppDetails: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_stopped_how)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.settings_stopped_battery))
                Text(stringResource(R.string.settings_stopped_maker))
                Text(stringResource(R.string.settings_stopped_until))
            }
        },
        confirmButton = {
            TextButton(onClick = onAppDetails) { Text(stringResource(R.string.settings_stopped_open)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun DefaultAssistantCard(isDefault: Boolean, onSetDefault: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = OzerTheme.shapes.cardLarge,
        color = if (isDefault) colors.surfaceContainerLow else colors.primaryContainer,
        contentColor = if (isDefault) colors.onSurface else colors.onPrimaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconContainer(
                    icon = if (isDefault) OzerIcons.CheckCircle else OzerIcons.Sparkle,
                    size = 40.dp,
                    containerColor = if (isDefault) colors.primaryContainer else colors.primary,
                    contentColor = if (isDefault) colors.onPrimaryContainer else colors.onPrimary,
                )
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_default_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(if (isDefault) R.string.settings_default_yes else R.string.settings_default_no),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (!isDefault) {
                Text(stringResource(R.string.settings_default_body), style = MaterialTheme.typography.bodyMedium)
            }
            Button(onClick = onSetDefault, modifier = Modifier.align(Alignment.End)) {
                Text(
                    stringResource(
                        if (isDefault) R.string.settings_default_change else R.string.settings_default_action,
                    ),
                )
            }
        }
    }
}

@Composable
internal fun SettingRow(title: String, body: String?, onClick: (() -> Unit)?) {
    val colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    val supporting: (@Composable () -> Unit)? = body?.let { { Text(it) } }
    if (onClick != null) {
        ListItem(
            onClick = onClick,
            supportingContent = supporting,
            trailingContent = { Icon(painterResource(OzerIcons.Forward), contentDescription = null) },
            colors = colors,
        ) { Text(title) }
    } else {
        ListItem(supportingContent = supporting, colors = colors) { Text(title) }
    }
}

/**
 * A setting turned on and off by the whole row. The switch shows the state, so a row that is on keeps the colors of one
 * that is off instead of the highlighted container a selected list item gets.
 */
@Composable
internal fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    ListItem(
        checked = checked,
        onCheckedChange = onChange,
        supportingContent = { Text(body) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = colors.copy(
            selectedContainerColor = colors.containerColor,
            selectedContentColor = colors.contentColor,
            selectedLeadingContentColor = colors.leadingContentColor,
            selectedTrailingContentColor = colors.trailingContentColor,
            selectedOverlineContentColor = colors.overlineContentColor,
            selectedSupportingContentColor = colors.supportingContentColor,
        ),
    ) { Text(title) }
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
private fun defaultAppLabel(current: DefaultAppChoice.Current): String = when (current) {
    is DefaultAppChoice.Current.App -> current.label
    DefaultAppChoice.Current.Asks -> stringResource(R.string.settings_default_ask)
    DefaultAppChoice.Current.Android -> stringResource(R.string.settings_default_android)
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
                    RadioRow(stringResource(R.string.settings_default_android), chosen == null) { onPick(null) }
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
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@StringRes
private fun chipLabel(chip: HomeZmanChip): Int = when (chip) {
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

private const val HOME = "home"
private const val WORK = "work"

/** The address of `home` or `work`, as free text: it goes to a map app's search as it is. */
@Composable
private fun PlaceDialog(place: String, current: String?, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current.orEmpty()) }
    val title = if (place == WORK) R.string.settings_place_work_title else R.string.settings_place_home_title
    val body = if (place == WORK) R.string.settings_place_work_body else R.string.settings_place_home_body
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(body), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.settings_place_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(text.trim().ifEmpty { null })
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row {
                if (current != null) {
                    TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.action_delete)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

/** One choice of "תשובה בקול", with what it means under it. */
@Composable
private fun VoiceRepliesRow(mode: VoiceReplies, selected: Boolean, onClick: () -> Unit) {
    val (title, body) = when (mode) {
        VoiceReplies.ALWAYS -> R.string.settings_voice_always to R.string.settings_speak_replies_body
        VoiceReplies.DEVICES -> R.string.settings_voice_devices to R.string.settings_voice_devices_body
        VoiceReplies.NEVER -> R.string.settings_voice_never to R.string.settings_voice_never_body
    }
    ListItem(
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        supportingContent = { Text(stringResource(body)) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(stringResource(title)) }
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
    ListItem(
        modifier = Modifier.toggleable(value = chosen, role = Role.Checkbox, onValueChange = onChange),
        leadingContent = { Checkbox(checked = chosen, onCheckedChange = null) },
        trailingContent = { Icon(painterResource(icon), contentDescription = null) },
        supportingContent = if (output.connected) {
            { Text(stringResource(R.string.settings_voice_connected)) }
        } else {
            null
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(output.name ?: stringResource(R.string.settings_voice_wired)) }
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

/** The top of settings: a search of every setting, and back. */
@Composable
private fun SettingsSearchBar(query: String, onQuery: (String) -> Unit, onBack: () -> Unit) {
    TopAppBar(
        title = {
            TextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text(stringResource(R.string.settings_search)) },
                leadingIcon = { Icon(painterResource(OzerIcons.Search), contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQuery("") }) {
                            Icon(
                                painterResource(OzerIcons.Close),
                                contentDescription = stringResource(R.string.skills_search_clear),
                            )
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 16.dp),
            )
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(painterResource(OzerIcons.Back), contentDescription = stringResource(R.string.nav_back))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

/** A topic in the list: its icon, its name, and what is set there now. */
@Composable
private fun TopicRow(topic: SettingsTopic, summary: String, index: Int, count: Int, onOpen: () -> Unit) {
    Surface(
        onClick = onOpen,
        shape = segmentShape(index, count),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(bottom = 2.dp),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 72.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconContainer(icon = topic.icon, index = index)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(topic.title), style = MaterialTheme.typography.titleMedium)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                painterResource(OzerIcons.Forward),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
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
            Column {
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
