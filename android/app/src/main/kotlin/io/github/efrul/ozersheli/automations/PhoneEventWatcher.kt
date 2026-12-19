package io.github.efrul.ozersheli.automations

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.builtins.Read
import io.github.efrul.ozersheli.platform.AndroidDeviceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** An event on the phone, made when it is handed on: the Wi-Fi network's name is read then. Null when there is none. */
private typealias PendingEvent = suspend () -> Map<String, Any?>?

/**
 * Listens on the phone for the events that saved automations wait for (docs/platform/automation.md §3), and hands each
 * one to [dispatch] ([AutomationEvents.dispatch]), one after the other. It listens only for what an automation that is
 * on waits for ([watching], their `watch`):
 *
 * - the battery falling (`battery_low`) and filling up while it charges (`power`, `full`): the battery broadcast;
 * - the charger connected and disconnected (`power`): the power broadcasts;
 * - headphones (`headphones`): the audio outputs, wired, USB or Bluetooth, but not a Bluetooth car or speaker
 *   ([AndroidDeviceState.headphonesConnected]);
 * - Wi-Fi (`wifi`): a network callback, and the network's name from the Wi-Fi service, which Android tells only with
 *   location;
 * - Bluetooth (`bluetooth`): [BluetoothEventReceiver] in the manifest, which this turns on and off. Android delivers it
 *   also while the app is not running.
 *
 * The others are registered here and live as long as the process: with the assistant's role the system keeps it, and
 * otherwise an event while it is not running is missed. An event is a change, so what the phone is like when listening
 * starts is not one: headphones that were connected before it are not "connected" now. The battery falling is seen
 * from the level before it, so the first reading is not a fall.
 */
