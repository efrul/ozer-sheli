package io.github.efrul.ozersheli.assist

import android.Manifest
import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.ScreenContent
import io.github.efrul.ozersheli.platform.ScreenCover
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.ui.OzerAppTheme
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import android.service.voice.VoiceInteractionSession as PlatformSession

/**
 * The assistant window over other apps (docs/design/screens.md §3): a floating command pill with chips and a result
 * card, drawn in Compose. Only the panel takes touches (`TOUCHABLE_INSETS_REGION`); the rest of the screen stays
 * usable. Typing moves to [AssistActivity] through `startAssistantActivity`, because a keyboard in the session window
 * is not reliable.
 */
class AssistantSession(context: Context) :
    PlatformSession(context),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val graph = (context.applicationContext as OzerApp).graph
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val controller = graph.newAssistantController(context, scope)

    /** Null until it was read: in a process that has just started, the window may be shown before that. */
    private val assistantSettings = graph.settings.assistant.stateIn(scope, SharingStarted.Eagerly, null)

    /** Opened only to get the screen, for [io.github.efrul.ozersheli.platform.ScreenLook]: nothing is shown. */
    private var looking = false

    /** This window over the screen that is asked about. Android gives it the screen; with root it also steps aside. */
    private val cover = object : ScreenCover {
        override val given = true

        override suspend fun <T> aside(look: suspend () -> T): T = withContext(Dispatchers.Main) {
            // The window alone: hiding the session would end the conversation.
            window.hide()
            try {
                delay(AWAY_MS)
                look()
            } finally {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) window.show()
            }
        }
    }
    private var panel = Rect()
    private var root: View? = null

    /** The conversation goes on in [AssistActivity], which opens as this window closes. */
    private var goesOn = false

    /** Chips from the screen the window was opened over: read it aloud, and call a number on it (0.3, experimental). */
    private val screenChips = MutableStateFlow<List<ChipItem>>(emptyList())

    /**
     * Opened over the lock screen: the suggested actions, which name people and reminders, are not shown, unless the user
     * lets private requests run there too.
     */
    private val locked = MutableStateFlow(false)

    override fun onCreate() {
        super.onCreate()
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    override fun onCreateContentView(): View {
        val owner = this
        window.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(owner)
            decor.setViewTreeViewModelStoreOwner(owner)
            decor.setViewTreeSavedStateRegistryOwner(owner)
        }
        return ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(owner))
            setContent {
                val appearance by graph.appearance.collectAsStateWithLifecycle()
                OzerAppTheme(appearance) {
                    val state by controller.state.collectAsStateWithLifecycle()
                    val level by controller.level.collectAsStateWithLifecycle()
                    val ranked by remember { graph.suggestions.observe() }.collectAsStateWithLifecycle(emptyList())
                    val fromScreen by screenChips.collectAsStateWithLifecycle()
                    val isLocked by locked.collectAsStateWithLifecycle()
                    val create = remember { createMenuItems(context) }
                    AssistantOverlay(
                        state = state,
                        level = { level },
                        suggestions = if (isLocked) emptyList() else fromScreen + ranked.toChips(),
                        onEvent = ::onEvent,
                        scrim = false,
                        createItems = create,
                        onPanelBounds = { bounds ->
                            val rect = Rect(
                                bounds.left.roundToInt(),
                                bounds.top.roundToInt(),
                                bounds.right.roundToInt(),
                                bounds.bottom.roundToInt(),
                            )
                            if (rect != panel) {
                                panel = rect
                                root?.requestLayout()
                            }
                        },
                    )
                    LaunchedEffect(state.result) {
                        val result = state.result
                        if (result?.autoClose == true) {
                            awaitRead(context, result)
                            hide()
                        }
                    }
                }
            }
        }.also { root = it }
    }

    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        super.onPrepareShow(args, showFlags)
        looking = args?.getString(AssistantService.EXTRA_MODE) == AssistantService.MODE_LOOK
        setUiEnabled(!looking)
    }

    /** Until the screen came, its text and its picture, or did not. */
    private fun getScreen() {
        scope.launch {
            withTimeoutOrNull(LOOK_MS) {
                while (graph.screen.text == null || graph.screen.screenshot == null) delay(LOOK_POLL_MS)
            }
            if (looking) hide()
        }
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        graph.screen.open()
        if (looking) {
            getScreen()
            return
        }
        graph.screenLook.cover = cover
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        // Nothing private shows before the user's switch is read.
        locked.value = graph.lockedPhone.isLocked()
        scope.launch { locked.value = graph.lockedPhone.isClosed() }
        controller.reset()
        if (!context.getSystemService(PowerManager::class.java).isInteractive) {
            // This window does not turn the screen on, and the activity does.
            openActivity(args?.getString(AssistantService.EXTRA_MODE) ?: WidgetIntents.MODE_OPEN)
            return
        }
        when (args?.getString(AssistantService.EXTRA_MODE)) {
            WidgetIntents.MODE_LISTEN -> listen()

            // As it was set, and never by the default: the microphone does not open for someone who turned this off.
            null -> scope.launch {
                val automatic = assistantSettings.filterNotNull().first().autoListen
                if (automatic && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) listen()
            }
        }
    }

    private fun listen() {
        if (hasMic()) controller.startListening() else controller.showSpeechError(SpeechError.PERMISSION)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onHandleAssist(state: AssistState) {
        onScreen(state.assistStructure)
    }

    /** The screen under the window as a picture, when "use screenshot" is on: `screen.capture` saves it (U65). */
    override fun onHandleScreenshot(screenshot: Bitmap?) {
        graph.screen.update(screenshot)
    }

    @Deprecated("Android 10 and later call onHandleAssist(AssistState)")
    override fun onHandleAssist(data: Bundle?, structure: AssistStructure?, content: AssistContent?) {
        onScreen(structure)
    }

    /**
     * The screen under the window, when "use text from screen" is on (docs/platform/assistant.md §4.5). Its text stays
     * in memory for `screen.read` until the window closes, and becomes chips (U33, screens.md §3): save it as a note, a
     * reminder about it, go to an address on it, call a number on it, read it aloud.
     */
    private fun onScreen(structure: AssistStructure?) {
        val text = structure?.let(ScreenContent::textOf)?.takeIf { it.isNotBlank() }
        // In a split screen each app gives its own, and one that hides itself gives nothing.
        if (text == null && graph.screen.text != null) return
        graph.screen.update(text)
        if (looking) return
        screenChips.value = if (text == null) emptyList() else screenChipsFor(text)
    }

    private fun screenChipsFor(text: String): List<ChipItem> {
        val note = ChipItem(
            context.getString(R.string.screen_note_chip),
            OzerIcons.Note,
            ChipKeys.say(context.getString(R.string.screen_note_request)),
        )
        // "מתי להזכיר?" comes next, with ready answers.
        val remind = ChipItem(
            context.getString(R.string.screen_remind_chip),
            OzerIcons.Reminder,
            ChipKeys.say(context.getString(R.string.screen_remind_request)),
        )
        val go = ScreenContent.addresses(text, limit = 1).map { address ->
            ChipItem(
                context.getString(R.string.screen_navigate_chip, address),
                OzerIcons.Navigation,
                ChipKeys.say(context.getString(R.string.screen_navigate_request, address)),
            )
        }
        val read = context.getString(R.string.screen_read_chip)
        val calls = ScreenContent.phoneNumbers(text).map { number ->
            val label = context.getString(R.string.screen_call_chip, ScreenContent.display(number))
            ChipItem(label, OzerIcons.Call, ChipKeys.say(context.getString(R.string.screen_call_request, number)))
        }
        return listOf(note, remind) + go + calls + ChipItem(read, OzerIcons.Voice, ChipKeys.say(read))
    }

    override fun onHide() {
        if (looking) {
            looking = false
            super.onHide()
            return
        }
        if (graph.screenLook.cover === cover) graph.screenLook.cover = null
        // What goes on in the activity, typed or with a permission, goes on about the same screen.
        if (goesOn) graph.screen.handOver() else graph.screen.close()
        goesOn = false
        screenChips.value = emptyList()
        controller.reset()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        super.onHide()
    }

    override fun onDestroy() {
        controller.release()
        scope.cancel()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        super.onDestroy()
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val height = root?.height ?: return
        outInsets.contentInsets.top = height
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(panel)
    }

    private fun hasMic() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    internal fun onEvent(event: AssistantEvent) {
        when (event) {
            is AssistantEvent.TextChange -> controller.onTextChange(event.text)

            AssistantEvent.Submit -> controller.submitTyped()

            AssistantEvent.FieldClick -> openActivity(WidgetIntents.MODE_TYPE)

            AssistantEvent.Plus -> controller.onPlus()

            AssistantEvent.Mic -> when {
                controller.state.value.phase == AssistantPhase.LISTENING -> controller.onMic()
                hasMic() -> controller.onMic()
                else -> openActivity(WidgetIntents.MODE_LISTEN)
            }

            is AssistantEvent.Chip -> onChip(event.chip)

            is AssistantEvent.Option -> controller.onOption(event.option)

            is AssistantEvent.Action -> handleAction(event.action)

            AssistantEvent.Reading -> controller.keepOpen()

            AssistantEvent.Dismiss -> hide()

            AssistantEvent.OpenApp -> launch(controller.openAppIntent(context))
        }
    }

    private fun onChip(chip: ChipItem) {
        val opens = openIntent(context, chip)
        when {
            opens != null -> launch(opens)

            chip.key.startsWith(ChipKeys.TYPE) || chip.key == ChipKeys.OTHER ->
                openActivity(WidgetIntents.MODE_TYPE, prefill = chip.key.removePrefix(ChipKeys.TYPE))

            chip.key.startsWith(ChipKeys.ACTION) ->
                scope.launch { graph.runChipAction(controller, context, chip, opened = ::hide) }

            else -> controller.onChip(chip)
        }
    }

    private fun handleAction(action: ResultAction) {
        if (action == ResultAction.TYPE_INSTEAD) {
            openActivity(WidgetIntents.MODE_TYPE)
            return
        }
        if (controller.onAction(action)) return
        when (action) {
            ResultAction.OPEN -> launch(openIntentFor(context, controller.state.value.result?.place))

            ResultAction.EDIT_AUTOMATION ->
                launch(editAutomationIntent(context, controller.waitingToken, controller.lastAsked?.text))

            ResultAction.SPEECH_SETTINGS -> launch(speechSettingsIntent(context))

            ResultAction.PLACES -> launch(placesIntent(context))

            ResultAction.GRANT_MIC -> openActivity(WidgetIntents.MODE_LISTEN)

            ResultAction.NOTIFICATION_ACCESS -> launch(AndroidNotifications.accessIntent(context))

            ResultAction.USAGE_ACCESS -> launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))

            ResultAction.UNLOCK -> handOver(permission = null)

            else -> action.permission?.let(::handOver)
        }
    }

    /**
     * The window can neither ask for a [permission] nor, with null, to unlock the phone: the activity does, and then
     * runs the request.
     */
    private fun handOver(permission: String?) {
        val request = controller.lastAsked ?: return
        AccessHandoff.put(permission, request)
        openActivity(AssistActivity.MODE_GRANT)
    }

    private fun launch(intent: Intent) {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        hide()
    }

    /** Continues in [AssistActivity] (keyboard, microphone and other permissions). */
    private fun openActivity(mode: String, prefill: String? = null) {
        val intent = Intent(context, AssistActivity::class.java)
            .setAction(WidgetIntents.ACTION_OPEN_ASSISTANT)
            .putExtra(WidgetIntents.EXTRA_MODE, mode)
            .apply { if (!prefill.isNullOrEmpty()) putExtra(AssistActivity.EXTRA_PREFILL, prefill) }
        goesOn = true
        startAssistantActivity(intent)
        hide()
    }

    private companion object {
        /** A window that is taken down is still drawn for a moment. */
        const val AWAY_MS = 350L

        const val LOOK_MS = 3_000L
        const val LOOK_POLL_MS = 50L
    }
}
