package io.github.efrul.ozersheli

import android.content.Context
import io.github.efrul.ozersheli.actions.ActionStates
import io.github.efrul.ozersheli.actions.runWidgetActionInPlace
import io.github.efrul.ozersheli.alerts.Alerts
import io.github.efrul.ozersheli.assist.AssistantService
import io.github.efrul.ozersheli.assist.ContactAddresses
import io.github.efrul.ozersheli.assist.DeferredAssistantEngine
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.assist.Failures
import io.github.efrul.ozersheli.assist.LearnedLayer
import io.github.efrul.ozersheli.assist.PlaceResolver
import io.github.efrul.ozersheli.assist.PlacesToWaitFor
import io.github.efrul.ozersheli.assist.SettingsChoices
import io.github.efrul.ozersheli.assist.SettingsPicks
import io.github.efrul.ozersheli.assist.SuggestionRulesHere
import io.github.efrul.ozersheli.assist.SuggestionsHere
import io.github.efrul.ozersheli.assist.names
import io.github.efrul.ozersheli.automations.AndroidGeofences
import io.github.efrul.ozersheli.automations.AppCalendarTimes
import io.github.efrul.ozersheli.automations.AutomationAlarmScheduler
import io.github.efrul.ozersheli.automations.AutomationEvents
import io.github.efrul.ozersheli.automations.AutomationManager
import io.github.efrul.ozersheli.automations.AutomationManager.Companion.watched
import io.github.efrul.ozersheli.automations.AutomationNotifications
import io.github.efrul.ozersheli.automations.AutomationQueue
import io.github.efrul.ozersheli.automations.BackgroundListening
import io.github.efrul.ozersheli.automations.CalendarFollower
import io.github.efrul.ozersheli.automations.LaterRuns
import io.github.efrul.ozersheli.automations.NfcTags
import io.github.efrul.ozersheli.automations.PhoneEventWatcher
import io.github.efrul.ozersheli.automations.PlaceAlerts
import io.github.efrul.ozersheli.automations.PlacePresenceStore
import io.github.efrul.ozersheli.automations.PrefsCalendarSnapshots
import io.github.efrul.ozersheli.automations.PrefsLaterRuns
import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.automations.WorkAutomationQueue
import io.github.efrul.ozersheli.automations.WorkPhoneCalendarWatch
import io.github.efrul.ozersheli.builtins.CalendarTimes
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.builtins.MinyanTimes
import io.github.efrul.ozersheli.builtins.MonthDays
import io.github.efrul.ozersheli.builtins.SavedPlaces
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.PersonalActions
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.data.backup.Backups
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.prefs.AskedStops
import io.github.efrul.ozersheli.data.prefs.ReminderRings
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.data.prefs.ZmanimSettings
import io.github.efrul.ozersheli.data.prefs.askedStopsDataStore
import io.github.efrul.ozersheli.data.prefs.reminderRingsDataStore
import io.github.efrul.ozersheli.data.prefs.settingsDataStore
import io.github.efrul.ozersheli.data.repo.AutomationsRepository
import io.github.efrul.ozersheli.data.repo.EventsRepository
import io.github.efrul.ozersheli.data.repo.HebrewYearlyCalendar
import io.github.efrul.ozersheli.data.repo.HistoryRepository
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.data.repo.MinyanimRepository
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.data.suggest.SuggestionFeed
import io.github.efrul.ozersheli.data.suggest.SuggestionRanker
import io.github.efrul.ozersheli.data.suggest.SuggestionSignalsSource
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.Availability
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.events.AllEvents
import io.github.efrul.ozersheli.events.EventAlerts
import io.github.efrul.ozersheli.executors.HearingFixes
import io.github.efrul.ozersheli.executors.NoteTrash
import io.github.efrul.ozersheli.executors.SchedulerAlarms
import io.github.efrul.ozersheli.executors.TorchController
import io.github.efrul.ozersheli.executors.platformBuiltins
import io.github.efrul.ozersheli.minyan.MinyanAlerts
import io.github.efrul.ozersheli.minyan.names
import io.github.efrul.ozersheli.minyan.rules
import io.github.efrul.ozersheli.nlu.ActionLabels
import io.github.efrul.ozersheli.nlu.HeardFix
import io.github.efrul.ozersheli.nlu.Known
import io.github.efrul.ozersheli.packs.PackKeys
import io.github.efrul.ozersheli.packs.PackReader
import io.github.efrul.ozersheli.packs.PackStore
import io.github.efrul.ozersheli.packs.PackVerifier
import io.github.efrul.ozersheli.platform.AndroidDeviceState
import io.github.efrul.ozersheli.platform.AndroidIntentLauncher
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.AndroidSwitchStates
import io.github.efrul.ozersheli.platform.AppIndex
import io.github.efrul.ozersheli.platform.AppQueries
import io.github.efrul.ozersheli.platform.AppQueryChannel
import io.github.efrul.ozersheli.platform.BluetoothDevices
import io.github.efrul.ozersheli.platform.CalendarReader
import io.github.efrul.ozersheli.platform.CalendarSource
import io.github.efrul.ozersheli.platform.CapabilityChecker
import io.github.efrul.ozersheli.platform.ContactsDirectory
import io.github.efrul.ozersheli.platform.DeviceClock
import io.github.efrul.ozersheli.platform.DeviceInfo
import io.github.efrul.ozersheli.platform.DeviceSignals
import io.github.efrul.ozersheli.platform.HeadsetButton
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.platform.KnownNamesIndex
import io.github.efrul.ozersheli.platform.LastExit
import io.github.efrul.ozersheli.platform.LocationReader
import io.github.efrul.ozersheli.platform.LockedPhone
import io.github.efrul.ozersheli.platform.MediaStoreSongs
import io.github.efrul.ozersheli.platform.MoovidosApi
import io.github.efrul.ozersheli.platform.MusicNames
import io.github.efrul.ozersheli.platform.MusicPlayers
import io.github.efrul.ozersheli.platform.NotificationSource
import io.github.efrul.ozersheli.platform.OngoingCall
import io.github.efrul.ozersheli.platform.PhoneBluetooth
import io.github.efrul.ozersheli.platform.PhoneCall
import io.github.efrul.ozersheli.platform.PhoneMusicPlayers
import io.github.efrul.ozersheli.platform.PhoneSongs
import io.github.efrul.ozersheli.platform.PositionSource
import io.github.efrul.ozersheli.platform.RootLog
import io.github.efrul.ozersheli.platform.RootShell
import io.github.efrul.ozersheli.platform.ScreenContent
import io.github.efrul.ozersheli.platform.ScreenLook
import io.github.efrul.ozersheli.platform.Screens
import io.github.efrul.ozersheli.platform.SecureSettings
import io.github.efrul.ozersheli.platform.SuShell
import io.github.efrul.ozersheli.platform.SwitchStates
import io.github.efrul.ozersheli.platform.TransitApi
import io.github.efrul.ozersheli.platform.VoiceOutputs
import io.github.efrul.ozersheli.reminders.AlarmRestorer
import io.github.efrul.ozersheli.reminders.ReminderChanges
import io.github.efrul.ozersheli.reminders.ReminderScheduler
import io.github.efrul.ozersheli.skills.KnownKind
import io.github.efrul.ozersheli.skills.KnownName
import io.github.efrul.ozersheli.stopwatch.AndroidTimerAlarms
import io.github.efrul.ozersheli.stopwatch.PrefsStopwatchStore
import io.github.efrul.ozersheli.stopwatch.PrefsTimerStore
import io.github.efrul.ozersheli.stopwatch.Stopwatch
import io.github.efrul.ozersheli.stopwatch.StopwatchNotifier
import io.github.efrul.ozersheli.stopwatch.TimerNotifier
import io.github.efrul.ozersheli.stopwatch.Timers
import io.github.efrul.ozersheli.stt.AndroidListeningCue
import io.github.efrul.ozersheli.stt.ListeningCue
import io.github.efrul.ozersheli.stt.SpeechEngines
import io.github.efrul.ozersheli.ui.backup.AppBackups
import io.github.efrul.ozersheli.ui.calendar.forWidget
import io.github.efrul.ozersheli.ui.calendar.markedMonth
import io.github.efrul.ozersheli.ui.skills.SkillsIndex
import io.github.efrul.ozersheli.updates.AndroidApkInspector
import io.github.efrul.ozersheli.updates.AndroidInstalledApp
import io.github.efrul.ozersheli.updates.AndroidInstalledPacks
import io.github.efrul.ozersheli.updates.AndroidNetworkStatus
import io.github.efrul.ozersheli.updates.AndroidUpdateNotifier
import io.github.efrul.ozersheli.updates.PackageInstallerBackend
import io.github.efrul.ozersheli.updates.UpdateManager
import io.github.efrul.ozersheli.updates.UpdateSources
import io.github.efrul.ozersheli.updates.UpdateStore
import io.github.efrul.ozersheli.updates.UrlConnectionHttpClient
import io.github.efrul.ozersheli.updates.WhatsNew
import io.github.efrul.ozersheli.updates.WorkUpdateScheduler
import io.github.efrul.ozersheli.widgets.WidgetDependencies
import io.github.efrul.ozersheli.widgets.WidgetEvent
import io.github.efrul.ozersheli.widgets.WidgetMinyanim
import io.github.efrul.ozersheli.widgets.WidgetMonth
import io.github.efrul.ozersheli.widgets.WidgetUpdater
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDayInfo
import io.github.efrul.ozersheli.widgets.zmanim.WidgetZman
import io.github.efrul.ozersheli.wiki.OfflineWiki
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Manual dependency graph (ADR-0008). Created once in [OzerApp]; system components reach it through
 * `(applicationContext as OzerApp).graph`. Tests build one with an in-memory database and a fixed clock.
 */
