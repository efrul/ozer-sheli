package io.github.efrul.ozersheli

import android.app.Application
import io.github.efrul.ozersheli.alerts.Alerts
import io.github.efrul.ozersheli.automations.AutomationNotifications
import io.github.efrul.ozersheli.automations.ListeningService
import io.github.efrul.ozersheli.calls.PhoneCallReceiver
import io.github.efrul.ozersheli.platform.Screens
import io.github.efrul.ozersheli.reminders.SystemEventReceiver
import io.github.efrul.ozersheli.stopwatch.StopwatchNotifier
import io.github.efrul.ozersheli.surfaces.followDictationPlaces
import io.github.efrul.ozersheli.updates.AndroidUpdateNotifier
import io.github.efrul.ozersheli.widgets.WidgetDependencies
import io.github.efrul.ozersheli.widgets.WidgetDependenciesProvider
import io.github.efrul.ozersheli.widgets.WidgetPreviews
import io.github.efrul.ozersheli.widgets.WidgetUpdater
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * An application that everything of an [AppGraph] in the background is under, also of a graph that a test builds for
 * itself. A test ends it with its application: what waits for a setting holds on to the graph otherwise.
 */
internal interface BackgroundWork {
    val work: Job
}

/** The application: owns the [AppGraph] (ADR-0008) and starts the few things that run for the whole process. */
class OzerApp :
    Application(),
    BackgroundWork,
    WidgetDependenciesProvider {
    lateinit var graph: AppGraph
        private set

    override val widgetDependencies: WidgetDependencies get() = graph

    override val work: Job = SupervisorJob()

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        SystemEventReceiver.rememberBoot(this)
        // Read before the first window needs it.
        graph.appearance
        graph.screens.follow(this)
        graph.startEngine()
        // The installed apps' names, so that a name alone opens its app; installing or removing one reloads them.
        graph.appIndex.start(graph.appScope)
        Alerts.createChannels(this)
        AutomationNotifications.createChannel(this)
        Screens.createChannel(this)
        ListeningService.createChannel(this)
        StopwatchNotifier.createChannel(this)
        AndroidUpdateNotifier.createChannel(this)
        // The alarms and the stopwatch's notification go when the phone force-stops the app: set again at every start.
        graph.appScope.launch { graph.alarmRestorer.onProcessStart() }
        // Notes that have been in the trash long enough.
        graph.appScope.launch { graph.notes.purge() }
        // The icons that dictate into a list or a note, also when it was deleted or renamed by voice.
        graph.appScope.launch { graph.followDictationPlaces() }
        graph.appScope.launch {
            graph.settings.assistant.collect { graph.speechEngines.preferred = it.speechEngine }
        }
        // "מציאת הטלפון" hears of calls only while it is on.
        graph.appScope.launch {
            graph.settings.assistant.map { it.findPhone }.distinctUntilChanged()
                .collect { PhoneCallReceiver.enable(this@OzerApp, it) }
        }
        // A zmanim trigger without a city fires at the city in settings: choosing another one, or its height, moves it.
        graph.appScope.launch {
            graph.settings.zmanim.drop(1).collect {
                graph.automationQueue.rearmAll()
                graph.minyanAlerts.reschedule()
            }
        }
        // The battery, the charger, headphones, Wi-Fi and Bluetooth, for the automations that wait for them.
        graph.phoneEvents.start(graph.appScope)
        // The saved places they wait for: proximity alerts, set again here since a reboot clears them.
        graph.placeAlerts.start(graph.appScope)
        // A place saved somewhere else moves the circle its automations wait for.
        graph.appScope.launch {
            graph.settings.places.map { places -> places.associate { it.id to it.position } }.distinctUntilChanged()
                .drop(1).collect { graph.automationQueue.rearmAll() }
        }
        // The calendar, for the automations that wait for its events.
        graph.calendarFollower.start(graph.appScope)
        // Without the assistant role, a foreground service keeps that listening while the app is closed.
        graph.backgroundListening.start(graph.appScope)
        WidgetUpdater(this, graph).start(graph.appScope)
        graph.appScope.launch { WidgetPreviews.publishOnce(this@OzerApp) }
        // The daily update check (WorkManager) follows the "עדכונים" setting; "off" cancels it.
        graph.updates.start()
    }

    /**
     * Only a simulated phone calls this, at the end of every test. What would go on waiting there for a setting or a
     * note keeps its whole graph in memory, with all that the assistant understands, until the tests have no more.
     */
    override fun onTerminate() {
        work.cancel()
        super.onTerminate()
    }
}
