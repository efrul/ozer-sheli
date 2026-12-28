package io.github.efrul.ozersheli.assist

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.actions.runWidgetAction
import io.github.efrul.ozersheli.actions.widgetAction
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.HebrewLocale
import io.github.efrul.ozersheli.platform.ScreenCover
import io.github.efrul.ozersheli.platform.ScreenRoot
import io.github.efrul.ozersheli.platform.SystemSettings
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.ui.OzerAppTheme
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The assistant as a translucent activity (docs/platform/assistant.md): `ACTION_ASSIST`, the button of headsets
 * ([HEADSET_ACTIONS]), widgets, the quick-settings tile, and typing from the assistant window
 * (`startAssistantActivity`), which cannot show a keyboard reliably. Shows over the lock screen, where private requests
 * ask to unlock the phone ([ResultAction.UNLOCK]), and turns the screen on when it is off. Repeated launches within 100 ms
 * are ignored. The suggested actions widget sends only an action's id ([WidgetIntents.MODE_RUN]), which [runSuggestion]
 * looks up in the ranking.
 */
class AssistActivity : ComponentActivity() {
    private val viewModel: AssistantViewModel by viewModels { AssistantViewModel.FACTORY }
    private val controller get() = viewModel.controller
    private val graph get() = (application as OzerApp).graph
    private var lastHandled = 0L

    /**
     * Until then ([SystemClock.elapsedRealtime]) a stop is the screen still turning on, and nothing that covers the
     * window: an activity opened while the screen is off is started, stopped with the sleeping screen a moment later, and
     * started again once the screen is on.
     */
    private var wakingUntil = 0L

    /** What the system's unlock screen was asked for, while it is up over this window or in its place. */
    private var unlocking: Any? = null

    /**
     * Over the lock screen the suggested actions, which name people and reminders, are not shown, unless the user lets
     * private requests run there too.
     */
    private var locked by mutableStateOf(false)

    /**
     * Whether what was asked for may be a screen of the app, which opens in place of this window: until that is known
     * nothing is drawn here, and the assistant is not seen on the way to it. Widgets and icons open a screen themselves;
     * this is for an icon that was put on the home screen before they did, and for an action that has changed since.
     */
    private var opening by mutableStateOf(false)

    /** The tool a widget asked to listen for while the microphone permission was asked ([MODE_ACTION]). */
    private var listenFor: String? = null

    /**
     * This window over the screen that is asked about: Android gives an activity nothing of it. The whole task goes to
     * the back, so that the app under it is on top, and comes back with the answer.
     */
    private val cover = object : ScreenCover {
        override val given = false

        override suspend fun <T> aside(look: suspend () -> T): T = withContext(Dispatchers.Main) {
            away = true
            moveTaskToBack(true)
            withTimeoutOrNull(AWAY_MS) { while (isStarted()) delay(AWAY_POLL_MS) }
            delay(SETTLE_MS)
            try {
                look()
            } finally {
                withContext(NonCancellable) { comeBack() }
            }
        }
    }

