package io.github.efrul.ozersheli.executors

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Restore
import io.github.efrul.ozersheli.platform.BatteryStatus
import io.github.efrul.ozersheli.platform.DeviceInfo
import io.github.efrul.ozersheli.platform.PhoneSetting
import io.github.efrul.ozersheli.platform.Screens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.Duration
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
 * `volume.adjust`: `direction` (`up`, `down`, `mute`, `unmute`), optional `steps` (default 1), or `by`, a percent of the
 * whole range, and `stream` → `level`. Undo restores the previous level.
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
        val stream = streamOf(Args.string(args, "stream"))
        // "בעשרים אחוז" of the whole range, whatever the number of steps that this phone has.
        val by = Args.double(args, "by")?.let { (it / 100 * audio.getStreamMaxVolume(stream)).roundToInt() }
        val steps = (by ?: Args.int(args, "steps") ?: 1).coerceIn(1, audio.getStreamMaxVolume(stream).coerceAtLeast(1))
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

/**
 * `volume.sound { sound, direction?, level? }`: the volume of another sound than the media's: `ring`, `alarm`,
 * `notification` or `call`, to a level, or two steps up or down → `level` and `text` ("עוצמת הצלצול עכשיו 70%."). While
 * "נא לא להפריע" is on, Android may refuse. Undo restores the previous level.
 */
class VolumeSound(private val context: Context) : Builtin {
    override val id = "volume.sound"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val sound = Args.string(args, "sound")
        val name = NAMES[sound] ?: return BuiltinResult.fail("unknown sound: $sound")
        val level = Args.double(args, "level") ?: EXTREMES[Args.string(args, "extreme")]
        val builtin = if (level != null) VolumeSet(this.context) else VolumeAdjust(this.context)
        val result = builtin.invoke(args + mapOf("stream" to sound, "steps" to STEPS, "level" to level), context)
        if (!result.ok) return result
        return result.copy(data = result.data + ("text" to "עוצמת $name עכשיו ${result.data["level"]}%."))
    }

    private companion object {
        /** The phone has only a few steps for these, and one of them is hardly heard. */
        const val STEPS = 2

        /** The lowest is still heard: to silence the phone there is `ringer.set`. */
        val EXTREMES = mapOf("max" to 100.0, "half" to 50.0, "min" to 10.0)
        val NAMES = mapOf(
            "ring" to "הצלצול",
            "alarm" to "השעון המעורר",
            "notification" to "ההתראות",
            "call" to "השיחה",
        )
    }
}

/**
 * `battery.status` → `percent`, `charging`, `summary` ("הסוללה ב-76%, בטעינה") and `text`, which says also how long until
 * it is full, or how long it will last, when Android can tell.
 */
class BatteryStatusBuiltin(private val battery: () -> BatteryStatus) : Builtin {
    override val id = "battery.status"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val battery = battery()
        val summary = "הסוללה ב-${battery.percent}%" + if (battery.charging) ", בטעינה" else ""
        val left = battery.left?.takeIf { it >= Duration.ofMinutes(1) }?.let(::rounded)
        val text = when {
            left == null -> "$summary."
            battery.charging -> "$summary. היא תתמלא בעוד בערך $left."
            else -> "$summary. לפי השימוש עד עכשיו היא תספיק לעוד בערך $left."
        }
        return BuiltinResult(
            data = mapOf(
                "percent" to battery.percent,
                "charging" to battery.charging,
                "summary" to summary,
                "text" to text,
            ),
        )
    }

    /** An estimate is said to five minutes, and to an hour from half a day. */
    private fun rounded(left: Duration): String {
        val step = if (left < HALF_DAY) 5L else 60L
        val minutes = maxOf(1, (left.toMinutes() + step / 2) / step) * step
        return HebrewText.duration(minutes * 60)
    }

    private companion object {
        val HALF_DAY: Duration = Duration.ofHours(12)
    }
}

/**
 * `storage.status` → `free` and `total` ("42.5 ג׳יגה"), `usedPercent` and `text`. Counted as the phone's own settings
 * do, 1000 megabytes in a gigabyte.
 */
class StorageStatusBuiltin(private val device: DeviceInfo) : Builtin {
    override val id = "storage.status"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val storage = device.storage()
        if (storage.totalBytes <= 0) return BuiltinResult.fail("storage size is not known")
        val free = size(storage.freeBytes)
        val total = size(storage.totalBytes)
        return BuiltinResult(
            data = mapOf(
                "free" to free,
                "total" to total,
                "usedPercent" to storage.usedPercent,
                "text" to "יש $free פנויים מתוך $total. ${storage.usedPercent}% תפוסים.",
            ),
        )
    }

    companion object {
        private const val MEGA = 1_000_000L
        private const val GIGA = 1000 * MEGA

        /** "350 מגה", "4.5 ג׳יגה", "42 ג׳יגה": with a tenth only where it matters. */
        fun size(bytes: Long): String {
            if (bytes < GIGA) return "${bytes / MEGA} מגה"
            val tenths = bytes / (GIGA / 10)
            val number = if (tenths >= 100 || tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
            return "$number ג׳יגה"
        }
    }
}

/**
 * `settings.open`: `panel`, the id of a [PhoneSetting] (`wifi`, `bluetooth`, `battery`, `vpn`…; anything else opens the
 * main settings) → `panel`. Wi-Fi, NFC, internet and volume open as a panel on Android 10+ (apps may not toggle them
 * directly).
 */
class SettingsOpen(private val context: Context, private val screens: Screens = Screens(context)) : Builtin {
    override val id = "settings.open"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val panel = Args.string(args, "panel")?.lowercase() ?: PhoneSetting.ALL.id
        if (context.dryRun) return BuiltinResult(data = mapOf("panel" to panel))
        return try {
            screens.open(intentFor(this.context, panel), labelOf(this.context, panel), mapOf("panel" to panel))
        } catch (e: Exception) {
            BuiltinResult.fail("cannot open settings: ${e.message}")
        }
    }

    companion object {
        /** Opens [panel] as `settings.open` does; [Screens.Opened.NO] when no settings screen could start. */
        suspend fun open(context: Context, screens: Screens, panel: String): Screens.Opened = try {
            screens.open(intentFor(context, panel), labelOf(context, panel))
        } catch (_: Exception) {
            Screens.Opened.NO
        }

        private fun labelOf(context: Context, panel: String): String =
            (PhoneSetting.of(panel) ?: PhoneSetting.ALL).title(context)

        private fun intentFor(context: Context, panel: String): Intent =
            intentsFor(panel).firstOrNull { it.resolveActivity(context.packageManager) != null }
                ?: Intent(Settings.ACTION_SETTINGS)

        /** The screens to try for [panel], the best first. */
        fun intentsFor(panel: String): List<Intent> =
            (PhoneSetting.of(panel) ?: PhoneSetting.ALL).let { it.own + it.near }.map(::Intent)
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
