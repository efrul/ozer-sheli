package io.github.efrul.ozersheli.assist

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Bundle
import android.view.View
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
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.prefs.AssistantSettings
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.ui.OzerAppTheme
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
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
    private val controller = graph.newAssistantController(context, scope)
    private val assistantSettings = graph.settings.assistant.stateIn(scope, SharingStarted.Eagerly, AssistantSettings())
    private var panel = Rect()
    private var root: View? = null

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
                val appearance by graph.settings.appearance.collectAsStateWithLifecycle(AppearanceSettings())
                OzerAppTheme(appearance) {
                    val state by controller.state.collectAsStateWithLifecycle()
                    val level by controller.level.collectAsStateWithLifecycle()
                    val ranked by remember { graph.suggestions.observe() }.collectAsStateWithLifecycle(emptyList())
                    val create = remember { createMenuItems(context) }
                    AssistantOverlay(
                        state = state,
                        level = { level },
                        suggestions = ranked.toChips(),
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
                            delay(autoCloseMillis(context, result))
                            hide()
                        }
                    }
                }
            }
        }.also { root = it }
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        controller.reset()
        val mode = args?.getString(AssistantService.EXTRA_MODE)
        val listen = mode == WidgetIntents.MODE_LISTEN || (mode == null && assistantSettings.value.autoListen)
        if (listen) {
            if (hasMic()) controller.startListening() else controller.showSpeechError(SpeechError.PERMISSION)
        }
    }

    override fun onHide() {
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

    private fun onEvent(event: AssistantEvent) {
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

            is AssistantEvent.Chip -> when {
                event.chip.key == ChipKeys.NEW_LIST -> launch(newListIntent(context))

                event.chip.key.startsWith(ChipKeys.TYPE) || event.chip.key == ChipKeys.OTHER -> {
                    controller.closeCreate()
                    openActivity(WidgetIntents.MODE_TYPE, prefill = event.chip.key.removePrefix(ChipKeys.TYPE))
                }

                else -> controller.onChip(event.chip)
            }

            is AssistantEvent.Option -> controller.onOption(event.option)

            is AssistantEvent.Action -> handleAction(event.action)

            AssistantEvent.Dismiss -> hide()

            AssistantEvent.OpenApp -> launch(openIntentFor(context, controller.state.value.result?.toolId))
        }
    }

    private fun handleAction(action: ResultAction) {
        if (action == ResultAction.TYPE_INSTEAD) {
            openActivity(WidgetIntents.MODE_TYPE)
            return
        }
        if (controller.onAction(action)) return
        when (action) {
            ResultAction.OPEN -> launch(openIntentFor(context, controller.state.value.result?.toolId))
            ResultAction.SPEECH_SETTINGS -> launch(speechSettingsIntent(context))
            ResultAction.GRANT_MIC -> openActivity(WidgetIntents.MODE_LISTEN)
            ResultAction.NOTIFICATION_ACCESS -> launch(AndroidNotifications.accessIntent(context))
            else -> grant(action.permission)
        }
    }

    /** The window cannot ask for a permission: the activity asks, and runs the request once it is granted. */
    private fun grant(permission: String?) {
        val request = controller.lastAsked
        if (permission == null || request == null) return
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
        startAssistantActivity(intent)
        hide()
    }
}
