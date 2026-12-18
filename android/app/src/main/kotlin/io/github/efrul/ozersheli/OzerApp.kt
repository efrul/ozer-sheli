package io.github.efrul.ozersheli

import android.app.Application
import io.github.efrul.ozersheli.automations.AutomationNotifications
import io.github.efrul.ozersheli.reminders.Notifications
import io.github.efrul.ozersheli.updates.AndroidUpdateNotifier
import io.github.efrul.ozersheli.widgets.WidgetDependencies
import io.github.efrul.ozersheli.widgets.WidgetDependenciesProvider
import io.github.efrul.ozersheli.widgets.WidgetPreviews
import io.github.efrul.ozersheli.widgets.WidgetUpdater
import kotlinx.coroutines.launch

/** The application: owns the [AppGraph] (ADR-0008) and starts the few things that run for the whole process. */
class OzerApp :
    Application(),
    WidgetDependenciesProvider {
    lateinit var graph: AppGraph
        private set

    override val widgetDependencies: WidgetDependencies get() = graph

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.startEngine()
        Notifications.createChannels(this)
        AutomationNotifications.createChannel(this)
        AndroidUpdateNotifier.createChannel(this)
        graph.appScope.launch {
            graph.settings.assistant.collect { graph.speechEngines.preferred = it.speechEngine }
        }
        WidgetUpdater(this, graph).start(graph.appScope)
        graph.appScope.launch { WidgetPreviews.publishOnce(this@OzerApp) }
        // The daily update check (WorkManager) follows the "עדכונים" setting; "off" cancels it.
        graph.updates.start()
    }
}
