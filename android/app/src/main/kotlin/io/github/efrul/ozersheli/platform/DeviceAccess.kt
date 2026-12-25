package io.github.efrul.ozersheli.platform

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** What a shell command gave: whether it exited with 0, and the start of its output. */
data class ShellResult(val ok: Boolean, val output: String = "")

/**
 * Root commands, through `su` (docs/adr/0017-root-and-secure-settings.md). Only the closed list of actions in
 * [DeviceActions] runs here, never a command a pack wrote, and only after the user turned "פעולות רוט" on in the
 * settings; the first run makes the root manager (Magisk) ask. Every run goes to [RootLog].
 */
interface RootShell {
    /** Whether the phone has an `su` binary at all. */
    fun available(): Boolean

    suspend fun run(command: String): ShellResult
}

class SuShell(private val log: RootLog) : RootShell {
    override fun available(): Boolean = PATHS.any { File(it).exists() }

    override suspend fun run(command: String): ShellResult = withContext(Dispatchers.IO) {
        val result = try {
            val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroy()
                ShellResult(false, "timeout")
            } else {
                ShellResult(process.exitValue() == 0, process.inputStream.bufferedReader().readText().take(OUTPUT_MAX))
            }
        } catch (e: java.io.IOException) {
            ShellResult(false, e.message.orEmpty())
        }
        log.add(command, result.ok)
        result
    }

    private companion object {
        val PATHS = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/debug_ramdisk/su", "/su/bin/su")
        const val TIMEOUT_SECONDS = 20L
        const val OUTPUT_MAX = 500
    }
}

/** Every root command that ran: when, what, and whether it worked. The newest last, at most [MAX] lines. */
class RootLog(private val file: File, private val zone: () -> ZoneId = { ZoneId.systemDefault() }) {
    @Synchronized
    fun add(command: String, ok: Boolean) {
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone()).format(Instant.now())
        val lines = (read() + "$time  ${if (ok) "OK  " else "FAIL"}  $command").takeLast(MAX)
        file.parentFile?.mkdirs()
        file.writeText(lines.joinToString("\n", postfix = "\n"))
    }

    @Synchronized
    fun read(): List<String> = if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList()

    private companion object {
        const val MAX = 200
    }
}

/** The secure settings the assistant can write: the permission, and the write. */
interface SecureWriter {
    fun granted(): Boolean

    fun putSecureInt(name: String, value: Int): Boolean
}

/**
 * `WRITE_SECURE_SETTINGS`: a permission given once from a computer (`adb shell pm grant …`) or with root. With it the
 * assistant writes the secure settings itself, such as night light, and turns its own notification access on without
 * the "restricted settings" screen.
 */
class SecureSettings(private val context: Context) : SecureWriter {
    override fun granted(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    override fun putSecureInt(name: String, value: Int): Boolean = granted() && try {
        Settings.Secure.putInt(context.contentResolver, name, value)
    } catch (_: SecurityException) {
        false
    }

    /**
     * Takes the permission through [root], so a phone that has root needs no computer for it. The root manager asks the
     * user the first time. True when the app holds it now.
     */
    suspend fun takeWith(root: RootShell): Boolean = granted() ||
        (root.run("pm grant ${context.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}").ok && granted())

    /** Adds the assistant's listener to the enabled notification listeners. */
    fun allowNotificationListener(): Boolean {
        if (!granted()) return false
        val component = ComponentName(context, OzerNotificationListener::class.java).flattenToString()
        val current = Settings.Secure.getString(context.contentResolver, ENABLED_LISTENERS).orEmpty()
        if (component in current.split(':')) return true
        val value = if (current.isBlank()) component else "$current:$component"
        return try {
            Settings.Secure.putString(context.contentResolver, ENABLED_LISTENERS, value)
        } catch (_: SecurityException) {
            false
        }
    }

    companion object {
        private const val ENABLED_LISTENERS = "enabled_notification_listeners"

        /** What the user types on a computer, once, to give the permission. */
        fun grantCommand(context: Context) =
            "adb shell pm grant ${context.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}"
    }
}

/**
 * The closed list of settings the assistant switches itself (docs/research/app-integrations.md §9): a name, the root
 * command for on and off, and the secure setting when there is one. Nothing outside this list runs as root.
 */
object DeviceActions {
    data class Action(
        val setting: String,
        /** As the assistant says it: "הפעלתי {label}". */
        val label: String,
        val root: ((Boolean) -> String)? = null,
        val secure: String? = null,
        /** [label] is said in the plural. */
        val plural: Boolean = false,
    ) {
        /** "חיסכון בסוללה כבר דלוק.", when it is asked for as it is. */
        fun already(on: Boolean): String {
            val state = (if (on) "דלוק" else "כבוי") + if (plural) "ים" else ""
            return "$label כבר $state."
        }
    }

    val ALL = listOf(
        Action("wifi", "וויפי", root = { "cmd wifi set-wifi-enabled ${if (it) "enabled" else "disabled"}" }),
        Action(
            "internet",
            "נתונים סלולריים",
            root = { "cmd phone data ${if (it) "enable" else "disable"}" },
            plural = true,
        ),
        Action("bluetooth", "בלוטות׳", root = { "cmd bluetooth_manager ${if (it) "enable" else "disable"}" }),
        Action("airplane", "מצב טיסה", root = { "cmd connectivity airplane-mode ${if (it) "enable" else "disable"}" }),
        Action("location", "מיקום", root = { "cmd location set-location-enabled $it" }),
        Action("dark_mode", "מצב כהה", root = { "cmd uimode night ${if (it) "yes" else "no"}" }),
        Action("battery_saver", "חיסכון בסוללה", root = { "cmd power set-mode ${if (it) 1 else 0}" }),
        Action("nfc", "NFC", root = { "svc nfc ${if (it) "enable" else "disable"}" }),
        Action(
            "night_light",
            "אור לילה",
            root = { "settings put secure night_display_activated ${if (it) 1 else 0}" },
            secure = "night_display_activated",
        ),
    ).associateBy { it.setting }
}
