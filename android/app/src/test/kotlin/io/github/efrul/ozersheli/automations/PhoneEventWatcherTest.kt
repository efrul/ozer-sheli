package io.github.efrul.ozersheli.automations

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Looper
import android.provider.Settings
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.builtins.PhoneEvents
import io.github.efrul.ozersheli.platform.AndroidDeviceState
import io.github.efrul.ozersheli.platform.bluetoothOutput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowBluetoothDevice
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo
import org.robolectric.shadows.ShadowWifiInfo
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** The watcher turns what the phone broadcasts into the events automations wait for, and only for what they wait for. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PhoneEventWatcherTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val events = mutableListOf<Map<String, Any?>>()
    private val watching = MutableStateFlow<Set<String>>(emptySet())
    private val dispatcher = UnconfinedTestDispatcher()
    private val scope = CoroutineScope(dispatcher)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        watching.value = emptySet()
        idle()
        scope.cancel()
        Dispatchers.resetMain()
    }

    private fun watch(vararg watches: String) {
        watching.value = watches.toSet()
        idle()
    }

    private fun start() {
        PhoneEventWatcher(app, watching, AndroidDeviceState(app), dispatch = { events += it }).start(scope)
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun battery(level: Int, status: Int = BatteryManager.BATTERY_STATUS_DISCHARGING, plugged: Int = 0) {
        @Suppress("DEPRECATION")
        app.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL, level)
                .putExtra(BatteryManager.EXTRA_SCALE, 100)
                .putExtra(BatteryManager.EXTRA_STATUS, status)
                .putExtra(BatteryManager.EXTRA_PLUGGED, plugged),
        )
        idle()
    }

    @Test
    fun `the battery falling is an event, from the level before it`() {
        battery(50)
        start()
        watch(DeviceEvents.BATTERY_LOW)
        assertTrue("the level when listening starts is no change", events.isEmpty())

        battery(30)
        assertEquals(listOf(mapOf("watch" to "battery_low", "level" to 30, "previous" to 50)), events)
        battery(35)
        battery(35)
        assertEquals("rising, or the same", 1, events.size)
        battery(34)
        assertEquals(mapOf("watch" to "battery_low", "level" to 34, "previous" to 35), events.last())

        // Not listened to when no automation waits for it.
        watch()
        battery(10)
        assertEquals(2, events.size)
    }

    @Test
    fun `the battery rising is an event, for who waits for it`() {
        battery(50)
        start()
        watch(DeviceEvents.BATTERY_HIGH)
        idle()
        battery(80)
        battery(79)
        assertEquals(listOf(mapOf("watch" to "battery_high", "level" to 80, "previous" to 50)), events)
    }

    @Test
    fun `the charger connected and disconnected, and the battery full while it charges`() {
        battery(90, BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_PLUGGED_AC)
        start()
        watch(DeviceEvents.POWER)
        app.sendBroadcast(Intent(Intent.ACTION_POWER_DISCONNECTED))
        idle()
        app.sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED))
        idle()
        battery(95, BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_PLUGGED_AC)
        battery(100, BatteryManager.BATTERY_STATUS_FULL, BatteryManager.BATTERY_PLUGGED_AC)
        battery(100, BatteryManager.BATTERY_STATUS_FULL, BatteryManager.BATTERY_PLUGGED_AC)
        assertEquals(listOf("disconnected", "connected", "full"), events.map { it["state"] })
        assertTrue("the battery falling is not listened to", events.all { it["watch"] == "power" })
    }

    @Test
    fun `headphones are an event when the first is connected and when the last is disconnected`() {
        val audio = shadowOf(app.getSystemService(AudioManager::class.java))
        val wired = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_WIRED_HEADPHONES).build()
        val buds = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()
        start()
        watch(DeviceEvents.HEADPHONES)
        audio.addOutputDevice(wired, true)
        idle()
        audio.addOutputDevice(buds, true)
        idle()
        audio.removeOutputDevice(wired, true)
        idle()
        audio.removeOutputDevice(buds, true)
        idle()
        assertEquals(
            listOf(
                mapOf("watch" to "headphones", "state" to "connected"),
                mapOf("watch" to "headphones", "state" to "disconnected"),
            ),
            events,
        )

        // Connected before listening starts: no event.
        watch()
        audio.addOutputDevice(wired, true)
        idle()
        watch(DeviceEvents.HEADPHONES)
        assertEquals(2, events.size)
    }

    @Test
    fun `getting into a Bluetooth car is not connecting headphones`() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val audio = shadowOf(app.getSystemService(AudioManager::class.java))
        val car = bluetoothOutput(app, "00:11:22:33:44:55", 0x0420)
        val buds = bluetoothOutput(app, "66:77:88:99:AA:BB", 0x0418)
        start()
        watch(DeviceEvents.HEADPHONES)
        audio.addOutputDevice(car, true)
        idle()
        assertEquals(emptyList<Any>(), events)
        audio.addOutputDevice(buds, true)
        idle()
        assertEquals(listOf(mapOf("watch" to "headphones", "state" to "connected")), events)
    }

    /** The phone's only network: Wi-Fi when [on], else mobile data; the Wi-Fi service names [ssid]. */
    private fun wifi(on: Boolean, ssid: String? = null) {
        val connectivity = shadowOf(app.getSystemService(ConnectivityManager::class.java))
        connectivity.clearAllNetworks()
        val type = if (on) ConnectivityManager.TYPE_WIFI else ConnectivityManager.TYPE_MOBILE
        val network = ShadowNetwork.newInstance(type + 100)

        @Suppress("DEPRECATION")
        val connected = ShadowNetworkInfo.newInstance(
            NetworkInfo.DetailedState.CONNECTED,
            type,
            0,
            true,
            NetworkInfo.State.CONNECTED,
        )
        connectivity.addNetwork(network, connected)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addTransportType(
            if (on) NetworkCapabilities.TRANSPORT_WIFI else NetworkCapabilities.TRANSPORT_CELLULAR,
        )
        connectivity.setNetworkCapabilities(network, capabilities)
        val info = ShadowWifiInfo.newInstance()
        if (ssid != null) shadowOf(info).setSSID(ssid)
        shadowOf(app.getSystemService(WifiManager::class.java)).setConnectionInfo(info)
    }

    @Test
    fun `Wi-Fi is an event when the phone joins a network and when it leaves it, with the network's name`() {
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        )
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(true)
        wifi(on = false)
        start()
        watch(DeviceEvents.WIFI)
        val connectivity = shadowOf(app.getSystemService(ConnectivityManager::class.java))
        val callbacks = connectivity.networkCallbacks.toList()
        assertEquals(1, callbacks.size)

        wifi(on = true, ssid = "Home")
        val home = ShadowNetwork.newInstance(7)
        callbacks.forEach { it.onAvailable(home) }
        idle()
        // Leaving it, the name is the one it joined, which the Wi-Fi service no longer tells.
        wifi(on = false)
        callbacks.forEach { it.onLost(home) }
        idle()
        assertEquals(
            listOf(
                mapOf("watch" to "wifi", "state" to "connected", "network" to "Home"),
                mapOf("watch" to "wifi", "state" to "disconnected", "network" to "Home"),
            ),
            events,
        )

        watch()
        assertTrue("not listened to when no automation waits for it", connectivity.networkCallbacks.isEmpty())
    }

    @Test
    fun `the internet is gone after half a minute without it, and back at once`() {
        fun online(on: Boolean): NetworkCapabilities = ShadowNetworkCapabilities.newInstance().also {
            if (on) shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val connectivity = shadowOf(manager)
        connectivity.setNetworkCapabilities(manager.activeNetwork, online(true))
        start()
        watch(DeviceEvents.INTERNET)
        val callback = connectivity.networkCallbacks.single()
        val home = ShadowNetwork.newInstance(7)
        // Registering tells the network the phone is on, and going from Wi-Fi to mobile data is no event.
        callback.onCapabilitiesChanged(home, online(true))
        callback.onLost(home)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        callback.onCapabilitiesChanged(ShadowNetwork.newInstance(8), online(true))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60))
        idle()
        assertTrue(events.toString(), events.isEmpty())

        // A network without internet behind it is none.
        callback.onCapabilitiesChanged(home, online(false))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(40))
        callback.onCapabilitiesChanged(home, online(true))
        idle()
        assertEquals(listOf("disconnected", "connected"), events.map { it["state"] })

        watch()
        assertTrue(connectivity.networkCallbacks.isEmpty())
    }

    @Test
    fun `Wi-Fi the phone is on when listening starts is no event`() {
        wifi(on = true, ssid = "Home")
        start()
        watch(DeviceEvents.WIFI)
        val callbacks = shadowOf(app.getSystemService(ConnectivityManager::class.java)).networkCallbacks.toList()
        // Registering tells the network the phone is on.
        callbacks.forEach { it.onAvailable(ShadowNetwork.newInstance(7)) }
        idle()
        assertTrue(events.isEmpty())
    }

    @Test
    fun `a Bluetooth broadcast is an event with the device's name and class, heard only while one is waited for`() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val car = ShadowBluetoothDevice.newInstance("00:11:22:33:44:55").also {
            shadowOf(it).setName("MAZDA")
            shadowOf(it).setBluetoothClass(
                ReflectionHelpers.callConstructor(
                    BluetoothClass::class.java,
                    ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, 0x0420),
                ),
            )
        }
        val connected = Intent(BluetoothDevice.ACTION_ACL_CONNECTED).putExtra(BluetoothDevice.EXTRA_DEVICE, car)
        assertEquals(
            mapOf("watch" to "bluetooth", "state" to "connected", "device" to "MAZDA", "class" to 0x0420),
            BluetoothEventReceiver.event(connected),
        )
        val left = Intent(BluetoothDevice.ACTION_ACL_DISCONNECTED).putExtra(BluetoothDevice.EXTRA_DEVICE, car)
        assertEquals("disconnected", BluetoothEventReceiver.event(left)?.get("state"))
        assertNull(BluetoothEventReceiver.event(Intent(BluetoothAdapterActions.STATE_CHANGED)))

        val receiver = ComponentName(app, BluetoothEventReceiver::class.java)
        val packages = app.packageManager
        start()
        watch(DeviceEvents.BLUETOOTH)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, packages.getComponentEnabledSetting(receiver))
        watch(DeviceEvents.POWER)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, packages.getComponentEnabledSetting(receiver))
    }

    private object BluetoothAdapterActions {
        const val STATE_CHANGED = "android.bluetooth.adapter.action.STATE_CHANGED"
    }

    @Test
    fun `the phone is unlocked and its screen turns off, while an automation waits for it`() {
        start()
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        watch(PhoneEvents.SCREEN)
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        idle()
        assertEquals(listOf("unlocked", "off"), events.map { it["state"] })
    }

    @Test
    fun `airplane mode is an event when it changes, and not what it was`() {
        fun airplane(on: Boolean) {
            Settings.Global.putInt(app.contentResolver, Settings.Global.AIRPLANE_MODE_ON, if (on) 1 else 0)
            app.sendBroadcast(Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED))
            idle()
        }
        start()
        airplane(true)
        watch(PhoneEvents.MODE)
        airplane(true)
        assertTrue(events.toString(), events.isEmpty())
        airplane(false)
        airplane(true)
        assertEquals(listOf("airplane_off", "airplane_on"), events.map { it["state"] })
    }

    @Test
    fun `music that begins and stops, but not a gap between songs`() {
        val audio = app.getSystemService(AudioManager::class.java)
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        val alert = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
        fun plays(vararg what: AudioAttributes, seconds: Long) {
            shadowOf(audio).setActivePlaybackConfigurationsFor(what.toList(), true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
        }
        start()
        plays(media, seconds = 10)
        watch(PhoneEvents.MUSIC)
        plays(media, alert, seconds = 10)
        plays(seconds = 1)
        plays(media, seconds = 10)
        assertTrue(events.toString(), events.isEmpty())
        plays(alert, seconds = 10)
        plays(media, seconds = 1)
        plays(seconds = 10)
        plays(media, seconds = 10)
        assertEquals(listOf("stopped", "started"), events.map { it["state"] })
        watch()
        plays(seconds = 10)
        assertEquals(2, events.size)
    }

    @Test
    fun `an app that is installed or removed, and not one that is updated`() {
        fun packages(action: String, updates: Boolean = false) {
            val app = Uri.parse("package:com.film")
            this.app.sendBroadcast(Intent(action, app).putExtra(Intent.EXTRA_REPLACING, updates))
            idle()
        }
        start()
        packages(Intent.ACTION_PACKAGE_ADDED)
        watch(PhoneEvents.INSTALLS)
        packages(Intent.ACTION_PACKAGE_REMOVED, updates = true)
        packages(Intent.ACTION_PACKAGE_ADDED, updates = true)
        assertTrue(events.toString(), events.isEmpty())
        packages(Intent.ACTION_PACKAGE_ADDED)
        packages(Intent.ACTION_PACKAGE_REMOVED)
        assertEquals(
            listOf("installed" to "com.film", "removed" to "com.film"),
            events.map {
                it["state"] to it["app"]
            },
        )
    }

    @Test
    fun `calls reach the app only while an automation waits for one`() {
        val receiver = ComponentName(app, CallEventReceiver::class.java)
        val state = app.getSharedPreferences("call_state", Context.MODE_PRIVATE)
        start()
        watch(PhoneEvents.CALL)
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            app.packageManager.getComponentEnabledSetting(receiver),
        )
        // It stopped listening while the phone rang: the next call is not a part of that one.
        state.edit { putString("state", "RINGING") }
        watch()
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            app.packageManager.getComponentEnabledSetting(receiver),
        )
        assertTrue(state.all.isEmpty())
    }
}
