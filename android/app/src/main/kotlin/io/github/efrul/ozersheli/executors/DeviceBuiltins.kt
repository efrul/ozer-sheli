package io.github.efrul.ozersheli.executors

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.Restore
import io.github.efrul.ozersheli.platform.DeviceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The flashlight. Tracks its state through the system callback, so "toggle" and undo know where it is, and the torch
 * tile shows it ([state]) even when another app turned it on.
 */
class TorchController(context: Context) {
    private val cameras: CameraManager? = context.getSystemService(CameraManager::class.java)

    private val on = MutableStateFlow(false)

    /** Whether the torch is on, as the system last said. */
    val state: StateFlow<Boolean> = on.asStateFlow()

    var isOn: Boolean
        get() = on.value
        private set(value) {
            on.value = value
        }

    private val cameraId: String? by lazy {
        val manager = cameras ?: return@lazy null
        runCatching {
            manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
    }

    init {
        cameras?.registerTorchCallback(
            object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(id: String, enabled: Boolean) {
                    if (id == cameraId) isOn = enabled
                }
            },
            Handler(Looper.getMainLooper()),
        )
    }

    val available: Boolean get() = cameraId != null

    /** Returns false when there is no flash or the camera is in use. */
    fun set(on: Boolean): Boolean {
        val id = cameraId ?: return false
        return try {
            cameras?.setTorchMode(id, on)
            isOn = on
            true
        } catch (e: CameraAccessException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        }
    }
}

/**
 * `torch.set`: `state` (`on`, `off`, `toggle`; default `on`) → `state` and `text` ("כיביתי את הפנס.", which says the
 * new state, U8). Fails when the camera is busy. Undoable.
 */
class TorchSet(private val torch: TorchController) : Builtin {
    override val id = "torch.set"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (!torch.available) return BuiltinResult.fail("no flash")
        val before = torch.isOn
        val on = when (Args.string(args, "state")?.lowercase()) {
            null, "on", "true" -> true
            "off", "false" -> false
            "toggle" -> !before
            else -> return BuiltinResult.fail("bad state")
        }
        val data = mapOf(
            "state" to if (on) "on" else "off",
            "text" to if (on) "הדלקתי את הפנס." else "כיביתי את הפנס.",
        )
        if (context.dryRun) return BuiltinResult(data = data)
        val ok = withContext(Dispatchers.Main) { torch.set(on) }
        if (!ok) return BuiltinResult.fail("camera in use")
        return BuiltinResult(
            data = data,
            undo = { withContext(Dispatchers.Main) { torch.set(before) } },
            restore = Restore(id, mapOf("state" to if (before) "on" else "off")),
        )
    }
}

private fun streamOf(name: String?): Int = when (name?.lowercase()) {
    "ring", "ringer" -> AudioManager.STREAM_RING
    "alarm" -> AudioManager.STREAM_ALARM
    "notification", "notifications" -> AudioManager.STREAM_NOTIFICATION
    "call", "voice" -> AudioManager.STREAM_VOICE_CALL
    else -> AudioManager.STREAM_MUSIC
}

/** The stream's name as `stream` takes it. */
private fun nameOf(stream: Int): String = when (stream) {
    AudioManager.STREAM_RING -> "ring"
    AudioManager.STREAM_ALARM -> "alarm"
    AudioManager.STREAM_NOTIFICATION -> "notification"
    AudioManager.STREAM_VOICE_CALL -> "call"
    else -> "media"
}

/**
 * `volume.set` back to [index] of [stream]: the level as an exact percentage, which `volume.set` rounds back to the
 * same index.
 */
private fun AudioManager.restore(stream: Int, index: Int): Restore {
    val max = getStreamMaxVolume(stream).coerceAtLeast(1)
    return Restore("volume.set", mapOf("level" to index * 100.0 / max, "stream" to nameOf(stream)))
}

private fun AudioManager.percent(stream: Int): Int {
    val max = getStreamMaxVolume(stream).coerceAtLeast(1)
    return (getStreamVolume(stream) * 100f / max).roundToInt()
}

