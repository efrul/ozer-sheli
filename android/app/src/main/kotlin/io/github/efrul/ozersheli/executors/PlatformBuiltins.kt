package io.github.efrul.ozersheli.executors

import android.nfc.NfcAdapter
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.automations.AndroidPhoneScreen
import io.github.efrul.ozersheli.automations.AutomationShortcuts
import io.github.efrul.ozersheli.builtins.ConditionAlert
import io.github.efrul.ozersheli.builtins.ConditionApp
import io.github.efrul.ozersheli.builtins.ConditionEvent
import io.github.efrul.ozersheli.builtins.ConditionPlace
import io.github.efrul.ozersheli.builtins.DeviceConditions
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.MinyanNext
import io.github.efrul.ozersheli.builtins.Minyanim
import io.github.efrul.ozersheli.builtins.MinyanimTimes
import io.github.efrul.ozersheli.builtins.PhoneApp
import io.github.efrul.ozersheli.builtins.PhoneApps
import io.github.efrul.ozersheli.builtins.TriggerAlarm
import io.github.efrul.ozersheli.builtins.TriggerApp
import io.github.efrul.ozersheli.builtins.TriggerCalendarChange
import io.github.efrul.ozersheli.builtins.TriggerCalendarEvent
import io.github.efrul.ozersheli.builtins.TriggerMinyan
import io.github.efrul.ozersheli.builtins.TriggerNfc
import io.github.efrul.ozersheli.builtins.TriggerNotification
import io.github.efrul.ozersheli.builtins.TriggerPlace
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.events.DayPlans
import io.github.efrul.ozersheli.minyan.rules
import io.github.efrul.ozersheli.platform.AndroidDeviceState
import io.github.efrul.ozersheli.platform.AndroidSms
import io.github.efrul.ozersheli.platform.AppActions
import io.github.efrul.ozersheli.platform.CallLogReader
import io.github.efrul.ozersheli.platform.ContactsDirectory
import io.github.efrul.ozersheli.platform.PhoneCall
import io.github.efrul.ozersheli.platform.ScreenTime
import io.github.efrul.ozersheli.platform.SensorCompass
import io.github.efrul.ozersheli.platform.WhereNow
import io.github.efrul.ozersheli.tts.PhoneVoice
import io.github.efrul.ozersheli.tts.VoiceSpeed
import kotlinx.coroutines.flow.first
import java.time.LocalDateTime

/**
 * All platform builtins (docs/skills-system/builtins.md). The engine gets these together with the pure builtins
 * from `core:builtins`; ids must not repeat.
 */
