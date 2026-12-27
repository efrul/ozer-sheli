package io.github.efrul.ozersheli.platform

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import android.os.Looper
import kotlin.system.exitProcess

/**
 * Connects a paired Bluetooth device in a process of its own that runs as root (docs/adr/0017-root-and-secure-settings.md).
 * From Android 11 the call needs BLUETOOTH_PRIVILEGED, which no app gets, and root has. [command] starts [main] with
 * `app_process`, from the app's own APK: no other code runs there, and all it takes is the address of a device.
 */
object BluetoothRoot {
    private const val CONNECT = "connect"
    private const val DISCONNECT = "disconnect"
    private val ADDRESS = Regex("[0-9A-F]{2}(:[0-9A-F]{2}){5}")

    /** The command that connects the device at [address] or disconnects it; [apk] is where the app is installed. */
    fun command(apk: String, address: String, on: Boolean): String {
        require(ADDRESS.matches(address)) { "not a Bluetooth address" }
        require('\'' !in apk) { "not a path of an app" }
        val what = if (on) CONNECT else DISCONNECT
        return "CLASSPATH='$apk' app_process /system/bin ${BluetoothRoot::class.java.name} $what $address"
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val done = try {
            args.size == 2 && ADDRESS.matches(args[1]) && ask(args[1], args[0])
        } catch (e: ReflectiveOperationException) {
            println(e.cause ?: e)
            false
        } catch (e: SecurityException) {
            println(e)
            false
        }
        // The threads of the system's services would keep the process alive.
        exitProcess(if (done) 0 else 1)
    }

    private fun ask(address: String, what: String): Boolean {
        val adapter = systemContext().getSystemService(BluetoothManager::class.java)?.adapter ?: return false
        val device = adapter.getRemoteDevice(address)
        val answer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            BluetoothDevice::class.java.getMethod(what).invoke(device)
        } else {
            BluetoothAdapter::class.java.getMethod("${what}AllEnabledProfiles", BluetoothDevice::class.java)
                .invoke(adapter, device)
        }
        // A status from Android 13, where 0 is success, and a boolean before it.
        println("$what: $answer")
        return answer == 0 || answer == true
    }

    /** The context of the system, as a process that is no app has none. Only the system's own code makes one. */
    @SuppressLint("PrivateApi")
    private fun systemContext(): Context {
        @Suppress("DEPRECATION")
        Looper.prepareMainLooper()
        val thread = Class.forName("android.app.ActivityThread")
        // From Android 12 the services of Bluetooth are found only after this, which an app's process does at its start.
        runCatching { thread.getMethod("initializeMainlineModules").invoke(null) }
        val system = thread.getMethod("systemMain").invoke(null)
        return thread.getMethod("getSystemContext").invoke(system) as Context
    }
}
