package io.github.efrul.ozersheli

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efrul.ozersheli.assist.AnswerHandoff
import io.github.efrul.ozersheli.assist.AssistantViewModel
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.platform.HebrewLocale
import io.github.efrul.ozersheli.surfaces.WakeActivity
import io.github.efrul.ozersheli.ui.OzerAppTheme
import io.github.efrul.ozersheli.ui.navigation.AutomationEditRoute
import io.github.efrul.ozersheli.ui.navigation.AutomationRoute
import io.github.efrul.ozersheli.ui.navigation.AutomationsRoute
import io.github.efrul.ozersheli.ui.navigation.CalendarRoute
import io.github.efrul.ozersheli.ui.navigation.EventRoute
import io.github.efrul.ozersheli.ui.navigation.HistoryRoute
import io.github.efrul.ozersheli.ui.navigation.HomeRoute
import io.github.efrul.ozersheli.ui.navigation.ListRoute
import io.github.efrul.ozersheli.ui.navigation.ListsRoute
import io.github.efrul.ozersheli.ui.navigation.MinyanimRoute
import io.github.efrul.ozersheli.ui.navigation.NoteRoute
import io.github.efrul.ozersheli.ui.navigation.NotesRoute
import io.github.efrul.ozersheli.ui.navigation.OzerNavHost
import io.github.efrul.ozersheli.ui.navigation.PacksRoute
import io.github.efrul.ozersheli.ui.navigation.RemindersRoute
import io.github.efrul.ozersheli.ui.navigation.ScreenLinks
import io.github.efrul.ozersheli.ui.navigation.SettingsRoute
import io.github.efrul.ozersheli.ui.navigation.StopwatchRoute
import io.github.efrul.ozersheli.ui.navigation.UpdatesRoute
import io.github.efrul.ozersheli.ui.navigation.ZmanimRoute
import io.github.efrul.ozersheli.ui.settings.SettingsTopic
import io.github.efrul.ozersheli.ui.settings.route
import io.github.efrul.ozersheli.ui.skills.SkillsRoute
import io.github.efrul.ozersheli.widgets.WidgetIntents

/**
 * The app: the dashboard and its screens (docs/design/screens.md). Edge to edge, RTL, predictive back
 * (`enableOnBackInvokedCallback`). Deep links come from widgets, notifications and the assistant ("פתח"); a pack file
 * opened with the app or shared to it goes to the import review in settings (docs/platform/updates.md §8).
 */
class MainActivity : ComponentActivity() {
    private val assistant: AssistantViewModel by viewModels { AssistantViewModel.Factory }
    private var pendingImport by mutableStateOf<Uri?>(null)