class PhoneEventWatcher(
    private val context: Context,
    private val watching: Flow<Set<String>>,
    private val deviceState: AndroidDeviceState,
    private val dispatch: suspend (Map<String, Any?>) -> Unit,
) {
    private val events = Channel<PendingEvent>(Channel.UNLIMITED)
    private val main = Handler(Looper.getMainLooper())
    private var watched: Set<String> = emptySet()

    /** Starts listening, in [scope], for as long as it lives. */
    fun start(scope: CoroutineScope): Job = scope.launch {
        launch {
            for (event in events) {
                try {
                    event()?.let { dispatch(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A database that failed now does not stop the events after it.
                }
            }
        }
        launch(Dispatchers.Main) { watching.distinctUntilChanged().collect(::listen) }
    }

    /** Listens for exactly [watches], the `watch` of every automation that waits for an event. */
    @MainThread
    fun listen(watches: Set<String>) {
        watched = watches
        battery.listen(DeviceEvents.BATTERY_LOW in watches || DeviceEvents.POWER in watches)
        power.listen(DeviceEvents.POWER in watches)
        headphones.listen(DeviceEvents.HEADPHONES in watches)
        wifi.listen(DeviceEvents.WIFI in watches)
        BluetoothEventReceiver.enable(context, DeviceEvents.BLUETOOTH in watches)
    }

    private fun emit(event: Map<String, Any?>) {
        events.trySend { event }
    }

    /** The battery level and whether it is full while on power, from the battery broadcast. */
    private val battery = object : BroadcastReceiver() {
        private var registered = false
        private var level: Int? = null
        private var full: Boolean? = null

        fun listen(on: Boolean) {
            if (on == registered) return
            registered = on
            if (on) {
                // The broadcast is sticky: what it says now is where the changes start from, not a change.
                val now = ContextCompat.registerReceiver(
                    context,
                    this,
                    IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                level = now?.let(::percent)
                full = now?.let(::isFull)
            } else {
                context.unregisterReceiver(this)
                level = null
                full = null
            }
        }

        override fun onReceive(context: Context, intent: Intent) {
            if (!registered || intent.action != Intent.ACTION_BATTERY_CHANGED) return
            val now = percent(intent)
            val previous = level
            if (now != null) {
                level = now
                if (DeviceEvents.BATTERY_LOW in watched && previous != null && now < previous) {
                    emit(mapOf("watch" to DeviceEvents.BATTERY_LOW, "level" to now, "previous" to previous))
                }
            }
            val wasFull = full
            full = isFull(intent)
            if (DeviceEvents.POWER in watched && wasFull == false && full == true) {
                emit(mapOf("watch" to DeviceEvents.POWER, "state" to DeviceEvents.FULL))
            }
        }

        private fun percent(intent: Intent): Int? {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            return if (level >= 0 && scale > 0) level * 100 / scale else null
        }

        private fun isFull(intent: Intent): Boolean =
            intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_FULL &&
                intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }

    /** The charger connected and disconnected. */
    private val power = object : BroadcastReceiver() {
        private var registered = false

        fun listen(on: Boolean) {
            if (on == registered) return
            registered = on
            if (on) {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_POWER_CONNECTED)
                    addAction(Intent.ACTION_POWER_DISCONNECTED)
                }
                ContextCompat.registerReceiver(context, this, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            } else {
                context.unregisterReceiver(this)
            }
        }

        override fun onReceive(context: Context, intent: Intent) {
            if (!registered) return
            val state = when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> DeviceEvents.CONNECTED
                Intent.ACTION_POWER_DISCONNECTED -> DeviceEvents.DISCONNECTED
                else -> return
            }
            emit(mapOf("watch" to DeviceEvents.POWER, "state" to state))
        }
    }

    /** Headphones among the audio outputs: an event when there were none and now are, or the other way. */
    private val headphones = object : AudioDeviceCallback() {
        private val audio: AudioManager? get() = context.getSystemService(AudioManager::class.java)
        private var registered = false
        private var connected = false

        fun listen(on: Boolean) {
            if (on == registered) return
            val audio = audio ?: return
            registered = on
            if (on) {
                connected = deviceState.headphonesConnected(audio)
                audio.registerAudioDeviceCallback(this, main)
            } else {
                audio.unregisterAudioDeviceCallback(this)
            }
        }

        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = changed()

        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = changed()

        private fun changed() {
            val audio = audio ?: return
            if (!registered) return
            val now = deviceState.headphonesConnected(audio)
            if (now == connected) return
            connected = now
            val state = if (now) DeviceEvents.CONNECTED else DeviceEvents.DISCONNECTED
            emit(mapOf("watch" to DeviceEvents.HEADPHONES, "state" to state))
        }
    }

    /**
     * Wi-Fi networks: an event when the phone is on none and joins one, or leaves the last. Registering tells the
     * networks it is on already, which are no change. The name is read when the event is handed on, and the one it
     * joined is the one it leaves.
     */
    private val wifi = object : ConnectivityManager.NetworkCallback() {
        private val connectivity: ConnectivityManager? get() = context.getSystemService(ConnectivityManager::class.java)
        private var registered = false
        private val networks = mutableSetOf<Network>()
        private var connected = false

        // Read and written only where the events are handed on, one after the other.
        private var network: String? = null

        fun listen(on: Boolean) {
            if (on == registered) return
            val connectivity = connectivity ?: return
            registered = on
            networks.clear()
            if (on) {
                connected = onWifi(connectivity)
                if (connected) {
                    events.trySend {
                        network = name()
                        null
                    }
                }
                val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
                connectivity.registerNetworkCallback(request, this, main)
            } else {
                connectivity.unregisterNetworkCallback(this)
            }
        }

        override fun onAvailable(network: Network) {
            if (!registered) return
            networks += network
            if (connected) return
            connected = true
            events.trySend {
                val name = name()
                this.network = name
                mapOf("watch" to DeviceEvents.WIFI, "state" to DeviceEvents.CONNECTED, "network" to name)
            }
        }

        override fun onLost(network: Network) {
            if (!registered) return
            networks -= network
            if (networks.isNotEmpty() || !connected) return
            connected = false
            events.trySend {
                val name = this.network
                this.network = null
                mapOf("watch" to DeviceEvents.WIFI, "state" to DeviceEvents.DISCONNECTED, "network" to name)
            }
        }

        private fun onWifi(connectivity: ConnectivityManager): Boolean =
            @Suppress("DEPRECATION")
            connectivity.allNetworks.any {
                connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }

        private suspend fun name(): String? = (deviceState.wifiNetwork() as? Read.Value)?.value
    }
}
