package io.github.efrul.ozersheli.assist

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.platform.HebrewLocale
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.ui.OzerAppTheme
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The assistant as a translucent activity (docs/platform/assistant.md): `ACTION_ASSIST`, `VOICE_COMMAND`, widgets,
 * the quick-settings tile, and typing from the assistant window (`startAssistantActivity`), which cannot show a
 * keyboard reliably. Shows over the lock screen. Repeated launches within 100 ms are ignored. The suggested actions
 * widget sends only an action's id ([WidgetIntents.MODE_RUN]), which [runSuggestion] looks up in the ranking.
 */
class AssistActivity : ComponentActivity() {
    private val viewModel: AssistantViewModel by viewModels()
    private val controller get() = viewModel.controller
    private var lastHandled = 0L
    private var showCreate by mutableStateOf(false)

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) controller.startListening() else controller.showSpeechError(SpeechError.PERMISSION)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) setShowWhenLocked(true)
        val graph = (application as OzerApp).graph
        setContent {
            val appearance by graph.settings.appearance.collectAsStateWithLifecycle(AppearanceSettings())
            OzerAppTheme(appearance) {
                val state by controller.state.collectAsStateWithLifecycle()
                val level by controller.level.collectAsStateWithLifecycle()
                val ranked by remember { graph.suggestions.observe() }.collectAsStateWithLifecycle(emptyList())
                val create = remember { createSuggestions(this@AssistActivity) }
                val suggestions = if (showCreate) create else ranked.toChips()
                AssistantOverlay(
                    state = state,
                    level = { level },
                    suggestions = suggestions,
                    onEvent = ::onEvent,
                    plusOpen = showCreate,
                )
                LaunchedEffect(state.result) {
                    val result = state.result
                    if (result?.autoClose == true) {
                        delay(autoCloseMillis(this@AssistActivity, result))
                        finish()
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

    override fun onStop() {
        super.onStop()
        // The overlay belongs to the moment: once something else covers it, it is done.
        if (!isChangingConfigurations) finish()
    }

    private fun handle(intent: Intent?) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastHandled < DEBOUNCE_MS) return
        lastHandled = now
        showCreate = false
        when (modeOf(intent)) {
            WidgetIntents.MODE_LISTEN -> listen()

            WidgetIntents.MODE_TYPE -> controller.startTyping(intent?.getStringExtra(EXTRA_PREFILL).orEmpty())

            WidgetIntents.MODE_CREATE -> {
                controller.reset()
                showCreate = true
            }

            // An id that is no longer suggested leaves the window open with today's suggestions.
            WidgetIntents.MODE_RUN -> {
                controller.reset()
                val id = intent?.getStringExtra(WidgetIntents.EXTRA_SUGGESTION_ID)
                val graph = (application as OzerApp).graph
                lifecycleScope.launch { controller.runSuggestion(graph.suggestions, id) }
            }

            else -> {
                controller.reset()
                val graph = (application as OzerApp).graph
                lifecycleScope.launch {
                    if (graph.settings.assistant.first().autoListen && hasMic()) controller.startListening()
                }
            }
        }
    }

    private fun modeOf(intent: Intent?): String? = when (intent?.action) {
        Intent.ACTION_VOICE_COMMAND -> WidgetIntents.MODE_LISTEN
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

            AssistantEvent.Plus -> showCreate = !showCreate

            AssistantEvent.Mic -> if (controller.state.value.phase == AssistantPhase.LISTENING || hasMic()) {
                controller.onMic()
            } else {
                listen()
            }

            is AssistantEvent.Chip -> {
                showCreate = false
                controller.onChip(event.chip)
            }

            is AssistantEvent.Option -> controller.onOption(event.option)

            is AssistantEvent.Action -> if (!controller.onAction(event.action)) hostAction(event.action)

            AssistantEvent.Dismiss -> finish()
        }
    }

    private fun hostAction(action: ResultAction) {
        when (action) {
            ResultAction.OPEN -> {
                startActivity(openIntentFor(this, controller.state.value.result?.toolId))
                finish()
            }

            ResultAction.SPEECH_SETTINGS -> {
                startActivity(speechSettingsIntent(this))
                finish()
            }

            ResultAction.GRANT_MIC -> micPermission.launch(Manifest.permission.RECORD_AUDIO)

            else -> Unit
        }
    }

    companion object {
        private const val DEBOUNCE_MS = 100L

        /** Text to start typing with ("פתק: "). */
        const val EXTRA_PREFILL = "io.github.efrul.ozersheli.extra.PREFILL"
    }
}