fun platformBuiltins(graph: AppGraph): List<Builtin> {
    val alarms = SchedulerAlarms(graph.reminderScheduler)
    val zone = { graph.clock.zone }
    val directCalls: suspend () -> Boolean = { graph.settings.assistant.first().directCalls }
    val paused: suspend () -> Boolean = { graph.settings.automationsPaused.first() }
    val newestFirst: suspend () -> List<SavedAutomation> = { graph.automations.automations.first() }
    val context = graph.context
    val screens = graph.screens
    val plans = DayPlans(graph.calendar, graph.reminders, zone)
    val places: suspend () -> List<SavedPlace> = graph.settings.places::first
    val saidMinyanim = Minyanim { graph.minyanim.all().rules() }
    val dayNames: suspend () -> DayNames = {
        DayNames(HebrewDates(graph.zmanimPlace().inIsrael), graph.settings.calendar.first().dates)
    }
    val screenNow = AndroidPhoneScreen(context, graph.notifications)
    val phoneApps = PhoneApps { name -> graph.appIndex.resolve(name)?.let { PhoneApp(it.packageName, it.label) } }
    val voice = PhoneVoice(context)
    val wikiTalk = WikiTalk()
    val toggle = DeviceToggle(
        root = graph.root,
        secure = graph.secureSettings,
        rootEnabled = { graph.settings.assistant.first().rootActions },
        openPanel = { panel -> SettingsOpen.open(context, screens, panel) },
        states = graph.switchStates,
    )
    val holdable = Holdable(RingerSet(context, screens), DndSet(context, screens), TorchSet(graph.torch), toggle)
    val ownAlarm: suspend (LocalDateTime) -> LocalDateTime? = { now ->
        OwnAlarms.next(graph.reminders.pendingNow(), now.atZone(zone()).toInstant())
            ?.let { LocalDateTime.ofInstant(it, zone()) }
    }
    return listOf(
        NotesCreate(graph.notes),
        NotesAppend(graph.notes),
        NotesSearch(graph.notes),
        HistoryLast(graph.history) { graph.settings.assistant.first().historyEnabled },
        NotesRead(graph.notes),
        NotesDelete(graph.notes, graph.noteTrash),
        RemindersCreate(graph.reminders, alarms, zone),
        RemindersList(plans, dayNames),
        RemindersComplete(graph.reminders, alarms, zone),
        RemindersMove(graph.reminders, alarms, zone),
        RemindersSnooze(graph.reminders, alarms, zone),
        ListsAdd(graph.lists),
        ListsRemove(graph.lists),
        ListsShow(graph.lists),
        ListsCreate(graph.lists),
        ListsAll(graph.lists),
        ListsHas(graph.lists),
        ListsChange(graph.lists),
        ListsMove(graph.lists),
        ListsClearDone(graph.lists),
        TorchSet(graph.torch),
        VolumeSet(context),
        VolumeAdjust(context),
        VolumeSound(context),
        RingerSet(context, screens),
        DndSet(context, screens),
        BrightnessSet(context, screens),
        RotationSet(context, screens),
        ScreenTimeout(context, screens),
        TextSize(context, screens),
        ScreenTurn(context, screens),
        UsageTime(AndroidUsage(context, graph.appIndex, ScreenTime(context) { graph.clock.zone })),
        PhoneVibrate(context),
        NotifyShow(context),
        ClipboardCopy(context),
        BatteryStatusBuiltin(graph.deviceInfo::battery),
        StorageStatusBuiltin(graph.deviceInfo),
        ClipboardRead(context),
        ClipboardWrite(context),
        MediaLatest(context, graph.capabilities, screens),
        SettingsOpen(context, screens),
        MediaControl(context),
        AppsOpen(context, graph.appIndex, screens),
        IntentSend(context, screens),
        AppsFind(graph.appIndex),
        AppsActions(graph.appIndex::resolve, AppActions(context)::of),
        PhoneDial(context, screens, directCalls),
        PhoneEnd(graph.call),
        PhoneAnswer(graph.call),
        ContactsFind(ContactsDirectory(context), graph.lockedPhone::isClosed),
        ContactsNumbers(ContactsDirectory(context)),
        ContactsAddress(ContactsDirectory(context)),
        ContactsWho(ContactsDirectory(context)),
        ContactsMail(ContactsDirectory(context)),
        ContactsWhatsApp(ContactsDirectory(context)),
        CalendarEvents(plans, dayNames, canConnect = {
            graph.settings.calendar.first().deviceEvents && !graph.phoneCalendar.canRead()
        }),
        EventsAdd(graph.events, { graph.settings.calendar.first() }, zone, changed = graph.eventAlerts::reschedule),
        EventsChange(graph.events, zone, changed = graph.eventAlerts::reschedule),
        CallLogLast(CallLogReader(context, zone)),
        CallLogFind(CallLogReader(context, zone)),
        SystemAlarms(context).let { alarms -> AlarmNext(alarms, alarms::label, ownAlarm) },
        StopwatchStart(graph.stopwatch),
        StopwatchStop(graph.stopwatch),
        StopwatchStatus(graph.stopwatch),
        TimersStart(graph.timers, graph.clock),
        TimersStop(graph.timers, graph.clock),
        TimersChange(graph.timers, graph.clock),
        TimersLeft(graph.timers, graph.clock),
        SmsSend(AndroidSms(context, screens)),
        LocationHere(graph.location, graph.transit),
        TransitDepartures(graph.transit, graph.askedStops::add),
        TransitNearby(graph.transit),
        TransitRoute(graph.transit),
        TransitLine(graph.transit),
        TransitDial(context, graph.transit, screens, directCalls),
        AppQuery(graph.apps),
        ContentQuery(ResolverRows(context.contentResolver)),
        NotificationsRead(graph.notifications) { java.time.ZoneId.systemDefault() },
        NotificationsReply(graph.notifications),
        NotificationsLatest(graph.notifications),
        MediaSession(graph.notifications),
        MediaSeek(graph.notifications),
        NotificationsClear(graph.notifications),
        MusicFind(graph.musicPlayers, graph.musicNames),
        MusicStart(graph.musicPlayers),
        MusicLibrary(graph.musicPlayers),
        MusicMode(graph.musicPlayers),
        ScreenRead(graph.screenLook),
        ScreenCapture(context, graph.screenLook),
        ScreenOff(graph.root) { graph.settings.assistant.first().rootActions },
        toggle,
        SettingState(graph.switchStates, { graph.torch.isOn }, AndroidPhoneSound(context)),
        SoundStatus(AndroidPhoneSound(context)),
        ChangeHold(
            holdable,
            later = { later, label -> graph.automationManager.keep(later, label) },
            waiting = { graph.laterRuns.all().mapNotNull { WaitingBack.of(it.id, it.later.plan) } },
            cancel = { graph.automationManager.cancelLater(it) },
        ),
        ChangeBack(holdable),
        BluetoothConnect(graph.bluetooth) { SettingsOpen.open(context, screens, "bluetooth") },
        BluetoothList(graph.bluetooth),
        BluetoothBattery(graph.bluetooth),
        WifiNetwork(AndroidDeviceState(context, graph.capabilities)),
        PhoneAbout(),
        WikiAnswer(graph.wiki, wikiTalk),
        WikiFact(graph.wiki, wikiTalk),
        WikiNext(wikiTalk),
        PlacesSaved(places),
        PlacesRemember(graph.location, places, graph::savePlace, graph::removePlace),
        TriggerPlace(graph.savedPlaces),
        TriggerApp(phoneApps),
        TriggerNotification(phoneApps),
        TriggerNfc { NfcAdapter.getDefaultAdapter(context) != null },
        TriggerAlarm { now -> listOfNotNull(SystemAlarms(context).next()?.at, ownAlarm(now)).minOrNull() },
        TriggerCalendarEvent(graph.calendarTimes),
        TriggerCalendarChange(graph.calendarTimes),
        SpeechSay(voice),
        AssistantVoice(VoiceSpeed(context), graph.settings::setVoiceReplies),
        HearingFix(graph.hearing) { graph.history.last()?.text },
        HearingList(graph.hearing),
        HearingForget(graph.hearing),
        NotificationsAloud(voice, graph.notifications),
        ConditionPlace(graph.savedPlaces, WhereNow(graph.location, graph.placeAlerts::isInside)),
        ConditionEvent(graph.calendarTimes),
        ConditionAlert(phoneApps, screenNow),
        ConditionApp(phoneApps, screenNow),
        MinyanNext(saidMinyanim, graph.zmanimPlace),
        MinyanimTimes(saidMinyanim),
        MinyanimAdd(graph.minyanim, graph::minyanimChanged),
        MinyanimRemind(graph.minyanim, graph::minyanimChanged),
        MinyanimChange(graph.minyanim, graph::minyanimChanged),
        MinyanimRemove(graph.minyanim, graph::minyanimChanged),
        TriggerMinyan(saidMinyanim, graph.zmanimPlace),
        AutomationsPause(pause = true, paused, graph.settings::setAutomationsPaused),
        AutomationsPause(pause = false, paused, graph.settings::setAutomationsPaused),
        AutomationsList(newestFirst, paused),
        AutomationsRun(newestFirst, graph.automationManager::runNow),
        AutomationsDelete(
            newestFirst,
            delete = { id ->
                graph.automationManager.delete(id)
                AutomationShortcuts.disable(context, id)
            },
            restore = { automation ->
                graph.automationManager.restore(automation)
                AutomationShortcuts.enable(context, automation.id)
            },
        ),
    ) + DeviceConditions.all(AndroidDeviceState(context, graph.capabilities))
}