    /** The window is off the screen for a moment, for [cover]: a stop does not close it. */
    private var away = false

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val tool = listenFor.also { listenFor = null }
        if (granted) controller.startListening(tool) else controller.showSpeechError(SpeechError.PERMISSION)
    }

    private val accessPrompt = AccessPrompt()

    /** A request the assistant window handed over to run once its permission is granted ([MODE_GRANT]). */
    private var handedOver: Request? = null

    private val access = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        // Location asks for precise and approximate together; either one is enough.
        val granted = answers.values.any { it }
        val request = handedOver
        handedOver = null
        when (accessPrompt.onResult(granted) { shouldShowRequestPermissionRationale(it) }) {
            AccessPrompt.Next.RERUN -> controller.rerun(request ?: controller.lastAsked)

            AccessPrompt.Next.SETTINGS -> {
                SystemSettings.openAppDetails(this)
                finish()
            }

            // Refused in the dialog: a card shown here stays, with its button; a request the window handed over is done.
            AccessPrompt.Next.NOTHING -> if (request != null) finish()
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(HebrewLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        setContent {
            val appearance by graph.appearance.collectAsStateWithLifecycle()
            if (!opening) {
                OzerAppTheme(appearance) {
                    val state by controller.state.collectAsStateWithLifecycle()
                    val level by controller.level.collectAsStateWithLifecycle()
                    val ranked by remember { graph.suggestions.observe() }.collectAsStateWithLifecycle(emptyList())
                    val create = remember { createMenuItems(this@AssistActivity) }
                    // Whoever asks from a headset touches nothing: the screen stays on until they were heard and answered.
                    val talking = state.speaking || state.phase == AssistantPhase.LISTENING ||
                        state.phase == AssistantPhase.THINKING
                    SideEffect { window.decorView.keepScreenOn = talking }
                    AssistantOverlay(
                        state = state,
                        level = { level },
                        suggestions = if (locked) emptyList() else ranked.toChips(),
                        onEvent = ::onEvent,
                        createItems = create,
                    )
                    LaunchedEffect(state.result) {
                        val result = state.result
                        if (result?.autoClose == true) {
                            awaitRead(this@AssistActivity, result)
                            finish()
                        }
                    }
                }
            }
        }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun isStarted() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /**
     * Back over the app. Android lets the default assistant open its window from the back, and any app for some seconds
     * after its own was opened; past that root does ([ScreenRoot.back]). A window that does not come back is closed.
     */
    private suspend fun comeBack() {
        if (isFinishing) return
        val back = Intent(this, AssistActivity::class.java)
            .setAction(WidgetIntents.ACTION_OPEN_ASSISTANT)
            .putExtra(WidgetIntents.EXTRA_MODE, MODE_BACK)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        startActivity(back)
        withTimeoutOrNull(BACK_MS) { while (!isStarted()) delay(AWAY_POLL_MS) }
        if (!isStarted() && graph.settings.assistant.first().rootActions && graph.root.available()) {
            graph.root.run(ScreenRoot.back(packageName))
            withTimeoutOrNull(BACK_MS) { while (!isStarted()) delay(AWAY_POLL_MS) }
        }
        away = false
        finishIfStopped()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (graph.screenLook.cover === cover) graph.screenLook.cover = null
        if (isFinishing) graph.screen.clearHandedOver()
    }

    override fun onStart() {
        super.onStart()
        graph.screenLook.cover = cover
        // Nothing private shows before the user's switch is read.
        locked = graph.lockedPhone.isLocked()
        lifecycleScope.launch { locked = graph.lockedPhone.isClosed() }
    }

    override fun onRestart() {
        super.onRestart()
        // The screen is on: from here on a stop means that something covers the window.
        wakingUntil = 0L
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations || unlocking != null || away) return
        val waking = wakingUntil - SystemClock.elapsedRealtime()
        if (waking > 0) {
            // The use review, U6: closed here, a headset's press opened the window for a tenth of a second.
            lifecycleScope.launch {
                delay(waking)
                finishIfStopped()
            }
        } else {
            // The overlay belongs to the moment: once something else covers it, it is done.
            finish()
        }
    }

    private fun finishIfStopped() {
        if (!isStarted()) finish()
    }

    /**
     * Turns the screen on when it is off, over the lock screen too, and lets it take its time: whoever opens the
     * assistant then wants to talk to it. The manifest asks for that as well: Android 9 looks there as it opens the
     * window, and on a phone locked with a code what is said here comes too late.
     */
    private fun wakeScreen() {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        // On its way on, what was opened meanwhile may still be stopped.
        val on = display == null || display.state == Display.STATE_ON
        if (on && getSystemService(PowerManager::class.java).isInteractive) return
        wakingUntil = SystemClock.elapsedRealtime() + WAKE_MS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
    }

    private fun handle(intent: Intent?) {
        // It only came back from the look at the screen under it, and goes on where it was.
        if (intent?.getStringExtra(WidgetIntents.EXTRA_MODE) == MODE_BACK) {
            // Nothing to come back to: the process ended meanwhile.
            if (!away) finish()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastHandled < DEBOUNCE_MS) return
        lastHandled = now
        unlocking = null
        // From a headset, or from a key of the phone that another app opens the assistant by.
        wakeScreen()
        when (modeOf(intent)) {
            WidgetIntents.MODE_LISTEN -> listen()

            WidgetIntents.MODE_TYPE -> controller.startTyping(intent?.getStringExtra(EXTRA_PREFILL).orEmpty())

            WidgetIntents.MODE_CREATE -> controller.openCreate()

            // What the assistant window handed over stays in the process (AccessHandoff); without it, this opens idle.
            MODE_GRANT -> {
                controller.reset()
                val pending = AccessHandoff.take() ?: return
                if (pending.permission == null) {
                    unlock(pending.request, handedOver = true)
                } else {
                    handedOver = pending.request
                    accessPrompt.ask(pending.permission) { access.launch(ResultAction.request(it)) }
                }
            }

            // An id that is no longer suggested leaves the window open with today's suggestions.
            WidgetIntents.MODE_RUN -> {
                controller.reset()
                val id = intent?.getStringExtra(WidgetIntents.EXTRA_SUGGESTION_ID)
                opening = true
                lifecycleScope.launch {
                    opening = id?.let { graph.suggestions.find(it) }?.action?.does is ActionDoes.OpenScreen
                    graph.runSuggestion(controller, this@AssistActivity, id, opened = ::finish)
                }
            }

            // "הפעולות שלי": an action that is gone leaves the window open, as above.
            WidgetIntents.MODE_ACTION -> {
                controller.reset()
                val id = intent?.getStringExtra(WidgetIntents.EXTRA_ACTION_ID)
                opening = true
                lifecycleScope.launch {
                    val does = graph.widgetAction(id)?.does
                    opening = does is ActionDoes.OpenScreen
                    // One that listens asks for the microphone first, and then listens for its tool.
                    val tool = (does as? ActionDoes.Listen)?.toolId
                    if (tool != null && !hasMic()) {
                        listenFor = tool
                        micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        graph.runWidgetAction(controller, this@AssistActivity, id, opened = ::finish)
                    }
                }
            }

            else -> {
                controller.reset()
                lifecycleScope.launch {
                    if (graph.settings.assistant.first().autoListen && hasMic()) controller.startListening()
                }
            }
        }
    }

    private fun modeOf(intent: Intent?): String? = when (intent?.action) {
        in HEADSET_ACTIONS -> WidgetIntents.MODE_LISTEN
        WidgetIntents.ACTION_OPEN_ASSISTANT -> intent.getStringExtra(WidgetIntents.EXTRA_MODE)
        else -> intent?.getStringExtra(WidgetIntents.EXTRA_MODE)
    }

    private fun hasMic() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun listen() {
        if (hasMic()) controller.startListening() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun onEvent(event: AssistantEvent) {
        when (event) {
            is AssistantEvent.TextChange -> controller.onTextChange(event.text)

            AssistantEvent.Submit -> controller.submitTyped()

            AssistantEvent.FieldClick -> controller.startTyping()

            AssistantEvent.Plus -> controller.onPlus()

            AssistantEvent.Mic -> if (controller.state.value.phase == AssistantPhase.LISTENING || hasMic()) {
                controller.onMic()
            } else {
                listen()
            }

            is AssistantEvent.Chip -> onChip(event.chip)

            is AssistantEvent.Option -> controller.onOption(event.option)

            is AssistantEvent.Action -> if (!controller.onAction(event.action)) hostAction(event.action)

            AssistantEvent.Reading -> controller.keepOpen()

            AssistantEvent.Dismiss -> finish()

            AssistantEvent.OpenApp -> {
                startActivity(controller.openAppIntent(this))
                finish()
            }
        }
    }

    private fun onChip(chip: ChipItem) {
        val opens = openIntent(this, chip)
        when {
            opens != null -> {
                startActivity(opens)
                finish()
            }

            chip.key.startsWith(ChipKeys.ACTION) -> lifecycleScope.launch {
                graph.runChipAction(controller, this@AssistActivity, chip, opened = ::finish)
            }

            else -> controller.onChip(chip)
        }
    }

    /**
     * Asks Android to unlock the phone, and then runs [request]. When it stays locked, the card that asked stays too;
     * with nothing to go back to ([handedOver] by the assistant window) the activity closes.
     */
    private fun unlock(request: Request?, handedOver: Boolean = false) {
        // A second tap on the button, before the unlock screen is there.
        if (unlocking != null) return
        val asked = Any()
        unlocking = asked
        fun answered(patience: Long) {
            lifecycleScope.launch {
                withTimeoutOrNull(patience) { while (graph.lockedPhone.isClosed()) delay(UNLOCK_POLL_MS) }
                // The window was opened again meanwhile, for something else.
                if (unlocking !== asked) return@launch
                unlocking = null
                locked = graph.lockedPhone.isClosed()
                when {
                    !locked -> controller.rerun(request)
                    handedOver -> finish()
                    else -> finishIfStopped()
                }
            }
        }
        val callback = object : KeyguardManager.KeyguardDismissCallback() {
            // Android may say so a moment before it counts the phone as unlocked.
            override fun onDismissSucceeded() = answered(UNLOCK_MS)

            override fun onDismissCancelled() = answered(0L)

            // Also when there is nothing left to dismiss: a finger on the sensor unlocked the phone meanwhile.
            override fun onDismissError() = answered(0L)
        }
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, callback)
    }

    private fun hostAction(action: ResultAction) {
        when (action) {
            ResultAction.OPEN -> {
                startActivity(openIntentFor(this, controller.state.value.result?.place))
                finish()
            }

            ResultAction.EDIT_AUTOMATION -> {
                startActivity(editAutomationIntent(this, controller.waitingToken, controller.lastAsked?.text))
                finish()
            }

            ResultAction.SPEECH_SETTINGS -> {
                startActivity(speechSettingsIntent(this))
                finish()
            }

            ResultAction.PLACES -> {
                startActivity(placesIntent(this))
                finish()
            }

            ResultAction.GRANT_MIC -> micPermission.launch(Manifest.permission.RECORD_AUDIO)

            ResultAction.NOTIFICATION_ACCESS -> {
                startActivity(AndroidNotifications.accessIntent(this))
                finish()
            }

            ResultAction.USAGE_ACCESS -> {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                finish()
            }

            ResultAction.UNLOCK -> unlock(controller.lastAsked)

            else -> action.permission?.let { p -> accessPrompt.ask(p) { access.launch(ResultAction.request(it)) } }
        }
    }

    companion object {
        private const val DEBOUNCE_MS = 100L

        /** Longer than a phone in deep sleep takes to turn its screen on. */
        private const val WAKE_MS = 3_000L

        private const val UNLOCK_MS = 1_000L
        private const val UNLOCK_POLL_MS = 50L

        /**
         * What a press on a headset's button sends: Bluetooth ones the first, and wired ones the others, with the phone
         * unlocked and its screen on, and otherwise (`MediaSessionService` in Android).
         */
        val HEADSET_ACTIONS = setOf(
            Intent.ACTION_VOICE_COMMAND,
            RecognizerIntent.ACTION_WEB_SEARCH,
            RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE,
        )

        /** Text to start typing with ("פתק: "). */
        const val EXTRA_PREFILL = "io.github.efrul.ozersheli.extra.PREFILL"

        /** Ask for what the assistant window handed over ([AccessHandoff]), then run its request. */
        const val MODE_GRANT = "grant"

        /** Back on the screen after it stepped aside for a look at what is under it. */
        const val MODE_BACK = "back"

        private const val AWAY_MS = 1_000L
        private const val AWAY_POLL_MS = 20L

        /** The app that was under the window draws itself on top again. */
        private const val SETTLE_MS = 400L
        private const val BACK_MS = 1_000L
    }
}