/**
 * `volume.set`: `level` (0–100), optional `stream` (`media` by default, `ring`, `alarm`, `notification`) → `level`.
 * Shows the system volume panel. Undo restores the previous level.
 */
class VolumeSet(private val context: Context) : Builtin {
    override val id = "volume.set"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val audio = this.context.getSystemService(AudioManager::class.java) ?: return BuiltinResult.fail("no audio")
        val level = Args.double(args, "level")?.coerceIn(0.0, 100.0) ?: return BuiltinResult.fail("missing level")
        val stream = streamOf(Args.string(args, "stream"))
        val max = audio.getStreamMaxVolume(stream)
        val index = (level / 100.0 * max).roundToInt()
        if (context.dryRun) return BuiltinResult(data = mapOf("level" to level.roundToInt()))
        val before = audio.getStreamVolume(stream)
        return try {
            audio.setStreamVolume(stream, index, AudioManager.FLAG_SHOW_UI)
            BuiltinResult(
                data = mapOf("level" to audio.percent(stream)),
                undo = { audio.setStreamVolume(stream, before, AudioManager.FLAG_SHOW_UI) },
                restore = audio.restore(stream, before),
            )
        } catch (e: SecurityException) {
            BuiltinResult.fail("not allowed: ${e.message}")
        }
    }
}

/**
 * `volume.adjust`: `direction` (`up`, `down`, `mute`, `unmute`), optional `steps` (default 1) and `stream` →
 * `level`. Undo restores the previous level.
 */
class VolumeAdjust(private val context: Context) : Builtin {
    override val id = "volume.adjust"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val audio = this.context.getSystemService(AudioManager::class.java) ?: return BuiltinResult.fail("no audio")
        val direction = when (Args.string(args, "direction")?.lowercase()) {
            "up", "raise" -> AudioManager.ADJUST_RAISE
            "down", "lower" -> AudioManager.ADJUST_LOWER
            "mute" -> AudioManager.ADJUST_MUTE
            "unmute" -> AudioManager.ADJUST_UNMUTE
            else -> return BuiltinResult.fail("bad direction")
        }
        val steps = (Args.int(args, "steps") ?: 1).coerceIn(1, 10)
        val stream = streamOf(Args.string(args, "stream"))
        if (context.dryRun) return BuiltinResult(data = mapOf("level" to audio.percent(stream)))
        val before = audio.getStreamVolume(stream)
        return try {
            repeat(steps) { i ->
                val flags = if (i == steps - 1) AudioManager.FLAG_SHOW_UI else 0
                audio.adjustStreamVolume(stream, direction, flags)
            }
            BuiltinResult(
                data = mapOf("level" to audio.percent(stream)),
                undo = { audio.setStreamVolume(stream, before, AudioManager.FLAG_SHOW_UI) },
                restore = audio.restore(stream, before),
            )
        } catch (e: SecurityException) {
            BuiltinResult.fail("not allowed: ${e.message}")
        }
    }
}

/** `battery.status` → `percent`, `charging`, `summary` ("הסוללה ב-76%, בטעינה"). */
class BatteryStatusBuiltin(private val device: DeviceInfo) : Builtin {
    override val id = "battery.status"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val battery = device.battery()
        val summary = "הסוללה ב-${battery.percent}%" + if (battery.charging) ", בטעינה" else ""
        return BuiltinResult(
            data = mapOf("percent" to battery.percent, "charging" to battery.charging, "summary" to summary),
        )
    }
}

/**
 * `settings.open`: `panel` (`wifi`, `bluetooth`, `nfc`, `internet`, `volume`, `display`, `battery`, `location`,
 * `notifications`, `apps`, `sound`, `airplane`, `date`; anything else opens the main settings) → `panel`. Wi-Fi,
 * NFC, internet and volume open as a panel on Android 10+ (apps may not toggle them directly).
 */
