package io.github.efrul.ozersheli.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.model.AlertStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Light/dark preference (docs/design/screens.md §10). */
enum class DarkMode { SYSTEM, LIGHT, DARK }

/** How the app addresses the user, "צורת פנייה" (docs/design/screens.md §10). The plural is the default (ADR-0011). */
enum class AddressForm { PLURAL, MASCULINE, FEMININE }

/** The zmanim chip in the dashboard's header (docs/design/screens.md §1): the day's next zman, candle lighting, or none. */
enum class HomeZmanChip { NEXT, CANDLES, OFF }

/**
 * The dashboard's sections that can be moved or hidden (docs/design/screens.md §1 and §10), in their default order.
 * [QUICK] ("גישה מהירה", U19) came in 0.5, and goes right after [SUGGESTED]. The notes and the lists were two sections
 * until 0.6 ([HomeLayout.FORMER]).
 */
enum class HomeSection { SUGGESTED, QUICK, UPCOMING, NOTES_AND_LISTS, STATS, AUTOMATIONS }

/** The order of the dashboard's sections and which of them are hidden ("סידור הלוח", docs/design/screens.md §1). */
data class HomeLayout(val order: List<HomeSection> = HomeSection.entries, val hidden: Set<HomeSection> = emptySet()) {
    /** The sections the dashboard shows, in order. */
    val visible: List<HomeSection> get() = order.filter { it !in hidden }

    companion object {
        /** The sections that are [HomeSection.NOTES_AND_LISTS] since 0.6, as a layout that was saved before it has them. */
        private val FORMER = setOf("LISTS", "NOTES")

        /**
         * Reads the stored names: unknown ones are dropped, and sections added later go at the end, shown. The notes and
         * the lists are where the first of them was, and hidden when both were.
         */
        fun parse(order: String?, hidden: String?): HomeLayout {
            fun names(value: String?) = value.orEmpty().split(',')
            fun section(name: String) =
                if (name in FORMER) HomeSection.NOTES_AND_LISTS else HomeSection.entries.firstOrNull { it.name == name }
            val stored = names(order).mapNotNull(::section).distinct().let { names ->
                // A layout stored before "גישה מהירה" gets it right after "מתאים לעכשיו", where the actions were.
                val after = names.indexOf(HomeSection.SUGGESTED)
                if (HomeSection.QUICK in names || after < 0) {
                    names
                } else {
                    names.take(after + 1) + HomeSection.QUICK + names.drop(after + 1)
                }
            }
            val away = names(hidden)
            return HomeLayout(
                order = stored + HomeSection.entries.filter { it !in stored },
                hidden = away.filter { it !in FORMER || away.containsAll(FORMER) }.mapNotNull(::section).toSet(),
            )
        }
    }
}

/**
 * A tile of "נתונים" on the dashboard (U20, docs/design/screens.md §1): these are chosen and put in order in "עריכה",
 * or by dragging them. Each opens its source. Steps wait for an app the assistant does not read yet.
 */
enum class HomeStat {
    BATTERY,
    STORAGE,
    SCREEN_TIME,
    REMINDERS_TODAY,
    LIST_ITEMS,
    NOTES,
    MISSED_CALLS,
    DAF_YOMI,
    ;

    companion object {
        /** How many tiles there may be: all of them. */
        val MAX = entries.size

        /** As before U20: battery, storage, notes, and the reminders (now those of today). */
        val DEFAULT = listOf(BATTERY, STORAGE, NOTES, REMINDERS_TODAY)

        /** The stored names, unknown ones dropped; [DEFAULT] when none is left. */
        fun parse(value: String?): List<HomeStat> = value.orEmpty().split(',')
            .mapNotNull { name -> entries.firstOrNull { it.name == name } }
            .distinct()
            .ifEmpty { DEFAULT }
    }
}

/**
 * Where zmanim are calculated when a request names no city, and how (docs/design/screens.md §12).
 *
 * @property city an id of `ZmanimPlaces` in `:core:builtins` ("tel_aviv"), "here" for where the phone is, or null for the
 * default, Jerusalem
 * @property byElevation sunrise and sunset as they are seen from the height of the place, and not as on a plain
 * @property elevation that height in meters, when the user wrote one for [city]; null for the one the app knows
 */
data class ZmanimSettings(val city: String? = null, val byElevation: Boolean = true, val elevation: Int? = null)

/** Update channel (docs/platform/updates.md §2). */
enum class UpdateChannel { STABLE, BETA }

/** What the update checker may do (docs/platform/updates.md §5, "אוטומטי / לשאול / כבוי"). */
enum class UpdateMode {
    /** Check daily and install without asking when the system allows it; otherwise a "tap to install" notification. */
    AUTOMATIC,

    /** Check daily and notify; nothing is downloaded or installed until the user asks. */
    ASK,

    /** No checks at all: the app never touches the network. */
    OFF,
}