open class AppGraph(
    val context: Context,
    override val clock: Clock = DeviceClock,
    databaseFactory: (Context) -> OzerDatabase = OzerDatabase::create,
) : WidgetDependencies {
    /** Lives as long as the process ([OzerApp.work]): reminders re-arming, widget refreshes, history writes. */
    val appScope: CoroutineScope =
        CoroutineScope(SupervisorJob((context.applicationContext as? BackgroundWork)?.work) + Dispatchers.Default)

    val database: OzerDatabase by lazy { databaseFactory(context) }
    override val notes: NotesRepository by lazy { NotesRepository(database.notes(), clock) }
    override val reminders: RemindersRepository by lazy {
        RemindersRepository(database.reminders(), clock, HebrewYearlyDates)
    }
    override val lists: ListsRepository by lazy { ListsRepository(database, clock) }

    /** The user's own actions (U17, ADR-0019). */
    val personalActions: PersonalActions by lazy { PersonalActions(database.actions(), clock) }

    val history: HistoryRepository by lazy { HistoryRepository(database.history(), clock) }

    /** The events of the assistant's own calendar (ADR-0020). */
    val events: EventsRepository by lazy { EventsRepository(database.events(), clock) }

    /** The user's synagogues and the prayers in them (ADR-0024). Whoever changes them tells [minyanimChanged]. */
    val minyanim: MinyanimRepository by lazy { MinyanimRepository(database.minyanim(), clock) }
    val automations: AutomationsRepository by lazy { AutomationsRepository(database, clock) }
    override val settings: SettingsRepository by lazy {
        val versionName = AndroidInstalledApp(context).versionName
        SettingsRepository(context.settingsDataStore, defaultUpdateChannel = UpdateSources.defaultChannel(versionName))
    }

    /** The changes of every version, and those of the last update ("מה חדש"). */
    val whatsNew: WhatsNew by lazy { WhatsNew(context.assets, settings, WhatsNew.Install.of(context)) }

    /**
     * The look of the app's windows, read once the process starts ([OzerApp]). A window has the chosen look from its
     * first frame when it was read by then, and does not work out the default one first.
     */
    val appearance: StateFlow<AppearanceSettings> by lazy {
        settings.appearance.stateIn(appScope, SharingStarted.Eagerly, AppearanceSettings())
    }

    val reminderScheduler: ReminderScheduler by lazy {
        ReminderScheduler(context, clock, ReminderRings(context.reminderRingsDataStore))
    }

    /** The alerts of our calendar's events; told of every change of an event. */
    val eventAlerts: EventAlerts by lazy { EventAlerts(context, clock, events, { settings.alertStyle.first() }) }

    /** The reminders before the prayers; told of every change of one ([minyanimChanged]). */
    val minyanAlerts: MinyanAlerts by lazy {
        MinyanAlerts(context, clock, minyanim, zmanimPlace, { settings.alertStyle.first() })
    }

    /** What a tap on a reminder does, here and on the widget, with a way back. */
    val reminderChanges: ReminderChanges by lazy {
        ReminderChanges(context, reminders, notes, reminderScheduler)
    }

    val noteTrash: NoteTrash by lazy { NoteTrash(notes, reminders, SchedulerAlarms(reminderScheduler)) }

    /** Everything that the user made here, to a file and from it (docs/platform/backup.md). */
    val backups: AppBackups by lazy {
        AppBackups(
            Backups(database, context.settingsDataStore, clock, AndroidInstalledApp(context).versionName, nfcTags),
            before = File(context.noBackupFilesDir, "before-restore.json"),
            reminders = { reminders.pendingNow().map { it.id } },
            onRestored = { replaced, rangUntil ->
                // What is on the phone is of rows that are gone, and their ids may be of others now.
                replaced.forEach(reminderScheduler::cancel)
                Alerts.closeOf(context, "reminder-", "event-", "minyan-")
                eventAlerts.forgetPutOff(rangUntil)
                reminderScheduler.passedElsewhere(reminders, rangUntil)
                alarmRestorer.restore()
                // The names of the synagogues are known again too, and the automations are armed anew.
                minyanimChanged()
            },
        )
    }

    /** Sets again what a force stop or a reboot clears; [OzerApp] runs it each time the process starts. */
    val alarmRestorer: AlarmRestorer by lazy {
        AlarmRestorer(
            reminders,
            reminderScheduler,
            automationManager,
            automationQueue,
            stopwatch,
            timers,
            events = { eventAlerts.reschedule() },
            minyanim = { minyanAlerts.reschedule() },
            widgets = { WidgetUpdater(context, this).refresh(*WidgetKind.entries.toTypedArray()) },
            wasForceStopped = lastExit::wasForceStop,
        )
    }

    /** Whether the phone force-stopped the app, which the settings warn about. */
    val lastExit: LastExit by lazy { LastExit(context) }

    /**
     * The time zone automations are armed in: the clock's, which is the device's as it is now ([DeviceClock]), since a
     * time zone change does not restart the process; with a test clock, the clock's.
     */
    private val zone: () -> ZoneId = { clock.zone }

    /** The steps that wait for their time (ADR-0027). */
    val laterRuns: LaterRuns by lazy {
        PrefsLaterRuns(context.getSharedPreferences("later_runs", Context.MODE_PRIVATE))
    }

    /** Saves, arms and runs automations (docs/platform/automation.md); the engine saves confirmed ones through it. */
    val automationManager: AutomationManager by lazy {
        AutomationManager(
            repository = automations,
            runner = { engine.automations() },
            paused = { settings.automationsPaused.first() },
            alarms = AutomationAlarmScheduler(context),
            notifier = AutomationNotifications(context),
            clock = clock,
            laters = laterRuns,
            zone = zone,
        )
    }

    /** The user's own commands ("כשאני אומר לילה טוב…"), which run when a request says them ([runByName]). */
    val saidCommands: SaidCommands by lazy {
        SaidCommands(automations, automationManager, {
            engine
        }, { engineFactory.loadRegistry().registry.globalLexicon })
    }

    /** Where the receivers hand automation work that needs the engine: WorkManager. */
    open val automationQueue: AutomationQueue by lazy { WorkAutomationQueue(context) }

    /** Hands events on the phone to the automations that wait for them. */
    val automationEvents: AutomationEvents by lazy { AutomationEvents(automations, automationQueue) }

    /**
     * What automations wait for on the phone: the trigger's answer of each one that is on and waits for an event, and
     * the end of each trigger whose changes wait to be put back ("בסיום"), which [DeviceEvents.matches] reads alike.
     */
    private val awaited: Flow<List<Map<String, Any?>>> by lazy {
        combine(automations.watching, automations.restoreEndsFlow) { all, ends ->
            all.mapNotNull { saved -> saved.watched() } + ends.mapNotNull { AutomationManager.data(it.previous) }
        }
    }

    /** The `watch` of each thing automations wait for on the phone ([awaited]). */
    private val watchingEvents: Flow<Set<String>> by lazy {
        awaited.map { all -> all.mapNotNullTo(mutableSetOf()) { it["watch"]?.toString() } }
    }

    /** Listens on the phone for the events automations wait for; started with the process ([OzerApp]). */
    val phoneEvents: PhoneEventWatcher by lazy {
        PhoneEventWatcher(
            context,
            watching = watchingEvents,
            deviceState = AndroidDeviceState(context, capabilities),
            dispatch = { event -> automationEvents.dispatch(event) },
        )
    }

    /** The saved places, for `trigger.place`. */
    val savedPlaces: SavedPlaces by lazy { PlacesToWaitFor(settings.places::first) }

    /** Watches the places automations wait for, with Android's proximity alerts; started with the process ([OzerApp]). */
    val placeAlerts: PlaceAlerts by lazy {
        PlaceAlerts(
            watching = awaited,
            geofences = AndroidGeofences(context),
            store = PlacePresenceStore(context.getSharedPreferences("place_presence", Context.MODE_PRIVATE)),
            position = { (location.current() as? PositionSource.Result.Found)?.fix },
        )
    }

    /** The NFC tags that automations call by a name (`trigger.nfc`). */
    val nfcTags: NfcTags by lazy {
        NfcTags(
            prefs = context.getSharedPreferences("nfc_tags", Context.MODE_PRIVATE),
            automations = automations::all,
            dispatch = { event -> automationEvents.dispatch(event) },
        )
    }

    /** The events that `trigger.calendar.event` waits for, of both calendars. */
    val calendarTimes: CalendarTimes by lazy {
        AppCalendarTimes(calendar, phoneCalendar, phoneShown = { settings.calendar.first().deviceEvents })
    }

    /** Follows the calendar for the automations that wait for its events or its changes; started with the process. */
    val calendarFollower: CalendarFollower by lazy {
        CalendarFollower(
            followed = automations.automations.map { all -> all.any { it.enabled && CalendarFollower.follows(it) } },
            ownChanges = events.observeBetween(Instant.EPOCH, Instant.ofEpochMilli(Long.MAX_VALUE / 2)),
            shown = settings.calendar.map { it.deviceEvents },
            phoneWatch = WorkPhoneCalendarWatch(context),
            snapshots = PrefsCalendarSnapshots(context.getSharedPreferences("calendar_seen", Context.MODE_PRIVATE)),
            calendar = calendar,
            source = { settings.calendar.first().deviceEvents && phoneCalendar.canRead() },
            today = { LocalDate.now(clock.withZone(zone())) },
            dispatch = { event -> automationEvents.dispatch(event) },
            rearm = { automationManager.rearmFollowing() },
        )
    }

    /** Keeps [phoneEvents] listening while the app is closed, when it is not the default assistant. */
    val backgroundListening: BackgroundListening by lazy {
        BackgroundListening(
            context,
            watching = watchingEvents,
            enabled = combine(settings.listenInBackground, settings.automationsPaused) { on, paused -> on && !paused },
            isAssistant = capabilities::isDefaultAssistant,
        )
    }

    val stopwatch: Stopwatch by lazy {
        Stopwatch(PrefsStopwatchStore(context), clock, StopwatchNotifier(context, clock))
    }

    /** The assistant's own timers (docs/design/screens.md §16). */
    val timers: Timers by lazy {
        Timers(PrefsTimerStore(context), clock, TimerNotifier(context, clock), AndroidTimerAlarms(context))
    }
    val appIndex: AppIndex by lazy { AppIndex(context) }
    val capabilities: CapabilityChecker by lazy { CapabilityChecker(context) }
    val voiceOutputs: VoiceOutputs by lazy { VoiceOutputs(context, capabilities) }
    val deviceInfo: DeviceInfo by lazy { DeviceInfo(context) }
    val speechEngines: SpeechEngines by lazy { SpeechEngines(context) }

    /** The sound and the vibration when listening starts and ends, as the switches in settings say. */
    val listeningCue: ListeningCue by lazy {
        AndroidListeningCue(context, appScope) { settings.assistant.first() }
    }

    /** Whether the phone is locked, and which requests wait for it to be unlocked. */
    val lockedPhone: LockedPhone by lazy { LockedPhone(context) { settings.assistant.first().privateWhileLocked } }
    val headsetButton: HeadsetButton by lazy { HeadsetButton(context) }

    /** Opens other apps' screens for the tools; [OzerApp] lets it know which of ours are seen. */
    val screens: Screens by lazy { Screens(context, capabilities) }
    val intentLauncher: IntentLauncher by lazy { AndroidIntentLauncher(context, screens) }

    /** The phone's position, for "איפה אני" and zmanim "לפי המיקום". */
    val location: LocationReader by lazy { LocationReader(context) }

    /** Apps that answer the inter-app query contract (`app.query`, docs/skills-system/app-query.md). */
    val apps: AppQueries by lazy { AppQueryChannel(context) }

    /** Public transport from Moovidos, through the same contract, offline (`transit.*`). */
    val transit: TransitApi by lazy { MoovidosApi(apps) }

    /** The text of the screen the assistant was opened over, while its window is open (`screen.read`). */
    val screen: ScreenContent = ScreenContent()

    /** The same screen however the assistant was opened, for `screen.read` and `screen.capture`. */
    val screenLook: ScreenLook by lazy {
        ScreenLook(
            content = screen,
            root = root,
            rootEnabled = { settings.assistant.first().rootActions },
            isAssistant = AssistantService::running,
            session = AssistantService::look,
            ownInSight = screens::ownInSight,
            dir = java.io.File(context.cacheDir, "screen"),
        )
    }

    /** The notifications and players of the phone, once the user gives notification access. */
    val notifications: NotificationSource get() = phoneNotifications
    private val phoneNotifications: AndroidNotifications by lazy { AndroidNotifications(context) }

    /** The players of the phone and their libraries, for "תנגנו את האלבום…" and the order of what plays. */
    val musicPlayers: MusicPlayers by lazy {
        PhoneMusicPlayers(context, phoneNotifications, screens, songs, appScope)
    }

    /** The artists on the phone, for "תפעילו את …". */
    val musicNames: MusicNames by lazy { MusicNames(File(context.noBackupFilesDir, "artists"), songs) }

    private val songs: PhoneSongs by lazy { MediaStoreSongs(context, capabilities) }

    /** Every root command that ran, newest last. */
    val rootLog: RootLog by lazy { RootLog(java.io.File(context.filesDir, "root-actions.log")) }

    /** Root, for the closed list of device actions, once the user turns "פעולות רוט" on. */
    val root: RootShell by lazy { SuShell(rootLog) }

    val secureSettings: SecureSettings by lazy { SecureSettings(context) }

    /** Wikipedia from a file on the phone, for "מי היה הרמב״ם" (ADR-0023). */
    val wiki: OfflineWiki by lazy { OfflineWiki(context, settings) }

    /** The call that goes on or rings now, for "לסיים את השיחה" and "תענו לשיחה". */
    val call: OngoingCall by lazy {
        PhoneCall(context, root, rootEnabled = { settings.assistant.first().rootActions }, capabilities)
    }

    /** The paired Bluetooth devices, for "תתחברו לאוזניות". */
    val bluetooth: BluetoothDevices by lazy {
        PhoneBluetooth(context, root, rootEnabled = { settings.assistant.first().rootActions }, capabilities)
    }

    /**
     * Where zmanim are calculated when a request names no city: the city chosen in settings, Jerusalem by default. Read
     * from the settings on each use, by `zmanim.get` and for candle lighting in the suggested actions; the dashboard
     * and the Hebrew date widget follow the setting's flow.
     */
    val zmanimPlace: suspend () -> ZmanimPlace = { zmanimPlaceFor(settings.zmanim.first()) }

    /**
     * The zmanim place that [chosen] in settings says. "לפי המיקום" ([ZmanimPlaces.HERE]) is the last position the phone
     * found, without waiting, in the phone's time zone; Jerusalem until there is one, or without location access. A
     * height that the user wrote is of the city they chose, so it does not go with the phone.
     */
    fun zmanimPlaceFor(chosen: ZmanimSettings): ZmanimPlace {
        val here = chosen.city == ZmanimPlaces.HERE
        val place = if (here) {
            location.lastKnown()?.let { ZmanimPlaces.at(it.latitude, it.longitude, clock.zone) }
                ?: ZmanimPlaces.JERUSALEM
        } else {
            zmanimPlaceOf(chosen.city)
        }
        return place.copy(
            elevation = chosen.elevation?.takeIf { !here }?.toDouble() ?: place.elevation,
            byElevation = chosen.byElevation,
        )
    }

    /** Charger, headphones, the next alarm and reminder, and candle lighting, for the suggested actions. */
    val suggestionSignals: SuggestionSignalsSource by lazy {
        DeviceSignals(context, deviceInfo, reminders, zmanimPlace)
    }

    /** The flashlight, shared by `torch.set` and the torch tile, which shows its state. */
    val torch: TorchController by lazy { TorchController(context) }

    /** Whether Wi-Fi, Bluetooth, airplane mode and the other switches are on now (U8, ADR-0019). */
    val switchStates: SwitchStates by lazy { AndroidSwitchStates(context) }

    /** The live state of the switches that actions turn over, for their tiles (ADR-0019). */
    val actionStates: ActionStates by lazy {
        ActionStates(
            switches = switchStates,
            torchOn = { torch.isOn.takeIf { torch.available } },
            torchChanges = torch.state,
            direct = { settings.assistant.first().rootActions && root.available() },
        )
    }

    /** The app's actions and then the user's own, for "הפעולות שלי"; the app's alone when the user's cannot be read. */
    override val actions: Flow<List<Action>>
        get() = personalActions.actions
            .map { own -> ActionCatalog.all + own }
            .catch { e ->
                if (e is CancellationException) throw e
                emit(ActionCatalog.all)
            }

    /**
     * For the widgets, which collect it in the process's scope: a state that cannot be read is unknown, never an
     * exception that would end the collection (or, in tests, surface in the next one).
     */
    override fun switchStates(): Flow<Map<Switch, SwitchState>> = actionStates.observe(flowOf(Unit)).catch { e ->
        if (e is CancellationException) throw e
        emit(emptyMap())
    }

    override suspend fun runInPlace(id: String): Boolean = runWidgetActionInPlace(id)

    /** Neutral names for actions learned from history ("תתקשר לאמא" → "להתקשר לאמא"), from the Hebrew lexicon. */
    private val actionLabels: ActionLabels by lazy {
        ActionLabels(globalLexicon)
    }

    private val globalLexicon by lazy { engineFactory.globalLexicon() }

    /** "נווט לדני": where a contact lives. */
    private val contactAddresses by lazy { ContactAddresses(ContactsDirectory(context)) { globalLexicon.places } }

    /** Suggested actions for the dashboard, the assistant window and the widget (docs/design/screens.md §1). */
    override val suggestions: SuggestionFeed by lazy {
        SuggestionFeed(
            history = history.recent(SuggestionFeed.HISTORY_LIMIT),
            pinned = settings.pinnedSuggestions,
            signals = suggestionSignals,
            clock = clock,
            ranker = SuggestionRanker(labeler = { text -> runCatching { actionLabels.of(text) }.getOrDefault(text) }),
            hidden = settings.hiddenSuggestions,
            personal = personalActions.actions,
            fit = SuggestionsHere(this),
            rules = combine(settings.suggestionRules, personalActions.showWhen) { app, own -> app + own },
            checks = SuggestionRulesHere(this),
        )
    }

    /**
     * The Hebrew date widget's and the dashboard's day: the Hebrew date from ICU, and the parsha, the holiday, candle
     * lighting and the next zman from `:core:builtins` (KosherJava) at the place of [zmanim] (docs/design/widgets.md).
     */
    override fun hebrewDay(now: LocalDateTime, zmanim: ZmanimSettings): HebrewDayInfo =
        HebrewDates.dayInfo(now, clock.zone, zmanimPlaceFor(zmanim))

    /**
     * The day's zmanim from `:core:builtins` (KosherJava), as the zmanim screen has them, each at its last time (the
     * Gra's where there are two), moved from the place's time zone to the phone's.
     */
    override fun dayZmanim(date: LocalDate, zmanim: ZmanimSettings): List<WidgetZman> {
        val place = zmanimPlaceFor(zmanim)
        return DayZmanim.day(date, place).map { zman ->
            val here = date.atTime(zman.last).atZone(place.zone).withZoneSameInstant(clock.zone).toLocalDateTime()
            WidgetZman(zman.id, zman.name, here)
        }.sortedBy { it.at }
    }

    override val zmanimNames: Map<String, String> get() = DayZmanim.names

    /** The coming prayers, as `minyanim.next` works them out, in the phone's time zone. */
    override suspend fun comingMinyanim(now: LocalDateTime, zmanim: ZmanimSettings): WidgetMinyanim? {
        val coming = MinyanTimes.after(now.atZone(clock.zone), minyanim.all().rules(), zmanimPlaceFor(zmanim))
        val first = coming.firstOrNull() ?: return null
        val prayers = coming.takeWhile { it.date == first.date }.map { minyan ->
            WidgetZman(
                id = "${minyan.rule.id}",
                name = minyan.rule.prayer.label,
                at = minyan.at.toLocalDateTime(),
                where = minyan.rule.shul,
            )
        }
        return WidgetMinyanim(HebrewText.relativeDay(first.date, now.toLocalDate()), prayers.toList())
    }

    override val minyanimChanges: Flow<Any> get() = minyanim.shuls

    /** The calendar's month (`markedMonth`, as the calendar screen draws it) for the month widget. */
    override suspend fun month(today: LocalDate, offset: Int): WidgetMonth? = runCatching {
        val shown = settings.calendar.first()
        markedMonth(today, shown, offset).forWidget(shown.dates, context.resources)
    }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    override val calendarChanges: Flow<Any>
        get() = events.observeBetween(Instant.EPOCH, Instant.ofEpochMilli(Long.MAX_VALUE / 2))

    override fun zmanimPlaceName(zmanim: ZmanimSettings): String? =
        zmanimPlaceFor(zmanim).name.takeIf { it.isNotBlank() }

    override fun nextAlarm(): Instant? = runCatching { deviceInfo.nextAlarm() }.getOrNull()?.let(Instant::ofEpochMilli)

    override suspend fun completeReminder(id: Long, at: Instant) {
        reminderChanges.complete(id, at.toEpochMilli())
    }

    /** The phone's calendars (`READ_CALENDAR`), beside our own on the calendar screen. */
    open val phoneCalendar: CalendarSource by lazy { CalendarReader(context) }

    /** The day's events of both calendars: `calendar.events`, and the meetings of "הבא בתור". */
    open val calendar: CalendarSource by lazy {
        AllEvents(events, phoneCalendar, { settings.calendar.first() }, zone)
    }

    override suspend fun upcomingEvents(now: LocalDateTime): List<WidgetEvent> =
        runCatching { calendar.upcoming(now, UPCOMING_EVENTS) }.getOrDefault(emptyList()).map {
            WidgetEvent(
                id = it.eventId,
                title = it.title,
                begin = Instant.ofEpochMilli(it.beginMillis),
                end = Instant.ofEpochMilli(it.endMillis),
                own = it.own,
            )
        }

    /**
     * Official packs are signed with the project's key (docs/skills-system/security.md). Without
     * `assets/keys/packs.pub` imports still work, but are shown as "cannot verify the signature".
     */
    val packVerifier: PackVerifier by lazy { PackVerifier(PackKeys.load(context.assets)) }

    /** Packs imported from files, after review (docs/platform/updates.md §8). */
    val packStore: PackStore by lazy { PackStore(File(context.filesDir, "packs/imported")) }

    /** Reads the packs and builds the engine from them. One for the app, so that the packs are read once. */
    val engineFactory: EngineFactory by lazy {
        EngineFactory(context.assets, packStore, names = { runBlocking { knownThings() } })
    }

    /**
     * What the assistant can do on this phone, so that only that is offered: apps that are installed, and tools that
     * have what they need. It asks Android each time, and reads the packs the first time: not on the main thread.
     */
    fun availability(): Availability = engineFactory.availability(intentLauncher, capabilities)

    /** What the skills screen shows: the packs in use, their tested sentences and answers (docs/design/screens.md §8). */
    val skills: SkillsIndex by lazy { SkillsIndex(this) }

    /** The updater's notifications ("עדכונים" channel). */
    val updateNotifier: AndroidUpdateNotifier by lazy { AndroidUpdateNotifier(context) }

    /**
     * The update checker for the app and the packs (docs/platform/updates.md): the app's only network access
     * (AGENTS.md rule 7). Its state is a cache in `noBackupFilesDir`, so a backup never carries it to another device.
     */
    val updates: UpdateManager by lazy {
        val reader = PackReader(packVerifier)
        UpdateManager(
            settings = settings.updates,
            store = UpdateStore(File(context.noBackupFilesDir, "updates")),
            http = UrlConnectionHttpClient(),
            app = AndroidInstalledApp(context),
            packs = AndroidInstalledPacks(context.assets, packStore, reader),
            packReader = reader,
            packStore = packStore,
            apkInspector = AndroidApkInspector(context),
            installer = PackageInstallerBackend(context),
            network = AndroidNetworkStatus(context),
            notifier = updateNotifier,
            scheduler = WorkUpdateScheduler(context),
            clock = clock,
            scope = appScope,
        )
    }

    /** Platform builtins (docs/skills-system/builtins.md): notes, reminders, lists, device, apps, phone. */
    val builtins: List<Builtin> by lazy { platformBuiltins(this) }

    /** The words that speech recognition hears wrong from this user (docs/platform/speech.md §5.2). */
    val hearing: HearingFixes by lazy {
        object : HearingFixes {
            override suspend fun all() = settings.hearing.first().map { (heard, meant) -> HeardFix(heard, meant) }
            override suspend fun add(fix: HeardFix) = settings.setHearing(fix.heard, fix.meant)
            override suspend fun remove(fix: HeardFix) = settings.setHearing(fix.heard, null)
        }
    }

    /** The bus stops that were asked about, by their names. */
    val askedStops: AskedStops by lazy { AskedStops(context.askedStopsDataStore) }

    /** The titles that the lists among [this] were given, or those of the other notes. */
    private fun List<Note>.titles(lists: Boolean): List<String> =
        filter { it.checklist == lists && it.title.isNotBlank() }.map { it.title }

    /** The names of what the phone has, for "תפעילו את …" (U64), "תוסיפו ל…" and for a name alone. */
    private val knownNames: KnownNamesIndex by lazy {
        KnownNamesIndex(
            kept = mapOf(
                Known.AUTOMATIONS to automations.automations.map { list -> list.flatMap(KnownNamesIndex::called) },
                Known.LISTS to notes.notes.map { KnownNamesIndex.withoutArticle(it.titles(lists = true)) },
                Known.NOTES to notes.notes.map { KnownNamesIndex.ofNotes(it.titles(lists = false)) },
                Known.STOPS to askedStops.names,
                Known.ARTISTS to musicNames.shown,
            ),
            read = mapOf(
                Known.CONTACTS to ContactsDirectory(context)::names,
                Known.ARTISTS to musicNames::all,
            ),
            scope = appScope,
        )
    }

    /** Guesses what the rules do not understand (docs/nlu/learned-layer.md). It outlives an engine: packs change it too. */
    private val learnedLayer: LearnedLayer by lazy {
        LearnedLayer(context.assets, File(context.noBackupFilesDir, "learned"), appScope)
    }

    private val deferredEngine: DeferredAssistantEngine by lazy {
        DeferredAssistantEngine(appScope, explain = { reason -> Failures.text(reason)?.let(context::getString) }) {
            createEngine()
        }
    }

    /**
     * The only object the UI talks to (docs/architecture.md §3). It is ready at once: the real engine is built off the
     * main thread ([createEngine]), and a request that comes earlier waits for it.
     */
    val engine: AssistantEngine get() = deferredEngine

    /**
     * Starts building the engine, and builds it again whenever imported packs change, or the names of the places the user
     * saved or of the synagogues, which the packs' lists have. [OzerApp] calls it once.
     */
    fun startEngine() {
        deferredEngine.warmUp()
        appScope.launch {
            combine(packStore.revision, settings.places, minyanim.shuls) { revision, places, shuls ->
                revision to places.names() + shuls.names()
            }.withIndex().collect { (i, of) ->
                // The first is what the engine that is being built reads.
                if (i == 0) engineOf.compareAndSet(null, of) else renewEngine(of)
            }
        }
    }

    /** What the engine in use was made of: the imported packs, and the names of the places and the synagogues. */
    private val engineOf = MutableStateFlow<Any?>(null)

    private suspend fun madeOf(): Any = packStore.revision.value to knownThings()

    /** The names of the user's own things that lists of the packs take. */
    private suspend fun knownThings(): Map<KnownKind, List<KnownName>> =
        settings.places.first().names() + minyanim.all().names()

    private fun renewEngine(of: Any) {
        if (engineOf.getAndUpdate { of } != of) deferredEngine.reload()
    }

    /** Saves [place], and what is asked of the [engine] from now on is asked of one that knows its name. */
    suspend fun savePlace(place: SavedPlace): SavedPlace = settings.savePlace(place).also { renewEngine(madeOf()) }

    /** Removes the place [id] that was added; home and work only lose what was saved for them. */
    suspend fun removePlace(id: String) {
        settings.removePlace(id)
        renewEngine(madeOf())
    }

    /**
     * After any change of the synagogues or their prayers: what is asked from now on knows their names, the reminders are
     * set anew, and so are the automations that wait for a minyan.
     */
    suspend fun minyanimChanged() {
        renewEngine(madeOf())
        minyanAlerts.reschedule()
        automationQueue.rearmAll()
    }

    /**
     * The single place where the engine is built, on a background thread: the packs in the APK and the imported ones,
     * the Hebrew lexicon, the rules recognizer, and the pure and platform builtins ([EngineFactory]).
     */
    open fun createEngine(): AssistantEngine = engineFactory.create(
        builtins,
        intentLauncher,
        capabilities,
        clock,
        zmanimPlace,
        automations = automationManager,
        later = automationManager,
        apps = appIndex::installedApps,
        known = knownNames::known,
        choices = SettingsChoices(settings),
        picks = SettingsPicks(settings),
        privacy = lockedPhone,
        learned = learnedLayer,
        entities = PlaceResolver(
            address = { contactAddresses.of(it) },
            shuls = { minyanim.all().map { it.shul } },
            places = settings.places::first,
        ),
    )
}

/** How many of the calendar's coming events the next up widget gets: with the reminders, a screenful. */
private const val UPCOMING_EVENTS = 5

/**
 * The zmanim city with the id chosen in settings, or Jerusalem for none or an id this version does not know. For
 * "לפי המיקום" use [AppGraph.zmanimPlaceFor], which knows the position.
 */
fun zmanimPlaceOf(id: String?): ZmanimPlace = id?.let(ZmanimPlaces::find) ?: ZmanimPlaces.JERUSALEM

/** [HebrewYearly] of core:builtins, for yearly Hebrew reminders in android/data. */
internal object HebrewYearlyDates : HebrewYearlyCalendar {
    override fun of(date: LocalDate): Pair<Int, Int> = HebrewYearly.of(date)

    override fun next(day: Int, month: Int, rule: String?, from: LocalDate): LocalDate =
        HebrewYearly.next(day, month, rule, from)

    override fun inMonth(day: Int, from: LocalDate): LocalDate = MonthDays.inHebrewMonth(day, from)
}
