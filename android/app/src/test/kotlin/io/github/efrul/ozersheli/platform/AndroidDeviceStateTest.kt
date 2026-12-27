package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.AppOpsManager
import android.app.Application
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.ComponentName
import android.content.Intent
import android.location.LocationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.Battery
import io.github.efrul.ozersheli.builtins.DeviceConditions
import io.github.efrul.ozersheli.builtins.PhoneEvents
import io.github.efrul.ozersheli.builtins.Read
import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AndroidDeviceStateTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val state = AndroidDeviceState(app)
    private val audio = app.getSystemService(AudioManager::class.java)
    private val sdk = Build.VERSION.SDK_INT

    @After
    fun restoreSdk() {
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk)
    }

    private fun battery(level: Int, scale: Int = 100, plugged: Int = 0) {
        @Suppress("DEPRECATION")
        app.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL, level)
                .putExtra(BatteryManager.EXTRA_SCALE, scale)
                .putExtra(BatteryManager.EXTRA_PLUGGED, plugged),
        )
    }

    @Test
    fun `the battery level and the charger come from the battery broadcast`() = runTest {
        battery(30, scale = 200, plugged = BatteryManager.BATTERY_PLUGGED_USB)
        assertEquals(Read.Value(Battery(15, charging = true)), state.battery())
        battery(100)
        assertEquals(Read.Value(Battery(100, charging = false)), state.battery())
    }

    @Test
    fun `headphones are an audio output, wired or Bluetooth`() = runTest {
        assertEquals(Read.Value(false), state.headphones())
        val speaker = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER).build()
        val buds = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()
        shadowOf(audio).setOutputDevices(listOf(speaker))
        assertEquals(Read.Value(false), state.headphones())
        shadowOf(audio).setOutputDevices(listOf(speaker, buds))
        assertEquals(Read.Value(true), state.headphones())
    }

    @Test
    fun `a Bluetooth car or speaker is not headphones, once Android tells what the device is`() = runTest {
        val address = "00:11:22:33:44:55"
        fun connected(deviceClass: Int) =
            shadowOf(audio).setOutputDevices(listOf(bluetoothOutput(app, address, deviceClass)))
        connected(0x0420)
        assertEquals("without BLUETOOTH_CONNECT the kind is unknown", Read.Value(true), state.headphones())
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertEquals("car audio", Read.Value(false), state.headphones())
        connected(0x0414)
        assertEquals("a loudspeaker", Read.Value(false), state.headphones())
        connected(0x0418)
        assertEquals("headphones", Read.Value(true), state.headphones())
        connected(0x0100)
        assertEquals("a computer has no kind, so it counts as before", Read.Value(true), state.headphones())
    }

    @Test
    fun `the ringer mode by its name`() = runTest {
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        assertEquals(Read.Value("vibrate"), state.ringer())
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        assertEquals(Read.Value("normal"), state.ringer())
    }

    /** A profile proxy that has [devices] connected. */
    private class Profile(private val devices: List<BluetoothDevice>) : BluetoothProfile {
        override fun getConnectedDevices(): List<BluetoothDevice> = devices

        override fun getDevicesMatchingConnectionStates(states: IntArray): List<BluetoothDevice> = devices

        override fun getConnectionState(device: BluetoothDevice): Int = BluetoothProfile.STATE_CONNECTED
    }

    private fun device(address: String, name: String, deviceClass: Int): BluetoothDevice =
        ShadowBluetoothDevice.newInstance(address).also {
            shadowOf(it).setName(name)
            shadowOf(it).setBluetoothClass(bluetoothClass(deviceClass))
        }

    @Test
    fun `Bluetooth devices need BLUETOOTH_CONNECT from Android 12, and come from the audio profiles and GATT`() =
        runTest {
            assertEquals(Read.Denied(Manifest.permission.BLUETOOTH_CONNECT), state.bluetooth())
            shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
            val manager = app.getSystemService(BluetoothManager::class.java)
            val adapter: BluetoothAdapter = manager.adapter
            shadowOf(adapter).setEnabled(false)
            assertEquals(Read.Value(emptyList<Any>()), state.bluetooth())

            shadowOf(adapter).setEnabled(true)
            val car = device("00:11:22:33:44:55", "MAZDA", 0x0408)
            val watch = device("66:77:88:99:AA:BB", "Galaxy Watch5", 0x0704)
            shadowOf(manager).addDevice(BluetoothProfile.GATT, BluetoothProfile.STATE_CONNECTED, watch)
            // The car connects for music and for calls. The shadow forgets a proxy once it is closed, as each read does.
            fun carConnected() {
                for (profile in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
                    shadowOf(adapter).setProfileConnectionState(profile, BluetoothProfile.STATE_CONNECTED)
                    shadowOf(adapter).setProfileProxy(profile, Profile(listOf(car)))
                }
            }
            carConnected()
            val devices = (state.bluetooth() as Read.Value).value
            assertEquals(listOf("MAZDA", "Galaxy Watch5"), devices.map { it.name })
            assertEquals(listOf(0x0408, 0x0704), devices.map { it.deviceClass })

            // As the condition reads them: the car is a car, by its class.
            val condition = DeviceConditions.all(state).single { it.id == "condition.bluetooth" }
            val now = BuiltinContext(LocalDateTime.of(2026, 12, 18, 10, 0))
            carConnected()
            assertEquals(true, condition.invoke(mapOf("kind" to "car"), now).data["value"])
            carConnected()
            assertEquals(false, condition.invoke(mapOf("kind" to "speaker"), now).data["value"])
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
    fun `Wi-Fi needs nothing to say it is connected, and location all the time to say the network's name`() = runTest {
        wifi(on = false)
        assertEquals(Read.Value(false), state.wifiConnected())
        assertEquals(Read.Value(null), state.wifiNetwork())

        // Without location Android hides the name.
        wifi(on = true, ssid = "<unknown ssid>")
        assertEquals(Read.Value(true), state.wifiConnected())
        assertEquals(Read.Denied(Manifest.permission.ACCESS_FINE_LOCATION), state.wifiNetwork())
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(false)
        assertTrue(state.wifiNetwork() is Read.Unknown)
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(true)
        assertEquals(Read.Denied(Manifest.permission.ACCESS_BACKGROUND_LOCATION), state.wifiNetwork())

        wifi(on = true, ssid = "Home")
        assertEquals(Read.Value("Home"), state.wifiNetwork())
    }

    @Test
    fun `before Android 12 Bluetooth needs no permission to ask for, and before Android 10 nor does the background`() {
        val checker = CapabilityChecker(app)
        assertFalse(checker.hasPermission(Manifest.permission.BLUETOOTH_CONNECT))
        assertFalse(checker.hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
        assertTrue(checker.hasPermission(Manifest.permission.ACCESS_WIFI_STATE))

        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", Build.VERSION_CODES.P)
        assertTrue(checker.hasPermission(Manifest.permission.BLUETOOTH_CONNECT))
        assertFalse(checker.hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(checker.hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
    }

    @Test
    fun `the app in front is the last that came there, under the assistant too, and needs usage access`() = runTest {
        fun access(mode: Int) = shadowOf(app.getSystemService(AppOpsManager::class.java))
            .setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName, mode)
        access(AppOpsManager.MODE_IGNORED)
        assertEquals(Read.Denied(PhoneEvents.USAGE_ACCESS), state.appInFront())
        access(AppOpsManager.MODE_ALLOWED)
        assertEquals(Read.Value(null), state.appInFront())
        val usage = shadowOf(app.getSystemService(UsageStatsManager::class.java))
        val now = System.currentTimeMillis()
        listOf("com.spotify.music", "com.waze", app.packageName, "com.android.systemui").forEachIndexed { i, name ->
            usage.addEvent(name, now - 10_000 + i * 1_000, UsageEvents.Event.ACTIVITY_RESUMED)
        }
        assertEquals(Read.Value("com.waze"), state.appInFront())
    }

    @Test
    fun `notifications need access, and a listener that Android connected`() = runTest {
        assertEquals(Read.Denied(PhoneEvents.NOTIFICATION_ACCESS), state.notifications())
        Settings.Secure.putString(
            app.contentResolver,
            "enabled_notification_listeners",
            ComponentName(app, OzerNotificationListener::class.java).flattenToString(),
        )
        assertTrue(state.notifications() is Read.Unknown)
    }
}
