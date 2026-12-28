package io.github.efrul.ozersheli.executors

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.DeviceActions
import io.github.efrul.ozersheli.platform.SwitchStates
import kotlin.math.roundToInt

/** What is asked about the phone's own sound: how it rings, and how loud each kind of sound is. */
interface PhoneSound {
    /** `silent`, `vibrate` or `normal`. */
    fun ringer(): String

    /** "נא לא להפריע". */
    fun quiet(): Boolean

    /** 0–100 of `media`, `ring`, `alarm` or `call`. */
    fun volume(sound: String): Int
}

class AndroidPhoneSound(context: Context) : PhoneSound {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    override fun ringer(): String = when (audio.ringerMode) {
        AudioManager.RINGER_MODE_SILENT -> "silent"
        AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
        else -> "normal"
    }

    override fun quiet(): Boolean = notifications.currentInterruptionFilter.let {
        it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    override fun volume(sound: String): Int {
        val stream = when (sound) {
            "ring" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "call" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }
        return (audio.getStreamVolume(stream) * 100f / audio.getStreamMaxVolume(stream).coerceAtLeast(1)).roundToInt()
    }
}

/**
 * `setting.state { setting }`: whether a setting of `device.toggle`, the `torch` or `dnd` is on now, and for `ringer` how
 * the phone rings → `known`, `on`, `text` ("וויפי דלוק."), and `change` and `label` for a button that turns it over
 * ("תכבו את: וויפי"). What Android does not tell is `known: false`, and the text says that.
 */
class SettingState(
    private val states: SwitchStates,
    private val torchOn: () -> Boolean,
    private val sound: PhoneSound,
) : Builtin {
    override val id = "setting.state"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val setting = Args.string(args, "setting") ?: return BuiltinResult.fail("setting.state: missing setting")
        if (setting == "ringer") {
            val text = SoundStatus.RINGS[sound.ringer()] + if (sound.quiet()) ", ונא לא להפריע פועל." else "."
            return BuiltinResult(data = mapOf("known" to true, "text" to text))
        }
        val action = DeviceActions.ALL[setting]
        val name = action?.label ?: NAMES[setting] ?: return BuiltinResult.fail("setting.state: unknown '$setting'")
        val on = when (setting) {
            "torch" -> torchOn()
            "dnd" -> sound.quiet()
            else -> states.isOn(setting)
        } ?: return BuiltinResult(
            data = mapOf("known" to false, "text" to "$name: אנדרואיד לא אומר לי אם זה דלוק. אפשר לראות בהגדרות."),
        )
        val state = (if (on) "דלוק" else "כבוי") + if (action?.plural == true) "ים" else ""
        return BuiltinResult(
            data = mapOf(
                "known" to true,
                "on" to on,
                "text" to "$name $state.",
                "label" to if (on) "לכבות" else "להדליק",
                "change" to (if (on) "לכבות " else "להדליק ") + name,
            ),
        )
    }

    private companion object {
        val NAMES = mapOf("torch" to "הפנס", "dnd" to "נא לא להפריע", "hotspot" to "נקודה חמה")
    }
}

/**
 * `sound.status { sound? }`: how loud a sound is (`media`, `ring`, `alarm`, `call`), or without one how the phone rings
 * and the first three → `mode`, `level` (of the one that was asked for), `text`.
 */
class SoundStatus(private val sound: PhoneSound) : Builtin {
    override val id = "sound.status"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val mode = sound.ringer()
        val asked = Args.string(args, "sound")
        if (asked != null) {
            val name = NAMES[asked] ?: return BuiltinResult.fail("sound.status: unknown sound '$asked'")
            val level = sound.volume(asked)
            val silent = if (asked == "ring" && mode != "normal") " ${RINGS[mode]}." else ""
            return BuiltinResult(
                data = mapOf("mode" to mode, "level" to level, "text" to "עוצמת $name $level%.$silent"),
            )
        }
        val levels = listOf("media", "ring", "alarm").joinToString(", ") { "${NAMES[it]} ${sound.volume(it)}%" }
        return BuiltinResult(data = mapOf("mode" to mode, "text" to "${RINGS[mode]}. העוצמות: $levels."))
    }

    companion object {
        internal val RINGS = mapOf(
            "silent" to "הטלפון על שקט",
            "vibrate" to "הטלפון על רטט",
            "normal" to "הטלפון על צלצול",
        )
        private val NAMES =
            mapOf("media" to "המוזיקה", "ring" to "הצלצול", "alarm" to "השעון המעורר", "call" to "השיחה")
    }
}