/** The update checker's settings (docs/platform/updates.md §2-§5). */
data class UpdateSettings(
    val mode: UpdateMode = UpdateMode.AUTOMATIC,
    val channel: UpdateChannel = UpdateChannel.STABLE,
    /** Download new app versions on unmetered networks (Wi-Fi) only. */
    val wifiOnly: Boolean = true,
    /** A custom `update.json` URL (a mirror or a fork); null means the project's GitHub Releases. */
    val sourceUrl: String? = null,
)

/**
 * Appearance (docs/design/screens.md §10): a preset, and the parameters changed on top of it. [presetId],
 * [shapeFamily], [colorSource], [contrast], [font] and [density] are design-system enum names, stored as strings so
 * this module does not depend on the design system; unknown values fall back to the defaults there. Null keeps the
 * preset's value.
 */
data class AppearanceSettings(
    val presetId: String = "DYNAMIC",
    val shapeFamily: String? = null,
    val darkMode: DarkMode = DarkMode.SYSTEM,
    /** `WALLPAPER` or `SEED`. */
    val colorSource: String? = null,
    /** The chosen seed color, ARGB. */
    val seedColor: Int? = null,
    /** `STANDARD`, `MEDIUM` or `HIGH`; null follows the preset and the system contrast setting. */
    val contrast: String? = null,
    /** `HEEBO`, `RUBIK`, `ASSISTANT` or `SYSTEM`. */
    val font: String? = null,
    /** `COMPACT`, `DEFAULT` or `SPACIOUS`. */
    val density: String? = null,
    /** Reduced motion on or off; null keeps the preset's motion. */
    val reducedMotion: Boolean? = null,
    /** Not part of a style: a preset leaves it as it is. */
    val addressForm: AddressForm = AddressForm.PLURAL,
)

data class AssistantSettings(
    /** Flattened ComponentName of the chosen RecognitionService; null = system default. */
    val speechEngine: String? = null,
    /** Start listening when the assistant opens by voice gesture. */
    val autoListen: Boolean = true,
    /** Read the answer aloud when the request was spoken (docs/platform/speech.md §8): false when [voiceReplies] is NEVER. */
    val speakReplies: Boolean = true,
    /** "תשובה בקול": always, for a spoken request, with one of [voiceDevices] connected, or never (U29, speech.md §8). */
    val voiceReplies: VoiceReplies = VoiceReplies.SPOKEN,
    /** The outputs chosen for [VoiceReplies.DEVICES], as [VoiceReplies.WIRED] and [VoiceReplies.bluetoothKey] name them. */
    val voiceDevices: Set<String> = emptySet(),
    /** "הקשבה אחרי שאלה": the microphone opens after a question, when the request was spoken (speech.md §8). */
    val listenAfterQuestion: Boolean = true,
    /** A sound when listening starts and ends; with the phone on silent there is none (speech.md §4.1). */
    val listeningSound: Boolean = true,
    /** A vibration when listening starts and ends. */
    val listeningVibration: Boolean = false,
    /** Private requests run on a locked phone too, without unlocking it first (docs/platform/assistant.md §3.1). */
    val privateWhileLocked: Boolean = false,
    val historyEnabled: Boolean = true,
    /**
     * "חיוג ישיר": calls go out at once (`ACTION_CALL`) instead of opening the dialer. Only with `CALL_PHONE`; emergency
     * numbers always open the dialer.
     */
    val directCalls: Boolean = false,
    /** "מציאת הטלפון": the third call from one number in five minutes rings loud also on silent. */
    val findPhone: Boolean = false,
    /** "פעולות רוט": the closed list of device actions may run as root (docs/adr/0017-root-and-secure-settings.md). */
    val rootActions: Boolean = false,
)

val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Settings in a Preferences DataStore. [defaultUpdateChannel] is the update channel until the user picks one: the app
 * passes beta for a pre-release build (docs/platform/updates.md §2).
 */
