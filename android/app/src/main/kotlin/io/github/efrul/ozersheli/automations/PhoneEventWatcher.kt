package io.github.efrul.ozersheli.automations

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.builtins.PhoneEvents
import io.github.efrul.ozersheli.builtins.Read
import io.github.efrul.ozersheli.platform.AndroidDeviceState
import io.github.efrul.ozersheli.platform.OzerNotificationListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** An event on the phone, made when it is handed on: the Wi-Fi network's name is read then. Null when there is none. */
private typealias PendingEvent = suspend () -> Map<String, Any?>?

/**
 * Listens on the phone for the events that saved automations wait for (docs/platform/automation.md §3), and hands each
 * one to [dispatch] ([AutomationEvents.dispatch]), one after the other. It listens only for what an automation that is
 * on waits for ([watching], their `watch`):
 *
 * - the battery falling (`battery_low`), rising (`battery_high`) and filling up while it charges (`power`, `full`):
 *   the battery broadcast;
 * - the charger connected and disconnected (`power`): the power broadcasts;
 * - headphones (`headphones`): the audio outputs, wired, USB or Bluetooth, but not a Bluetooth car or speaker
 *   ([AndroidDeviceState.headphonesConnected]);
 * - Wi-Fi (`wifi`): a network callback, and the network's name from the Wi-Fi service, which Android tells only with
 *   location;
 * - the internet (`internet`): the default network's callback. It is gone only after [OFFLINE_MS], since a phone that
 *   goes from Wi-Fi to mobile data is without it for a moment;
 * - Bluetooth (`bluetooth`): [BluetoothEventReceiver] in the manifest, which this turns on and off. Android delivers it
 *   also while the app is not running;
 * - the phone unlocked, and its screen on and off (`screen`): the screen's broadcasts;
 * - airplane mode, the battery saver and the ringer (`mode`): their broadcasts;
 * - media that plays (`music`): [MusicPlaying];
 * - apps installed and removed (`installs`): the packages' broadcasts;
 * - an app in front (`app`): the usage events, asked every [AppInFront.EVERY_MS] while the screen is on;
 * - a notification (`notification`): [OzerNotificationListener], which the system binds, and starts the process for;
 * - a call (`call`): [CallEventReceiver] in the manifest, as Bluetooth;
 * - an NFC tag (`nfc`): [NfcTagActivity] in the manifest, which has no window;
 * - the phone starting up (`boot`): [io.github.efrul.ozersheli.reminders.SystemEventReceiver], always.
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

    private var scope: CoroutineScope? = null
    private var asking: Job? = null

    /** Starts listening, in [scope], for as long as it lives. */
    fun start(scope: CoroutineScope): Job = scope.launch {
        this@PhoneEventWatcher.scope = scope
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
        battery.listen(watches.any { it in BATTERY })
        power.listen(DeviceEvents.POWER in watches)
        headphones.listen(DeviceEvents.HEADPHONES in watches)
        wifi.listen(DeviceEvents.WIFI in watches)
        internet.listen(DeviceEvents.INTERNET in watches)
        screen.listen(PhoneEvents.SCREEN in watches)
        modes.listen(PhoneEvents.MODE in watches)
        music.listen(PhoneEvents.MUSIC in watches)
        installs.listen(PhoneEvents.INSTALLS in watches)
        apps(PhoneEvents.APP in watches)
        notifications(PhoneEvents.NOTIFICATION in watches)
        BluetoothEventReceiver.enable(context, DeviceEvents.BLUETOOTH in watches)
        CallEventReceiver.enable(context, PhoneEvents.CALL in watches)
        NfcTagActivity.enable(context, PhoneEvents.NFC in watches)
    }

    private fun emit(event: Map<String, Any?>) {
        events.trySend { event }
    }

    /** The phone unlocked, and its screen turned on and off. */
    private val screen = object : BroadcastReceiver() {
        private var registered = false

        fun listen(on: Boolean) {
            if (on == registered) return
            registered = on
            if (on) {
                val filter = IntentFilter().apply { STATES.keys.forEach(::addAction) }
                ContextCompat.registerReceiver(context, this, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            } else {
                context.unregisterReceiver(this)
            }
        }

        override fun onReceive(context: Context, intent: Intent) {
            if (!registered) return
            val state = STATES[intent.action] ?: return
            emit(mapOf("watch" to PhoneEvents.SCREEN, "state" to state))
        }
    }

    /** Airplane mode, the battery saver and the ringer: an event for each that is not as it was. */
    private val modes = object : BroadcastReceiver() {
        private var registered = false
        private val were = HashMap<String, String?>()

        fun listen(on: Boolean) {
            if (on == registered) return
            registered = on
            if (on) {
                val filter = IntentFilter().apply { MODE_ACTIONS.forEach(::addAction) }
                // What they are now is no change; the ringer's broadcast is sticky, and comes at once.
                MODE_ACTIONS.forEach { were[it] = now(it) }
                ContextCompat.registerReceiver(context, this, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            } else {
                context.unregisterReceiver(this)
                were.clear()
            }
        }

        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action
            if (!registered || action !in MODE_ACTIONS) return
            val state = now(action!!)
            if (state == null || state == were[action]) return
            were[action] = state
            emit(mapOf("watch" to PhoneEvents.MODE, "state" to state))
        }

        /** The mode that [action] tells of, as it is now: one of [PhoneEvents.MODES]. */
        private fun now(action: String): String? = when (action) {
            Intent.ACTION_AIRPLANE_MODE_CHANGED -> {
                val on = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
                if (on) "airplane_on" else "airplane_off"
            }

            PowerManager.ACTION_POWER_SAVE_MODE_CHANGED ->
                context.getSystemService(PowerManager::class.java)
                    ?.let { if (it.isPowerSaveMode) "saver_on" else "saver_off" }

            else -> when (context.getSystemService(AudioManager::class.java)?.ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> "silent"
                AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                AudioManager.RINGER_MODE_NORMAL -> "normal"
                else -> null
            }
        }
    }

    private val music = MusicPlaying({ context.getSystemService(AudioManager::class.java) }, main, ::emit)

    /**
     * Apps installed and removed. An update removes the app and installs it again, and is neither. The name of one that is
     * gone is what it was called when listening began.
     */
    private val installs = object : BroadcastReceiver() {
        private var registered = false
        private val labels = ConcurrentHashMap<String, String>()

        fun listen(on: Boolean) {
            if (on == registered) return
            registered = on
            if (on) {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_PACKAGE_ADDED)
                    addAction(Intent.ACTION_PACKAGE_REMOVED)
                    addDataScheme("package")
                }
                ContextCompat.registerReceiver(context, this, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                scope?.launch(Dispatchers.Default) {
                    val icons = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    for (app in context.packageManager.queryIntentActivities(icons, 0)) {
                        labels.computeIfAbsent(app.activityInfo.packageName, ::label)
                    }
                }
            } else {
                context.unregisterReceiver(this)
                labels.clear()
            }
        }

        override fun onReceive(context: Context, intent: Intent) {
            if (!registered || intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            val app = intent.data?.schemeSpecificPart ?: return
            val state = when (intent.action) {
                Intent.ACTION_PACKAGE_ADDED -> PhoneEvents.INSTALLED
                Intent.ACTION_PACKAGE_REMOVED -> PhoneEvents.REMOVED
                else -> return
            }
            val label = if (state == PhoneEvents.INSTALLED) {
                label(app).also { labels[app] = it }
            } else {
                labels.remove(app) ?: app
            }
            emit(mapOf("watch" to PhoneEvents.INSTALLS, "state" to state, "app" to app, "label" to label))
        }
    }

    /** Asks which apps came to the front while the screen is on, and starts from the one in front now. */
    private fun apps(on: Boolean) {
        if (on == (asking != null)) return
        asking?.cancel()
        asking = if (!on) {
            null
        } else {
            scope?.launch(Dispatchers.Default) {
                val front = AppInFront(context.packageName)
                val power = context.getSystemService(PowerManager::class.java)
                var from = System.currentTimeMillis() - LOOK_BACK_MS
                var first = true
                while (isActive) {
                    if (power?.isInteractive != false) {
                        val to = System.currentTimeMillis()
                        // What was opened before listening began is no event: the last app but the assistant, where
                        // the automation was saved, is where the changes start from.
                        val opened = if (first) {
                            listOfNotNull(AppInFront.last(context, from, to))
                        } else {
                            AppInFront.opened(context, from, to)
                        }
                        for (app in opened) front.changed(app).forEach(::emit)
                        first = false
                        from = to
                    }
                    delay(AppInFront.EVERY_MS)
                }
            }
        }
    }

    /** Hears of each new notification from the listener that the system binds with notification access. */
    private fun notifications(on: Boolean) {
        if (on == (OzerNotificationListener.hearer != null)) return
        OzerNotificationListener.hearer = if (!on) {
            null
        } else {
            object : OzerNotificationListener.Hearer {
                private val made = NotificationEvents(context.packageName, ::label)

                override fun connected(listener: NotificationListenerService) {
                    val now = runCatching { listener.activeNotifications }.getOrNull()
                    made.before(now.orEmpty().toList())
                }

                override fun posted(sbn: StatusBarNotification) {
                    made.event(sbn)?.let(::emit)
                }

                override fun removed(sbn: StatusBarNotification) = made.gone(sbn)
            }
        }
    }

    private fun label(packageName: String): String = try {
        val packages = context.packageManager
        packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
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
                if (DeviceEvents.BATTERY_HIGH in watched && previous != null && now > previous) {
                    emit(mapOf("watch" to DeviceEvents.BATTERY_HIGH, "level" to now, "previous" to previous))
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

    /** The internet, over any network: an event when it comes back, and when it has been gone for [OFFLINE_MS]. */
    private val internet = object : ConnectivityManager.NetworkCallback() {
        private var registered = false
        private var online = false
        private val gone = Runnable {
            if (registered && online) changed(false)
        }

        fun listen(on: Boolean) {
            if (on == registered) return
            val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return
            registered = on
            if (on) {
                online = deviceState.online(connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities))
                connectivity.registerDefaultNetworkCallback(this, main)
            } else {
                main.removeCallbacks(gone)
                connectivity.unregisterNetworkCallback(this)
            }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
            seen(deviceState.online(networkCapabilities))

        override fun onLost(network: Network) = seen(false)

        private fun seen(now: Boolean) {
            if (!registered) return
            main.removeCallbacks(gone)
            if (now == online) return
            if (now) changed(true) else main.postDelayed(gone, OFFLINE_MS)
        }

        private fun changed(now: Boolean) {
            online = now
            val state = if (now) DeviceEvents.CONNECTED else DeviceEvents.DISCONNECTED
            emit(mapOf("watch" to DeviceEvents.INTERNET, "state" to state))
        }
    }

    private companion object {
        const val OFFLINE_MS = 30_000L

        /** What the battery's broadcast tells. */
        val BATTERY = setOf(DeviceEvents.BATTERY_LOW, DeviceEvents.BATTERY_HIGH, DeviceEvents.POWER)

        val STATES = mapOf(
            Intent.ACTION_USER_PRESENT to PhoneEvents.UNLOCKED,
            Intent.ACTION_SCREEN_ON to PhoneEvents.ON,
            Intent.ACTION_SCREEN_OFF to PhoneEvents.OFF,
        )

        /** What tells that a mode of [PhoneEvents.MODES] changed. */
        val MODE_ACTIONS = listOf(
            Intent.ACTION_AIRPLANE_MODE_CHANGED,
            PowerManager.ACTION_POWER_SAVE_MODE_CHANGED,
            AudioManager.RINGER_MODE_CHANGED_ACTION,
        )

        /** How far back to look for the app that is in front when listening begins. */
        const val LOOK_BACK_MS = 10 * 60_000L
    }
}