    // A file that was opened with the app is not reviewed later, when an editor stayed open instead of its screen.
    private val links = ScreenLinks(onForgotten = { pendingImport = null })

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(HebrewLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = (application as OzerApp).graph
        if (savedInstanceState == null) {
            wakeForDictation(intent)
            routeFor(intent)?.let(links::open)
            pendingImport = importUriFor(intent)
            takeAnswer()
        }
        setContent {
            val appearance by graph.appearance.collectAsStateWithLifecycle()
            val dark = when (appearance.darkMode) {
                DarkMode.SYSTEM -> isSystemInDarkTheme()
                DarkMode.LIGHT -> false
                DarkMode.DARK -> true
            }
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
                onDispose {}
            }
            OzerAppTheme(appearance) {
                OzerNavHost(
                    graph = graph,
                    assistant = assistant.controller,
                    links = links,
                    pendingImport = pendingImport,
                    onImportHandled = { pendingImport = null },
                )
            }
        }
    }

    /**
     * A key of the phone may open a note to dictate into it while the screen is off: the screen turns on, for the phone to
     * be unlocked ([WakeActivity]), and then it listens.
     */
    private fun wakeForDictation(intent: Intent) {
        if (intent.getBooleanExtra(WidgetIntents.EXTRA_DICTATE, false)) WakeActivity.over(this)
    }

    override fun onResume() {
        super.onResume()
        // The default assistant may have changed in the system settings meanwhile.
        (application as OzerApp).graph.backgroundListening.refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        wakeForDictation(intent)
        routeFor(intent)?.let(links::open)
        if (links.arriving) holdDrawing()
        importUriFor(intent)?.let { pendingImport = it }
        if (takeAnswer()) links.open(HomeRoute)
    }

    /**
     * What is drawn first when the app comes back is the screen that was asked for, and not a moment of the one that was
     * left there: until it is composed, some frames at most, nothing is drawn.
     */
    private fun holdDrawing() {
        val content = findViewById<View>(android.R.id.content) ?: return
        var frames = 0
        content.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    val ready = !links.arriving || ++frames > MAX_HELD_FRAMES
                    if (ready) content.viewTreeObserver.removeOnPreDrawListener(this)
                    return ready
                }
            },
        )
    }

    /** The assistant window opened the app with an answer on screen: the dashboard goes on with it. */
    private fun takeAnswer(): Boolean {
        val answer = AnswerHandoff.take() ?: return false
        assistant.controller.show(answer)
        return true
    }

    companion object {
        const val ACTION_OPEN_NOTES = WidgetIntents.ACTION_OPEN_NOTES
        const val ACTION_OPEN_REMINDERS = WidgetIntents.ACTION_OPEN_REMINDERS
        const val ACTION_OPEN_LISTS = WidgetIntents.ACTION_OPEN_LISTS
        const val ACTION_OPEN_SETTINGS = "io.github.efrul.ozersheli.action.OPEN_SETTINGS"
        const val ACTION_OPEN_UPDATES = "io.github.efrul.ozersheli.action.OPEN_UPDATES"

        /** The skills screen (docs/design/screens.md §8), from the skills.open tool of core.assistant (U71). */
        const val ACTION_OPEN_SKILLS = "io.github.efrul.ozersheli.action.OPEN_SKILLS"

        /** History, for an action that opens it (ADR-0019). */
        const val ACTION_OPEN_HISTORY = WidgetIntents.ACTION_OPEN_HISTORY

        /** The automations screen, or with [EXTRA_AUTOMATION_ID] one automation (a run's notification). */
        const val ACTION_OPEN_AUTOMATIONS = WidgetIntents.ACTION_OPEN_AUTOMATIONS
        const val EXTRA_AUTOMATION_ID = "io.github.efrul.ozersheli.extra.AUTOMATION_ID"

        /** For [ACTION_OPEN_AUTOMATIONS]: the token of an automation that waits to be saved, to change it first. */
        const val EXTRA_WAITING = "io.github.efrul.ozersheli.extra.WAITING"

        // The stopwatch screen, on the tab in EXTRA_TAB (0 the stopwatch, 1 the timers), and its timers by name.
        const val ACTION_OPEN_STOPWATCH = WidgetIntents.ACTION_OPEN_STOPWATCH
        const val ACTION_OPEN_TIMERS = WidgetIntents.ACTION_OPEN_TIMERS
        const val EXTRA_TAB = "io.github.efrul.ozersheli.extra.TAB"

        /** The zmanim screen (U23), for an action, a widget or zmanim.open, with a day in [WidgetIntents.EXTRA_DATE]. */
        const val ACTION_OPEN_ZMANIM = WidgetIntents.ACTION_OPEN_ZMANIM

        /** The prayers of the user's synagogues, for minyan.open and the reminder before one. */
        const val ACTION_OPEN_MINYANIM = "io.github.efrul.ozersheli.action.OPEN_MINYANIM"
        const val ACTION_OPEN_CALENDAR = WidgetIntents.ACTION_OPEN_CALENDAR

        /** From the "הקישו להתקנה" notification: install the downloaded version, with the system's confirmation. */
        const val ACTION_INSTALL_UPDATE = "io.github.efrul.ozersheli.action.INSTALL_UPDATE"

        /** A new command of the user's own, from what is in EXTRA_TEXT if anything (action.create of core.assistant). */
        const val ACTION_NEW_ACTION = "io.github.efrul.ozersheli.action.NEW_ACTION"
        const val EXTRA_TEXT = "io.github.efrul.ozersheli.extra.TEXT"

        /** A topic of the settings, by its name in [SettingsTopic]. */
        const val EXTRA_TOPIC = "io.github.efrul.ozersheli.extra.TOPIC"

        /** A third of a second: a screen that takes longer is waited for in sight. */
        private const val MAX_HELD_FRAMES = 20

        private val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        private val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

        /** The screen an intent asks for, or null for the dashboard. */
        fun routeFor(intent: Intent?): Any? = when (intent?.action) {
            ACTION_OPEN_NOTES -> NotesRoute

            // With EXTRA_CREATE a new reminder, on EXTRA_DATE; with EXTRA_REMINDER_ID, that one in its editor.
            ACTION_OPEN_REMINDERS -> RemindersRoute(
                create = intent.getBooleanExtra(WidgetIntents.EXTRA_CREATE, false),
                id = intent.getLongExtra(WidgetIntents.EXTRA_REMINDER_ID, 0L),
                date = WidgetIntents.dateOf(intent)?.toString().orEmpty(),
            )

            // A note from a widget; without an id, a new note.
            WidgetIntents.ACTION_OPEN_NOTE -> {
                val id = intent.getLongExtra(WidgetIntents.EXTRA_NOTE_ID, 0L)
                NoteRoute(id.coerceAtLeast(0L), dictate = intent.getBooleanExtra(WidgetIntents.EXTRA_DICTATE, false))
            }

            // With EXTRA_CREATE, the new-list dialog ("רשימה" in the "+" menu of the assistant window).
            ACTION_OPEN_LISTS -> ListsRoute(create = intent.getBooleanExtra(WidgetIntents.EXTRA_CREATE, false))

            // With EXTRA_TOPIC, the settings of that topic.
            ACTION_OPEN_SETTINGS -> intent.getStringExtra(EXTRA_TOPIC)
                ?.let { topic -> SettingsTopic.entries.firstOrNull { it.name == topic } }?.route ?: SettingsRoute

            ACTION_OPEN_UPDATES -> UpdatesRoute()

            ACTION_OPEN_HISTORY -> HistoryRoute

            ACTION_OPEN_SKILLS -> SkillsRoute

            // With EXTRA_AUTOMATION_ID, that automation (the tap on its notification); with EXTRA_CREATE, a new
            // one, empty or the one that EXTRA_WAITING waits to save.
            ACTION_OPEN_AUTOMATIONS -> {
                val create = intent.getBooleanExtra(WidgetIntents.EXTRA_CREATE, false)
                intent.getStringExtra(EXTRA_AUTOMATION_ID)?.let(::AutomationRoute)
                    ?: if (create) {
                        AutomationEditRoute(
                            idea = intent.getStringExtra(EXTRA_TEXT),
                            waiting = intent.getStringExtra(EXTRA_WAITING),
                        )
                    } else {
                        AutomationsRoute
                    }
            }

            ACTION_INSTALL_UPDATE -> UpdatesRoute(install = true)

            ACTION_OPEN_STOPWATCH -> StopwatchRoute(tab = intent.getIntExtra(EXTRA_TAB, 0))

            ACTION_OPEN_TIMERS -> StopwatchRoute(tab = 1)

            ACTION_OPEN_ZMANIM -> ZmanimRoute(date = WidgetIntents.dateOf(intent)?.toString().orEmpty())

            ACTION_OPEN_MINYANIM -> MinyanimRoute

            // From the month widget (U34): a day it was tapped on, and with EXTRA_CREATE a new event on it. From
            // calendar.open of core.calendar, with the day that was said. From an answer, an event of ours by its id.
            ACTION_OPEN_CALENDAR -> {
                val date = WidgetIntents.dateOf(intent)?.toString().orEmpty()
                val event = intent.getLongExtra(WidgetIntents.EXTRA_EVENT_ID, 0L)
                when {
                    event > 0L -> EventRoute(id = event)
                    intent.getBooleanExtra(WidgetIntents.EXTRA_CREATE, false) -> EventRoute(date = date)
                    else -> CalendarRoute(date)
                }
            }

            // "פקודה חדשה", or "כשאני אומר לילה טוב…" (U57) that was not understood to its end, with what followed it.
            ACTION_NEW_ACTION -> AutomationEditRoute(command = intent.getStringExtra(EXTRA_TEXT).orEmpty().trim())

            Intent.ACTION_VIEW, Intent.ACTION_SEND -> if (importUriFor(intent) != null) PacksRoute else null

            WidgetIntents.ACTION_OPEN_LIST -> {
                val id = intent.getLongExtra(WidgetIntents.EXTRA_LIST_ID, -1)
                val focusAdd = intent.getBooleanExtra(WidgetIntents.EXTRA_FOCUS_ADD, false)
                val dictate = intent.getBooleanExtra(WidgetIntents.EXTRA_DICTATE, false)
                when {
                    id == WidgetIntents.SHOPPING_LIST -> ListRoute(ListRoute.SHOPPING, focusAdd, dictate)
                    id > 0 -> ListRoute(id, focusAdd, dictate)
                    else -> ListsRoute(create = focusAdd)
                }
            }

            else -> null
        }

        /**
         * The file of an "open with" (`ACTION_VIEW`) or "share" (`ACTION_SEND`) intent, or null. Only `content://`:
         * a `file://` path from another app could not be read anyway. What the file is, the import review decides
         * from its bytes.
         */
        fun importUriFor(intent: Intent?): Uri? {
            val uri = when (intent?.action) {
                Intent.ACTION_VIEW -> intent.data
                Intent.ACTION_SEND -> intent.stream() ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                else -> null
            }
            return uri?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
        }

        private fun Intent.stream(): Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }
}
