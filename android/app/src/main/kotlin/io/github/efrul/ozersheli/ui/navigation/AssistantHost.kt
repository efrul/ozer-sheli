package io.github.efrul.ozersheli.ui.navigation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.actions.asked
import io.github.efrul.ozersheli.assist.AccessPrompt
import io.github.efrul.ozersheli.assist.AssistantController
import io.github.efrul.ozersheli.assist.AssistantEvent
import io.github.efrul.ozersheli.assist.AssistantOverlay
import io.github.efrul.ozersheli.assist.AssistantPhase
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.assist.ChipKeys
import io.github.efrul.ozersheli.assist.ResultAction
import io.github.efrul.ozersheli.assist.autoCloseMillis
import io.github.efrul.ozersheli.assist.createMenuItems
import io.github.efrul.ozersheli.assist.openIntent
import io.github.efrul.ozersheli.assist.openIntentFor
import io.github.efrul.ozersheli.assist.runChipAction
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.engine.InputSource
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.SystemSettings
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.ui.settings.SettingsTopic
import io.github.efrul.ozersheli.ui.settings.route
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The assistant on a screen of the app: what it shows, and what its bar and its answers do there. */
internal class AssistantHost(
    val state: AssistantUiState,
    val level: () -> Float,
    val onEvent: (AssistantEvent) -> Unit,
)

/**
 * The assistant inside the app, on the dashboard and over another screen ([AssistantHere]): it asks for the microphone
 * and for the access that an answer needs, opens the screens that its buttons and its "+" menu lead to, closes a short
 * answer once there was time to read it, and closes with "back".
 */
@Composable
internal fun rememberAssistantHost(
    graph: AppGraph,
    assistant: AssistantController,
    nav: NavController,
): AssistantHost {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by assistant.state.collectAsStateWithLifecycle()
    val level by assistant.level.collectAsStateWithLifecycle()
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) assistant.startListening() else assistant.showSpeechError(SpeechError.PERMISSION)
    }
    // A card's access button: once the permission is granted, the request that needed it runs again.
    val activity = LocalActivity.current
    val accessPrompt = remember { AccessPrompt() }
    val access = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        // Location asks for precise and approximate together; either one is enough.
        val granted = answers.values.any { it }
        val next = accessPrompt.onResult(granted) { permission ->
            activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
        }
        when (next) {
            AccessPrompt.Next.RERUN -> assistant.rerun()
            AccessPrompt.Next.SETTINGS -> SystemSettings.openAppDetails(context)
            AccessPrompt.Next.NOTHING -> Unit
        }
    }
    fun hasMic() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    LifecycleResumeEffect(assistant) {
        // Behind another screen or app the card cannot be seen, and the microphone does not open for it.
        assistant.inSight = true
        onPauseOrDispose { assistant.inSight = false }
    }
    LaunchedEffect(state.result) {
        val result = state.result
        if (result?.autoClose == true) {
            delay(autoCloseMillis(context, result))
            assistant.reset()
        }
    }
    BackHandler(enabled = state.phase != AssistantPhase.IDLE || state.createOpen) { assistant.reset() }

    fun open(route: Any?) {
        if (route != null) nav.navigate(route)
        assistant.reset()
    }

    fun onChip(event: AssistantEvent.Chip) {
        val opens = openIntent(context, event.chip)
        when {
            // A screen of the app opens in its place, and an event of the phone's calendar in the calendar app.
            opens?.component != null -> open(MainActivity.routeFor(opens))

            opens != null -> {
                runCatching { context.startActivity(opens) }
                assistant.reset()
            }

            event.chip.key.startsWith(ChipKeys.ACTION) ->
                scope.launch { graph.runChipAction(assistant, context, event.chip) }

            else -> assistant.onChip(event.chip)
        }
    }

    fun onAction(action: ResultAction) {
        if (assistant.onAction(action)) return
        when (action) {
            ResultAction.OPEN -> open(
                MainActivity.routeFor(openIntentFor(context, assistant.state.value.result?.place)),
            )

            ResultAction.EDIT_AUTOMATION ->
                open(AutomationEditRoute(idea = assistant.lastAsked?.text, waiting = assistant.waitingToken))

            ResultAction.SPEECH_SETTINGS -> open(SettingsRoute)

            ResultAction.PLACES -> open(SettingsTopic.DEFAULTS.route)

            ResultAction.GRANT_MIC -> micPermission.launch(Manifest.permission.RECORD_AUDIO)

            ResultAction.NOTIFICATION_ACCESS -> {
                assistant.reset()
                context.startActivity(AndroidNotifications.accessIntent(context))
            }

            ResultAction.USAGE_ACCESS -> {
                assistant.reset()
                context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }

            else -> action.permission?.let { p -> accessPrompt.ask(p) { access.launch(ResultAction.request(it)) } }
        }
    }

    fun handle(event: AssistantEvent) {
        when (event) {
            is AssistantEvent.TextChange -> assistant.onTextChange(event.text)

            AssistantEvent.Submit -> assistant.submitTyped()

            AssistantEvent.FieldClick -> assistant.startTyping()

            AssistantEvent.Plus -> assistant.onPlus()

            AssistantEvent.Mic -> if (assistant.state.value.phase == AssistantPhase.LISTENING || hasMic()) {
                assistant.onMic()
            } else {
                micPermission.launch(Manifest.permission.RECORD_AUDIO)
            }

            is AssistantEvent.Chip -> onChip(event)

            is AssistantEvent.Option -> assistant.onOption(event.option)

            is AssistantEvent.Action -> onAction(event.action)

            AssistantEvent.Reading -> assistant.keepOpen()

            AssistantEvent.Dismiss -> assistant.reset()

            // This is the app: nothing to open.
            AssistantEvent.OpenApp -> Unit
        }
    }
    // One for as long as the screen is there, so that a letter typed in the bar does not redraw all that takes it.
    val onEvent = remember(assistant, nav) { { event: AssistantEvent -> handle(event) } }
    return AssistantHost(state, { level }, onEvent)
}