class SettingsRepository(
    private val store: DataStore<Preferences>,
    private val defaultUpdateChannel: UpdateChannel = UpdateChannel.STABLE,
) {
    private object Keys {
        val preset = stringPreferencesKey("appearance.preset")
        val shapes = stringPreferencesKey("appearance.shapes")
        val darkMode = stringPreferencesKey("appearance.dark_mode")
        val seed = intPreferencesKey("appearance.seed")
        val colorSource = stringPreferencesKey("appearance.color_source")
        val contrast = stringPreferencesKey("appearance.contrast")
        val font = stringPreferencesKey("appearance.font")
        val density = stringPreferencesKey("appearance.density")
        val reducedMotion = booleanPreferencesKey("appearance.reduced_motion")
        val addressForm = stringPreferencesKey("appearance.address")
        val speechEngine = stringPreferencesKey("speech.engine")
        val autoListen = booleanPreferencesKey("assistant.auto_listen")
        val history = booleanPreferencesKey("assistant.history")
        val directCalls = booleanPreferencesKey("calls.direct")
        val findPhone = booleanPreferencesKey("calls.find_phone")
        val homeAddress = stringPreferencesKey("places.home")
        val workAddress = stringPreferencesKey("places.work")
        val homePosition = stringPreferencesKey("places.home.position")
        val workPosition = stringPreferencesKey("places.work.position")
        val addedPlaces = stringPreferencesKey("places.added")
        val rootActions = booleanPreferencesKey("device.root_actions")
        val speakReplies = booleanPreferencesKey("assistant.speak_replies")
        val voiceReplies = stringPreferencesKey("assistant.voice_replies")
        val voiceDevices = stringSetPreferencesKey("assistant.voice_devices")
        val listenAfterQuestion = booleanPreferencesKey("assistant.listen_after_question")
        val listeningSound = booleanPreferencesKey("speech.listening_sound")
        val listeningVibration = booleanPreferencesKey("speech.listening_vibration")
        val privateWhileLocked = booleanPreferencesKey("assistant.private_while_locked")
        val updateChannel = stringPreferencesKey("updates.channel")
        val updateMode = stringPreferencesKey("updates.mode")
        val updateWifiOnly = booleanPreferencesKey("updates.wifi_only")
        val updateSource = stringPreferencesKey("updates.source")
        val pinnedSuggestions = stringPreferencesKey("suggestions.pinned")
        val quickActions = stringPreferencesKey("home.quick_actions")
        val hiddenSuggestions = stringPreferencesKey("suggestions.hidden")
        val suggestionRules = stringPreferencesKey("suggestions.when")
        val actionTiles = stringPreferencesKey("actions.tiles")
        val keptAnswers = stringPreferencesKey("assistant.kept_answers")
        val picks = stringPreferencesKey("assistant.picks")
        val hearing = stringPreferencesKey("speech.fixes")
        val zmanimCity = stringPreferencesKey("zmanim.city")
        val zmanimByElevation = booleanPreferencesKey("zmanim.by_elevation")
        val zmanimElevation = intPreferencesKey("zmanim.elevation")
        val calendarDates = stringPreferencesKey("calendar.dates")
        val calendarPickHebrew = booleanPreferencesKey("calendar.pick_hebrew")
        val calendarDevice = booleanPreferencesKey("calendar.device_events")
        val calendarReminders = booleanPreferencesKey("calendar.reminders")
        val calendarAlert = intPreferencesKey("calendar.alert")
        val alertStyle = stringPreferencesKey("alerts.style")
        val homeZmanChip = stringPreferencesKey("home.zman_chip")
        val wikiFile = stringPreferencesKey("wiki.file")
        val homeOrder = stringPreferencesKey("home.sections")
        val homeHidden = stringPreferencesKey("home.hidden")
        val homeStats = stringPreferencesKey("home.stats")
        val onboardingDone = booleanPreferencesKey("onboarding.done")
        val changesUpdate = longPreferencesKey("changelog.update")
        val changesBefore = stringSetPreferencesKey("changelog.before")
        val changesNow = stringSetPreferencesKey("changelog.now")
        val changesRead = booleanPreferencesKey("changelog.read")
        val notesAsList = booleanPreferencesKey("notes.as_list")
        val automationsPaused = booleanPreferencesKey("automations.paused")
        val listenInBackground = booleanPreferencesKey("automations.listen_in_background")
        val stopWarningHidden = booleanPreferencesKey("settings.stop_warning_hidden")
    }

    private val writes = Dispatchers.IO.limitedParallelism(1)

    /**
     * Changes the settings away from the thread that asked. DataStore runs a change in the context of its caller, so one
     * that a screen asked for would wait for the main thread, and hold every write after it. The changes are made one at
     * a time, in the order they were asked for.
     */
    private suspend fun edit(change: (MutablePreferences) -> Unit) {
        withContext(writes) { store.edit { change(it) } }
    }

    val appearance: Flow<AppearanceSettings> = store.data.map { p ->
        AppearanceSettings(
            presetId = p[Keys.preset] ?: "DYNAMIC",
            shapeFamily = p[Keys.shapes],
            darkMode = p[Keys.darkMode]?.let { v -> DarkMode.entries.firstOrNull { it.name == v } } ?: DarkMode.SYSTEM,
            colorSource = p[Keys.colorSource],
            seedColor = p[Keys.seed],
            contrast = p[Keys.contrast],
            font = p[Keys.font],
            density = p[Keys.density],
            reducedMotion = p[Keys.reducedMotion],
            addressForm = p[Keys.addressForm]?.let { v -> AddressForm.entries.firstOrNull { it.name == v } }
                ?: AddressForm.PLURAL,
        )
    }.distinctUntilChanged()

    val assistant: Flow<AssistantSettings> = store.data.map { p ->
        AssistantSettings(
            speechEngine = p[Keys.speechEngine],
            autoListen = p[Keys.autoListen] ?: true,
            speakReplies = p[Keys.speakReplies] ?: true,
            // Before 0.5 there was only the switch: off is "never", on is every spoken request.
            voiceReplies = p[Keys.voiceReplies]?.let { v -> VoiceReplies.entries.firstOrNull { it.name == v } }
                ?: if (p[Keys.speakReplies] == false) VoiceReplies.NEVER else VoiceReplies.SPOKEN,
            voiceDevices = p[Keys.voiceDevices] ?: emptySet(),
            listenAfterQuestion = p[Keys.listenAfterQuestion] ?: true,
            listeningSound = p[Keys.listeningSound] ?: true,
            listeningVibration = p[Keys.listeningVibration] ?: false,
            privateWhileLocked = p[Keys.privateWhileLocked] ?: false,
            historyEnabled = p[Keys.history] ?: true,
            directCalls = p[Keys.directCalls] ?: false,
            findPhone = p[Keys.findPhone] ?: false,
            rootActions = p[Keys.rootActions] ?: false,
        )
    }.distinctUntilChanged()

    /** The saved places: home and work, also while nothing is known of them, and then the added ones as they were added. */
    val places: Flow<List<SavedPlace>> = store.data.map { p ->
        listOf(
            SavedPlace(
                SavedPlace.HOME,
                address = p[Keys.homeAddress],
                position = p[Keys.homePosition]?.let(SavedPosition::parse),
            ),
            SavedPlace(
                SavedPlace.WORK,
                address = p[Keys.workAddress],
                position = p[Keys.workPosition]?.let(SavedPosition::parse),
            ),
        ) + AddedPlaces.read(p[Keys.addedPlaces])
    }.distinctUntilChanged()

    val updateChannel: Flow<UpdateChannel> = store.data.map { p ->
        p[Keys.updateChannel]?.let { v -> UpdateChannel.entries.firstOrNull { it.name == v } } ?: defaultUpdateChannel
    }.distinctUntilChanged()

    val updates: Flow<UpdateSettings> = store.data.map { p ->
        UpdateSettings(
            mode = p[Keys.updateMode]?.let { v -> UpdateMode.entries.firstOrNull { it.name == v } }
                ?: UpdateMode.AUTOMATIC,
            channel = p[Keys.updateChannel]?.let { v -> UpdateChannel.entries.firstOrNull { it.name == v } }
                ?: defaultUpdateChannel,
            wifiOnly = p[Keys.updateWifiOnly] ?: true,
            sourceUrl = p[Keys.updateSource]?.takeIf { it.isNotBlank() },
        )
    }.distinctUntilChanged()

    /** Ids of suggested actions the user pinned, in the order they were pinned (docs/design/screens.md §1). */
    val pinnedSuggestions: Flow<List<String>> = store.data.map { p ->
        p[Keys.pinnedSuggestions]?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
    }.distinctUntilChanged()

    /**
     * The personal hearing fixes (docs/platform/speech.md §5.2): what speech recognition writes, to what was said. The
     * newest first.
     */
    val hearing: Flow<Map<String, String>> = store.data.map { p -> hearing(p) }.distinctUntilChanged()

    /**
     * The answers the user asked to keep for the assistant's questions ("תמיד בפרדס"), by question: the pack and its
     * list of answers ("app.sources/reader") to the id of the answer. The ids hold no "=" and no line break.
     */
    val keptAnswers: Flow<Map<String, String>> =
        store.data.map { p -> answers(p[Keys.keptAnswers]) }.distinctUntilChanged()

    /** What was picked from "did you mean": a key made of the words of a request, not the words, to the id of a tool. */
    val picks: Flow<Map<String, String>> = store.data.map { p -> answers(p[Keys.picks]) }.distinctUntilChanged()

    /** The place for zmanim when a request names none: candle lighting, havdalah and the Hebrew date. */
    val zmanim: Flow<ZmanimSettings> = store.data.map { p ->
        ZmanimSettings(p[Keys.zmanimCity], p[Keys.zmanimByElevation] ?: true, p[Keys.zmanimElevation])
    }.distinctUntilChanged()

    /** What the calendar shows, and how a date is chosen and a new event starts (docs/design/screens.md §14). */
    val calendar: Flow<CalendarSettings> = store.data.map(::calendar).distinctUntilChanged()

    suspend fun editCalendar(change: (CalendarSettings) -> CalendarSettings) {
        edit { p ->
            val now = change(calendar(p))
            p[Keys.calendarDates] = now.dates.name
            p[Keys.calendarPickHebrew] = now.pickHebrew
            p[Keys.calendarDevice] = now.deviceEvents
            p[Keys.calendarReminders] = now.reminders
            p[Keys.calendarAlert] = now.alert ?: NO_ALERT
        }
    }

    /** How reminders and the alerts of events come, those that have no way of their own (docs/design/screens.md §5). */
    val alertStyle: Flow<AlertStyle> = store.data.map { p ->
        p[Keys.alertStyle]?.let { v -> AlertStyle.entries.firstOrNull { it.name == v } } ?: AlertStyle.SOUND
    }.distinctUntilChanged()

    suspend fun setAlertStyle(style: AlertStyle) {
        edit { it[Keys.alertStyle] = style.name }
    }

    private fun calendar(p: Preferences) = CalendarSettings(
        dates = p[Keys.calendarDates]?.let { v -> CalendarDates.entries.firstOrNull { it.name == v } }
            ?: CalendarDates.BOTH,
        pickHebrew = p[Keys.calendarPickHebrew] ?: true,
        deviceEvents = p[Keys.calendarDevice] ?: true,
        reminders = p[Keys.calendarReminders] ?: true,
        alert = (p[Keys.calendarAlert] ?: CalendarSettings.DEFAULT_ALERT).takeIf { it != NO_ALERT },
    )

    /** What the dashboard's zmanim chip shows; the day's next zman by default. */
    val homeZmanChip: Flow<HomeZmanChip> = store.data.map { p ->
        p[Keys.homeZmanChip]?.let { v -> HomeZmanChip.entries.firstOrNull { it.name == v } } ?: HomeZmanChip.NEXT
    }.distinctUntilChanged()

    suspend fun setHomeZmanChip(chip: HomeZmanChip) = edit { it[Keys.homeZmanChip] = chip.name }

    /** The address of the Wikipedia file on the phone that answers are read from (ADR-0023); null when none was chosen. */
    val wikiFile: Flow<String?> = store.data.map { p -> p[Keys.wikiFile] }.distinctUntilChanged()

    suspend fun setWikiFile(uri: String?) = edit {
        if (uri == null) it.remove(Keys.wikiFile) else it[Keys.wikiFile] = uri
    }

    /** The dashboard's sections in their order, and which are hidden. */
    val homeLayout: Flow<HomeLayout> = store.data.map { p ->
        HomeLayout.parse(p[Keys.homeOrder], p[Keys.homeHidden])
    }.distinctUntilChanged()

    /** The tiles of "נתונים", in order (U20). */
    val homeStats: Flow<List<HomeStat>> = store.data.map { p ->
        HomeStat.parse(p[Keys.homeStats])
    }.distinctUntilChanged()

    suspend fun setHomeStats(stats: List<HomeStat>) = edit {
        it[Keys.homeStats] = stats.distinct().joinToString(",") { stat -> stat.name }
    }

    suspend fun setHomeOrder(order: List<HomeSection>) = edit {
        it[Keys.homeOrder] = order.joinToString(",") { section -> section.name }
    }

    suspend fun setHomeSectionShown(section: HomeSection, shown: Boolean) = edit { p ->
        val hidden = HomeLayout.parse(null, p[Keys.homeHidden]).hidden
        val next = if (shown) hidden - section else hidden + section
        if (next.isEmpty()) p.remove(Keys.homeHidden) else p[Keys.homeHidden] = next.joinToString(",") { it.name }
    }

    /** Notes shown as a list rather than a grid (the toggle in the notes screen's top bar, the design review, D30). */
    val notesAsList: Flow<Boolean> = store.data.map { p -> p[Keys.notesAsList] ?: false }.distinctUntilChanged()

    suspend fun setNotesAsList(asList: Boolean) = edit { it[Keys.notesAsList] = asList }

    /**
     * "השהה את כל האוטומציות" (docs/platform/automation.md §6): while it is on, a trigger that fires runs nothing, and
     * the run is recorded as paused.
     */
    val automationsPaused: Flow<Boolean> =
        store.data.map { p -> p[Keys.automationsPaused] ?: false }.distinctUntilChanged()

    suspend fun setAutomationsPaused(paused: Boolean) = edit { it[Keys.automationsPaused] = paused }

    /**
     * "להאזין לטלפון גם כשהאפליקציה סגורה" (docs/platform/automation.md §2): while an automation waits for the battery,
     * the charger, headphones or Wi-Fi and the app is not the default assistant, a foreground service with a quiet
     * notification keeps listening. On unless turned off; off, those events are heard only while the app runs.
     */
    val listenInBackground: Flow<Boolean> =
        store.data.map { p -> p[Keys.listenInBackground] ?: true }.distinctUntilChanged()

    suspend fun setListenInBackground(enabled: Boolean) = edit { it[Keys.listenInBackground] = enabled }

    /**
     * The warning that the phone stops the app ("תזכורות בסיכון", docs/design/screens.md §12) was hidden: from then on it
     * is only a row among the accesses.
     */
    val stopWarningHidden: Flow<Boolean> =
        store.data.map { p -> p[Keys.stopWarningHidden] ?: false }.distinctUntilChanged()

    suspend fun setStopWarningHidden(hidden: Boolean) = edit { it[Keys.stopWarningHidden] = hidden }

    /** Whether the user finished or dismissed the onboarding (docs/design/screens.md §11). */
    val onboardingDone: Flow<Boolean> = store.data.map { p -> p[Keys.onboardingDone] ?: false }.distinctUntilChanged()

    suspend fun setOnboardingDone(done: Boolean) = edit { it[Keys.onboardingDone] = done }

    /** What is known of the changelog; null before it was first read. */
    val knownChanges: Flow<KnownChanges?> = store.data.map { p ->
        p[Keys.changesUpdate]?.let { update ->
            KnownChanges(
                update = update,
                before = p[Keys.changesBefore].orEmpty(),
                now = p[Keys.changesNow].orEmpty(),
                read = p[Keys.changesRead] ?: false,
            )
        }
    }.distinctUntilChanged()

    suspend fun setKnownChanges(known: KnownChanges) = edit { p ->
        p[Keys.changesUpdate] = known.update
        p[Keys.changesBefore] = known.before
        p[Keys.changesNow] = known.now
        p[Keys.changesRead] = known.read
    }

    /**
     * Choosing a preset drops every parameter changed on top of the previous one (shapes, colors, contrast, font,
     * density, motion), so the preset shows as designed. Light or dark stays.
     */
    suspend fun setPreset(presetId: String) = edit {
        it[Keys.preset] = presetId
        it.remove(Keys.shapes)
        it.remove(Keys.colorSource)
        it.remove(Keys.seed)
        it.remove(Keys.contrast)
        it.remove(Keys.font)
        it.remove(Keys.density)
        it.remove(Keys.reducedMotion)
    }

    suspend fun setShapeFamily(family: String?) = edit {
        if (family == null) it.remove(Keys.shapes) else it[Keys.shapes] = family
    }

    suspend fun setDarkMode(mode: DarkMode) = edit { it[Keys.darkMode] = mode.name }

    /**
     * Where the colors come from ([source], a design-system `ColorSource` name), and with a seed source the chosen
     * [seed]. A null [seed] keeps the one chosen before, so going back from the wallpaper restores it.
     */
    suspend fun setColor(source: String, seed: Int? = null) = edit {
        it[Keys.colorSource] = source
        if (seed != null) it[Keys.seed] = seed
    }

    /** A design-system `FontChoice` name. */
    suspend fun setFont(font: String) = edit { it[Keys.font] = font }

    /** A design-system `SpacingDensity` name. */
    suspend fun setDensity(density: String) = edit { it[Keys.density] = density }

    suspend fun setReducedMotion(reduced: Boolean) = edit { it[Keys.reducedMotion] = reduced }

    suspend fun setAddressForm(form: AddressForm) = edit { it[Keys.addressForm] = form.name }

    /** A design-system `ContrastLevel` name; null follows the preset and the system setting again. */
    suspend fun setContrast(level: String?) = edit {
        if (level == null) it.remove(Keys.contrast) else it[Keys.contrast] = level
    }

    suspend fun setSpeechEngine(flattenedComponent: String?) = edit {
        if (flattenedComponent == null) it.remove(Keys.speechEngine) else it[Keys.speechEngine] = flattenedComponent
    }

    suspend fun setAutoListen(enabled: Boolean) = edit { it[Keys.autoListen] = enabled }

    suspend fun setSpeakReplies(enabled: Boolean) =
        setVoiceReplies(if (enabled) VoiceReplies.SPOKEN else VoiceReplies.NEVER)

    /** Also keeps the switch of before 0.5 in step, so going back to an older version keeps what was chosen. */
    suspend fun setVoiceReplies(mode: VoiceReplies) = edit {
        it[Keys.voiceReplies] = mode.name
        it[Keys.speakReplies] = mode != VoiceReplies.NEVER
    }

    suspend fun setVoiceDevice(key: String, chosen: Boolean) = edit {
        val now = it[Keys.voiceDevices] ?: emptySet()
        it[Keys.voiceDevices] = if (chosen) now + key else now - key
    }

    suspend fun setListenAfterQuestion(enabled: Boolean) = edit { it[Keys.listenAfterQuestion] = enabled }

    suspend fun setListeningSound(enabled: Boolean) = edit { it[Keys.listeningSound] = enabled }

    suspend fun setListeningVibration(enabled: Boolean) = edit { it[Keys.listeningVibration] = enabled }

    suspend fun setPrivateWhileLocked(enabled: Boolean) = edit { it[Keys.privateWhileLocked] = enabled }

    suspend fun setHistoryEnabled(enabled: Boolean) = edit { it[Keys.history] = enabled }

    suspend fun setDirectCalls(enabled: Boolean) = edit { it[Keys.directCalls] = enabled }

    suspend fun setFindPhone(enabled: Boolean) = edit { it[Keys.findPhone] = enabled }

    suspend fun setRootActions(enabled: Boolean) = edit { it[Keys.rootActions] = enabled }

    /**
     * Saves [place] over the one with its id, or adds it, under an id of its own when it has none; answers it as it was
     * saved. A blank address is no address.
     */
    suspend fun savePlace(place: SavedPlace): SavedPlace {
        var saved = place.copy(name = place.name.trim(), address = place.address?.trim()?.ifEmpty { null })
        edit { p ->
            when (saved.id) {
                SavedPlace.HOME -> p.put(Keys.homeAddress, Keys.homePosition, saved)

                SavedPlace.WORK -> p.put(Keys.workAddress, Keys.workPosition, saved)

                else -> {
                    val added = AddedPlaces.read(p[Keys.addedPlaces])
                    if (saved.id.isEmpty()) saved = saved.copy(id = SavedPlace.newId(added))
                    val at = added.indexOfFirst { it.id == saved.id }
                    p[Keys.addedPlaces] = AddedPlaces.write(
                        if (at < 0) added + saved else added.toMutableList().also { it[at] = saved },
                    )
                }
            }
        }
        return saved
    }

    private fun MutablePreferences.put(
        address: Preferences.Key<String>,
        position: Preferences.Key<String>,
        place: SavedPlace,
    ) {
        place.address.let { if (it == null) remove(address) else this[address] = it }
        place.position.let { if (it == null) remove(position) else this[position] = it.toString() }
    }

    /** Removes an added place. Home and work stay, and what was saved for them is forgotten. */
    suspend fun removePlace(id: String) {
        if (!SavedPlace(id).isAdded) {
            savePlace(SavedPlace(id))
            return
        }
        edit { p ->
            val left = AddedPlaces.read(p[Keys.addedPlaces]).filterNot { it.id == id }
            if (left.isEmpty()) p.remove(Keys.addedPlaces) else p[Keys.addedPlaces] = AddedPlaces.write(left)
        }
    }

    suspend fun setUpdateChannel(channel: UpdateChannel) = edit { it[Keys.updateChannel] = channel.name }

    suspend fun setUpdateMode(mode: UpdateMode) = edit { it[Keys.updateMode] = mode.name }

    suspend fun setUpdateWifiOnly(wifiOnly: Boolean) = edit { it[Keys.updateWifiOnly] = wifiOnly }

    /** A custom `update.json` URL, or null (or blank) for the project's GitHub Releases. Checked by the app. */
    suspend fun setUpdateSource(url: String?) = edit {
        val trimmed = url?.trim()
        if (trimmed.isNullOrEmpty()) it.remove(Keys.updateSource) else it[Keys.updateSource] = trimmed
    }

    /** Another city has another height: one that was written for the city before it goes. */
    suspend fun setZmanimCity(id: String?) = edit {
        val before = it[Keys.zmanimCity]
        if (id.isNullOrBlank()) it.remove(Keys.zmanimCity) else it[Keys.zmanimCity] = id
        if (it[Keys.zmanimCity] != before) it.remove(Keys.zmanimElevation)
    }

    suspend fun setZmanimByElevation(byElevation: Boolean) = edit { it[Keys.zmanimByElevation] = byElevation }

    /** The height of the city in meters, or null for the one the app knows. */
    suspend fun setZmanimElevation(meters: Int?) = edit {
        if (meters == null) it.remove(Keys.zmanimElevation) else it[Keys.zmanimElevation] = meters
    }

    /**
     * "גישה מהירה" (U19), in order. Until the user chooses, what was pinned before 0.5 comes first and then the defaults
     * ([ActionCatalog.QUICK_DEFAULT]): what the user pinned stays in reach.
     */
    val quickActions: Flow<List<String>> = store.data.map { p ->
        p[Keys.quickActions]?.let(::lines) ?: (lines(p[Keys.pinnedSuggestions]) + ActionCatalog.QUICK_DEFAULT)
            .distinct()
            .take(ActionCatalog.QUICK_MAX)
    }.distinctUntilChanged()

    /**
     * Chooses "גישה מהירה". They are the pinned actions too, which the assistant window and the widget put first, so the
     * two stay one choice.
     */
    suspend fun setQuickActions(ids: List<String>) = edit { p ->
        val chosen = ids.distinct().take(ActionCatalog.QUICK_MAX)
        p[Keys.quickActions] = chosen.joinToString("\n")
        p[Keys.pinnedSuggestions] = chosen.joinToString("\n")
    }

    /** Actions the user asked not to be suggested ("לא להציע", U19). */
    val hiddenSuggestions: Flow<Set<String>> =
        store.data.map { p -> lines(p[Keys.hiddenSuggestions]).toSet() }.distinctUntilChanged()

    suspend fun hideSuggestion(id: String) = edit { p ->
        p[Keys.hiddenSuggestions] = (lines(p[Keys.hiddenSuggestions]) - id + id).joinToString("\n")
    }

    /** Suggests [id] again, after "לא להציע". */
    suspend fun showSuggestion(id: String) = edit { p ->
        p[Keys.hiddenSuggestions] = (lines(p[Keys.hiddenSuggestions]) - id).joinToString("\n")
    }

    /**
     * When actions of the app are suggested, by id, for those the user set a condition for ("מתי להציע"): while it
     * holds, and not by habits. The user's own actions keep theirs beside them (`PersonalActions.showWhen`).
     */
    val suggestionRules: Flow<Map<String, ShowWhen>> =
        store.data.map { p -> ShowWhen.parseAll(p[Keys.suggestionRules]) }.distinctUntilChanged()

    /** Suggests [id] when [show] holds; with [ShowWhen.Always] it goes back to habits. */
    suspend fun setSuggestionRule(id: String, show: ShowWhen) = edit { p ->
        val rules = ShowWhen.parseAll(p[Keys.suggestionRules]) - id
        val updated = if (show == ShowWhen.Always) rules else rules + (id to show)
        if (updated.isEmpty()) {
            p.remove(Keys.suggestionRules)
        } else {
            p[Keys.suggestionRules] = ShowWhen.toJson(updated)
        }
    }

    /**
     * The action of each of the personal Quick Settings tiles (U45), by slot: [ACTION_TILES] of them, null for a tile
     * that has none.
     */
    val actionTiles: Flow<List<String?>> =
        store.data.map { p -> tiles(p[Keys.actionTiles]) }.distinctUntilChanged()

    /** Gives the tiles these actions, by slot; ids past [ACTION_TILES] are dropped. */
    suspend fun setActionTiles(ids: List<String?>) = edit { p ->
        p[Keys.actionTiles] = List(ACTION_TILES) { ids.getOrNull(it).orEmpty() }.joinToString("\n")
    }

    private fun tiles(value: String?): List<String?> {
        val slots = value?.split('\n').orEmpty()
        return List(ACTION_TILES) { slots.getOrNull(it)?.takeIf { id -> id.isNotBlank() } }
    }

    private fun lines(value: String?): List<String> = value?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    /** Pins or unpins a suggested action. A new pin goes last. Ids never contain a line break. */
    suspend fun setSuggestionPinned(id: String, pinned: Boolean) = edit { p ->
        val current = p[Keys.pinnedSuggestions]?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        val updated = if (pinned) (current - id) + id else current - id
        if (updated.isEmpty()) {
            p.remove(Keys.pinnedSuggestions)
        } else {
            p[Keys.pinnedSuggestions] =
                updated.joinToString("\n")
        }
    }

    /** Keeps [meant] for what is heard as [heard], before the others; null forgets it. */
    suspend fun setHearing(heard: String, meant: String?) = edit { p ->
        val words = heard.oneLine()
        val rest = hearing(p) - words
        val said = meant?.oneLine().orEmpty()
        val updated = if (words.isEmpty() || said.isEmpty()) rest else mapOf(words to said) + rest
        p[Keys.hearing] = updated.entries.take(HEARING_MOST).joinToString("\n") { "${it.key}$BETWEEN${it.value}" }
    }

    private fun hearing(p: Preferences): Map<String, String> = p[Keys.hearing].orEmpty().lines()
        .filter { BETWEEN in it }
        .associate { it.substringBefore(BETWEEN) to it.substringAfter(BETWEEN) }

    private fun String.oneLine(): String = split('\n', BETWEEN).joinToString(" ").trim()

    /** Keeps [answer] for [question], in place of the one kept before; null forgets it, and the question is asked. */
    suspend fun setKeptAnswer(question: String, answer: String?) = edit { p ->
        val current = answers(p[Keys.keptAnswers])
        val updated = if (answer == null) current - question else current + (question to answer)
        if (updated.isEmpty()) {
            p.remove(Keys.keptAnswers)
        } else {
            p[Keys.keptAnswers] = updated.entries.joinToString("\n") { "${it.key}=${it.value}" }
        }
    }

    /** Keeps [toolId] as what the request of [key] means, in place of an older one; null forgets it. */
    suspend fun setPick(key: String, toolId: String?) = edit { p ->
        val others = answers(p[Keys.picks]) - key
        val updated = (if (toolId == null) others else others + (key to toolId)).entries.toList().takeLast(PICKS_MOST)
        p[Keys.picks] = updated.joinToString("\n") { "${it.key}=${it.value}" }
    }

    companion object {
        /** [text] as [setKeptAnswer] keeps it, one "question=answer" on each line. */
        private fun answers(text: String?): Map<String, String> = text.orEmpty().lines()
            .filter { '=' in it }
            .associate { it.substringBefore('=') to it.substringAfter('=') }

        /** Between what was heard and what was meant: in no word that is said. */
        private const val BETWEEN = '\t'
        private const val HEARING_MOST = 200
        private const val PICKS_MOST = 200

        /** How many personal Quick Settings tiles there are (ADR-0019: up to three). */
        const val ACTION_TILES = 3

        /** How [editCalendar] keeps "no alert", which is not the default. */
        private const val NO_ALERT = -1
    }
}