class SettingsOpen(private val context: Context) : Builtin {
    override val id = "settings.open"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val panel = Args.string(args, "panel")?.lowercase() ?: "settings"
        val candidates = intentsFor(panel)
        if (context.dryRun) return BuiltinResult(data = mapOf("panel" to panel))
        val intent = candidates.firstOrNull { it.resolveActivity(this.context.packageManager) != null }
            ?: Intent(Settings.ACTION_SETTINGS)
        return try {
            withContext(Dispatchers.Main) {
                this@SettingsOpen.context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            BuiltinResult(data = mapOf("panel" to panel))
        } catch (e: Exception) {
            BuiltinResult.fail("cannot open settings: ${e.message}")
        }
    }

    companion object {
        /** Opens [panel] as `settings.open` does; false when no settings screen could start. */
        suspend fun open(context: Context, panel: String): Boolean {
            val intent = intentsFor(panel).firstOrNull { it.resolveActivity(context.packageManager) != null }
                ?: Intent(Settings.ACTION_SETTINGS)
            return try {
                withContext(Dispatchers.Main) { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                true
            } catch (_: Exception) {
                false
            }
        }

        fun intentsFor(panel: String): List<Intent> {
            val q = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            val actions = when (panel) {
                "wifi" -> listOfNotNull(if (q) Settings.Panel.ACTION_WIFI else null, Settings.ACTION_WIFI_SETTINGS)

                "bluetooth" -> listOf(Settings.ACTION_BLUETOOTH_SETTINGS)

                "nfc" -> listOfNotNull(if (q) Settings.Panel.ACTION_NFC else null, Settings.ACTION_NFC_SETTINGS)

                "internet", "data", "mobile_data" -> listOfNotNull(
                    if (q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else null,
                    Settings.ACTION_DATA_ROAMING_SETTINGS,
                    Settings.ACTION_WIRELESS_SETTINGS,
                )

                "volume" -> listOfNotNull(if (q) Settings.Panel.ACTION_VOLUME else null, Settings.ACTION_SOUND_SETTINGS)

                "sound" -> listOf(Settings.ACTION_SOUND_SETTINGS)

                "display", "brightness", "dark_mode", "night_light" -> listOf(Settings.ACTION_DISPLAY_SETTINGS)

                "battery" -> listOf(Intent.ACTION_POWER_USAGE_SUMMARY, Settings.ACTION_BATTERY_SAVER_SETTINGS)

                "battery_saver" -> listOf(Settings.ACTION_BATTERY_SAVER_SETTINGS, Intent.ACTION_POWER_USAGE_SUMMARY)

                "location" -> listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS)

                "notifications" -> listOf("android.settings.NOTIFICATION_SETTINGS")

                "apps" -> listOf(Settings.ACTION_APPLICATION_SETTINGS)

                "airplane" -> listOf(Settings.ACTION_AIRPLANE_MODE_SETTINGS)

                // Tethering has no public action; the settings app of AOSP and of most phones answers this one.
                "hotspot" -> listOf(TETHER_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)

                "date", "time" -> listOf(Settings.ACTION_DATE_SETTINGS)

                "accessibility" -> listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS)

                else -> listOf(Settings.ACTION_SETTINGS)
            }
            return actions.map { Intent(it) }
        }

        private const val TETHER_SETTINGS = "android.settings.TETHER_SETTINGS"
    }
}

/** `media.control`: `command` (`play`, `pause`, `toggle`, `next`, `previous`, `stop`) → `command`. */
class MediaControl(private val context: Context) : Builtin {
    override val id = "media.control"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val command = Args.string(args, "command")?.lowercase() ?: return BuiltinResult.fail("missing command")
        val key = when (command) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "toggle", "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return BuiltinResult.fail("bad command")
        }
        if (context.dryRun) return BuiltinResult(data = mapOf("command" to command))
        val audio = this.context.getSystemService(AudioManager::class.java) ?: return BuiltinResult.fail("no audio")
        val time = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, key, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, key, 0))
        return BuiltinResult(data = mapOf("command" to command))
    }
}