/**
 * A request made from a screen that is not the dashboard ("מה אפשר לבקש", history): the assistant comes over that
 * screen, and closing it leads back to it.
 */
@Stable
class AssistantTry(private val assistant: AssistantController) {
    internal var on by mutableStateOf(false)
        private set

    /** The request opened a screen of the app, which covers its answer: it is not shown there, nor later. */
    internal var left by mutableStateOf(false)
        private set

    /** Shows the assistant over the screen, with what [request] asks of it. */
    fun start(request: AssistantController.() -> Unit) {
        assistant.reset()
        left = false
        on = true
        assistant.request()
    }

    /** Runs [action] over the screen, as a tap on it does; what a switch did is said here, where it has no tile. */
    suspend fun run(graph: AppGraph, action: Action, open: suspend (AppScreen) -> Unit) {
        val does = action.does
        if (does is ActionDoes.OpenScreen) {
            open(does.screen)
        } else {
            graph.asked(action, InputSource.TYPED, quiet = false)?.let(::start)
        }
    }

    internal fun leave() {
        if (on) left = true
        on = false
    }

    internal fun close() {
        on = false
        left = false
    }
}

/** The assistant over the screen that a request was made from ([AssistantTry]), until it is closed. */
@Composable
internal fun AssistantHere(graph: AppGraph, assistant: AssistantController, nav: NavController, trying: AssistantTry) {
    if (trying.on) {
        val host = rememberAssistantHost(graph, assistant, nav)
        val context = LocalContext.current
        val create = remember { createMenuItems(context) }
        val idle = host.state.phase == AssistantPhase.IDLE && !host.state.createOpen
        LaunchedEffect(idle) { if (idle) trying.close() }
        AssistantOverlay(
            state = host.state,
            level = host.level,
            suggestions = emptyList(),
            onEvent = host.onEvent,
            createItems = create,
            inApp = true,
        )
    } else if (trying.left) {
        val state by assistant.state.collectAsStateWithLifecycle()
        LaunchedEffect(state.phase) {
            if (state.phase == AssistantPhase.THINKING) return@LaunchedEffect
            assistant.reset()
            trying.close()
        }
    }
}
