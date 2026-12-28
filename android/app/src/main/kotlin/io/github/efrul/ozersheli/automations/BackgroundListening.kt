package io.github.efrul.ozersheli.automations

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.builtins.PhoneEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Runs [ListeningService] while it is needed (docs/platform/automation.md §2), and stops it otherwise. It is needed
 * while an automation that is on waits for an event only a running process hears ([IN_PROCESS]), [enabled] says so
 * ("להאזין לטלפון גם כשהאפליקציה סגורה", and automations are not paused), and the app is not the default assistant,
 * whose service Android keeps bound anyway. Android says nothing when the assistant role moves, so [refresh] checks it
 * again: when the app comes to the front, and when the assistant service starts or stops.
 */
class BackgroundListening(
    private val context: Context,
    private val watching: Flow<Set<String>>,
    private val enabled: Flow<Boolean>,
    private val isAssistant: () -> Boolean,
) {
    private val checks = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        .apply { tryEmit(Unit) }

    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(watching.distinctUntilChanged(), enabled.distinctUntilChanged(), checks) { watches, on, _ ->
                wanted(watches, on, isAssistant())
            }.collect(::apply)
        }
    }

    /** Checks the assistant role again, and starts or stops the service by it. */
    fun refresh() {
        checks.tryEmit(Unit)
    }

    private fun apply(watches: Set<String>) {
        ListeningService.wanted = watches
        if (watches.isEmpty()) {
            // Stopping a service that was started for the foreground before it got there makes Android crash the app
            // ("did not then call Service.startForeground()"). One on its way stops itself when it arrives.
            if (ListeningService.inForeground) context.stopService(Intent(context, ListeningService::class.java))
            return
        }
        start(context, ListeningService.intent(context, watches))
    }

    companion object {
        /**
         * What only a running process hears. Bluetooth, calls and NFC tags come to the manifest, also while it is
         * not, and for a notification the system binds the listener itself.
         */
        val IN_PROCESS: Set<String> = setOf(
            DeviceEvents.BATTERY_LOW,
            DeviceEvents.BATTERY_HIGH,
            DeviceEvents.POWER,
            DeviceEvents.HEADPHONES,
            DeviceEvents.WIFI,
            DeviceEvents.INTERNET,
            PhoneEvents.SCREEN,
            PhoneEvents.MODE,
            PhoneEvents.MUSIC,
            PhoneEvents.INSTALLS,
            PhoneEvents.APP,
        )

        /**
         * Starts the service with [intent]. From the front with a plain start, which is allowed there and has no
         * deadline: the service goes to the foreground when it gets the main thread. A start for the foreground must
         * get there within 10 seconds or Android crashes the app ("did not then call Service.startForeground()"), and
         * the first frame after an update can hold the main thread that long on a slow phone.
         */
        fun start(context: Context, intent: Intent) {
            try {
                context.startService(intent)
            } catch (_: IllegalStateException) {
                // In the background (Android 8 and later) only a start for the foreground is allowed.
                try {
                    ContextCompat.startForegroundService(context, intent)
                } catch (_: IllegalStateException) {
                    // Android 12 and later do not let an app in the background start one. It starts when the app is
                    // opened, after a reboot or an update, or when an automation's alarm comes.
                }
            }
        }

        /** The watches the service should listen for, or none when it should not run. */
        fun wanted(watches: Set<String>, enabled: Boolean, assistant: Boolean): Set<String> =
            if (enabled && !assistant) watches intersect IN_PROCESS else emptySet()
    }
}
