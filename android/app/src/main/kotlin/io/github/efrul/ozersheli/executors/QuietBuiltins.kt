package io.github.efrul.ozersheli.executors

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.Restore
import io.github.efrul.ozersheli.platform.Screens
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The error of a builtin that needs a special access the user has not given ([askAccess]). */
const val NO_ACCESS = "no access"

/** Of [askAccess], in an automation: where its screen is. */
private const val ACCESS_BY_TAP = "הכנתי התראה: נגיעה בה פותחת את המסך שבו מאשרים."

/**
 * Opens [access], the settings screen that gives what a builtin lacks, and fails with [NO_ACCESS]. The packs' `he.fail`
 * say that the screen was opened, and it is said only when it was: an automation leaves it in a notification
 * ([Screens]), and with no notifications, or no such screen, only what is [lacking] is told.
 */
internal suspend fun Screens.askAccess(access: Intent, lacking: String): BuiltinResult {
    val opened = try {
        open(access)
    } catch (_: ActivityNotFoundException) {
        Screens.Opened.NO
    } catch (_: SecurityException) {
        Screens.Opened.NO
    }
    val say = when (opened) {
        Screens.Opened.NOW -> null
        Screens.Opened.BY_TAP -> "$lacking $ACCESS_BY_TAP"
        Screens.Opened.NO -> lacking
    }
    return BuiltinResult.fail(NO_ACCESS).copy(say = say)
}

/** [askAccess] for "modify system settings" (`WRITE_SETTINGS`). */
internal suspend fun Screens.askWriteSettings(context: Context): BuiltinResult = askAccess(
    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + context.packageName)),
    lacking = "חסר לי אישור לשנות את הגדרות המערכת.",
)

/** Do Not Disturb access (`ACCESS_NOTIFICATION_POLICY`), which the user grants in a settings screen. */
private fun Context.hasPolicyAccess(): Boolean =
    getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true

private suspend fun Screens.askPolicyAccess(): BuiltinResult = askAccess(
    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
    lacking = "חסרה לי גישה ל„נא לא להפריע”.",
)

/**
 * `ringer.set`: `mode` (`silent`, `vibrate`, `normal`) → `mode`, `text` ("העברתי את הטלפון לרטט"). Undo restores the previous mode. Silent, and leaving
 * silent, need Do Not Disturb access on Android 7+; without it the builtin opens that screen and fails with
 * [NO_ACCESS] (docs/platform/assistant.md §4.2).
 */
class RingerSet(private val context: Context, private val screens: Screens = Screens(context)) : Builtin {
    override val id = "ringer.set"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val audio = this.context.getSystemService(AudioManager::class.java) ?: return BuiltinResult.fail("no audio")
        val mode = when (Args.string(args, "mode")?.lowercase()) {
            "silent", null -> AudioManager.RINGER_MODE_SILENT
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            "normal", "ring", "sound" -> AudioManager.RINGER_MODE_NORMAL
            else -> return BuiltinResult.fail("bad mode")
        }
        val text = "העברתי את הטלפון ל" + when (mode) {
            AudioManager.RINGER_MODE_SILENT -> "שקט."
            AudioManager.RINGER_MODE_VIBRATE -> "רטט."
            else -> "צלצול."
        }
        val data = mapOf("mode" to name(mode), "text" to text)
        if (context.dryRun) return BuiltinResult(data = data)
        val before = audio.ringerMode
        // Putting it back when an automation ends, but it was changed by hand since: it stays as it is.
        if (Args.string(args, RESTORE_FROM)?.let { it != name(before) } == true) return BuiltinResult(data = data)
        val touchesSilent = mode == AudioManager.RINGER_MODE_SILENT || before == AudioManager.RINGER_MODE_SILENT
        if (touchesSilent && !this.context.hasPolicyAccess()) {
            return screens.askPolicyAccess()
        }
        return try {
            audio.ringerMode = mode
            BuiltinResult(
                data = data,
                undo = { runCatching { audio.ringerMode = before } },
                restore = Restore(id, mapOf("mode" to name(before), RESTORE_FROM to name(mode))),
            )
        } catch (e: SecurityException) {
            screens.askPolicyAccess()
        }
    }

    private fun name(mode: Int) = when (mode) {
        AudioManager.RINGER_MODE_SILENT -> "silent"
        AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
        else -> "normal"
    }
}

/**
 * `dnd.set`: `state` (`on`, `off`, `toggle`; default `on`) → `state`, `text` ("הפעלתי נא לא להפריע."). On is the user's own priority rules
 * (`INTERRUPTION_FILTER_PRIORITY`), off lets everything through. Undo restores the previous filter. Needs Do Not
 * Disturb access; without it the builtin opens that screen and fails with [NO_ACCESS].
 */
class DndSet(private val context: Context, private val screens: Screens = Screens(context)) : Builtin {
    override val id = "dnd.set"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val manager = this.context.getSystemService(NotificationManager::class.java)
            ?: return BuiltinResult.fail("no notification manager")
        val before = manager.currentInterruptionFilter
        val wasOn = before != NotificationManager.INTERRUPTION_FILTER_ALL &&
            before != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        val on = when (Args.string(args, "state")?.lowercase()) {
            null, "on", "true" -> true
            "off", "false" -> false
            "toggle" -> !wasOn
            else -> return BuiltinResult.fail("bad state")
        }
        val text = if (on) "הפעלתי נא לא להפריע." else "כיביתי את נא לא להפריע."
        val data = mapOf("state" to if (on) "on" else "off", "text" to text)
        if (context.dryRun) return BuiltinResult(data = data)
        if (Args.string(args, RESTORE_FROM)?.let { it != state(wasOn) } == true) return BuiltinResult(data = data)
        if (!manager.isNotificationPolicyAccessGranted) {
            return screens.askPolicyAccess()
        }
        val filter = if (on) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY
        } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
        return try {
            manager.setInterruptionFilter(filter)
            BuiltinResult(
                data = data,
                undo = { runCatching { manager.setInterruptionFilter(before) } },
                restore = Restore(id, mapOf("state" to state(wasOn), RESTORE_FROM to state(on))),
            )
        } catch (e: SecurityException) {
            screens.askPolicyAccess()
        }
    }

    private fun state(on: Boolean) = if (on) "on" else "off"
}

/** Of a [Restore]: what the step set. What is otherwise by now was changed by hand, and is not put back. */
private const val RESTORE_FROM = "from"

/**
 * The brightness slider of Android 9+ is not linear: the system maps the slider's position to the setting through a
 * gamma (HLG) curve. "בהירות 50" means the slider in the middle, so [BrightnessSet] converts with the same curve.
 * Positions and levels are fractions, 0 to 1.
 */
object BrightnessCurve {
    private const val R = 0.5
    private const val A = 0.17883277
    private const val B = 0.28466892
    private const val C = 0.55991073

    /** The setting's level (0–1 between the minimum and the maximum) for a slider [position]. */
    fun levelOf(position: Double): Double {
        val g = position.coerceIn(0.0, 1.0)
        val ret = if (g <= R) (g / R) * (g / R) else exp((g - C) / A) + B
        return (ret / 12.0).coerceIn(0.0, 1.0)
    }

    /** The slider position that shows [level]: the inverse of [levelOf]. */
    fun positionOf(level: Double): Double {
        val v = level.coerceIn(0.0, 1.0) * 12.0
        val ret = if (v <= 1.0) R * sqrt(v) else A * ln(v - B) + C
        return ret.coerceIn(0.0, 1.0)
    }
}

/**
 * `brightness.set`: `level` (0–100, the slider's position), or `direction` (`up`, `down`: `by` so many points, or `steps`
 * of 15 points, one of them by default; `auto`: adaptive brightness) → `level`, `auto`, `text` ("הבהירות עכשיו 50%.").
 * Setting a level turns adaptive brightness off; undo restores both. Needs "modify system settings" (`WRITE_SETTINGS`); without it the builtin opens that screen and fails with [NO_ACCESS].
 */
class BrightnessSet(
    private val context: Context,
    private val screens: Screens = Screens(context),
    private val canWrite: (Context) -> Boolean = { Settings.System.canWrite(it) },
) : Builtin {
    override val id = "brightness.set"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val resolver = this.context.contentResolver
        val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, MAX)
        val mode = Settings.System.getInt(
            resolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        )
        val position = (BrightnessCurve.positionOf(fraction(current)) * 100).roundToInt()
        val direction = Args.string(args, "direction")?.lowercase()
        val by = Args.double(args, "by")?.roundToInt() ?: (STEP * (Args.int(args, "steps") ?: 1).coerceAtLeast(1))
        val target: Int? = when {
            direction == "auto" -> null

            direction == "up" -> (position + by).coerceIn(0, 100)

            direction == "down" -> (position - by).coerceIn(0, 100)

            direction != null -> return BuiltinResult.fail("bad direction")

            else -> Args.double(args, "level")?.coerceIn(0.0, 100.0)?.roundToInt()
                ?: return BuiltinResult.fail("missing level")
        }
        val text = if (target == null) "הפעלתי בהירות אוטומטית." else "הבהירות עכשיו $target%."
        val data = mapOf("level" to (target ?: position), "auto" to (target == null), "text" to text)
        if (context.dryRun) return BuiltinResult(data = data)
        if (!canWrite(this.context)) {
            return screens.askWriteSettings(this.context)
        }
        return try {
            if (target == null) {
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
                )
            } else {
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                )
                Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, valueOf(target))
            }
            BuiltinResult(
                data = data,
                undo = {
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, mode)
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, current)
                },
                restore = Restore(
                    id,
                    if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) {
                        mapOf("direction" to "auto")
                    } else {
                        mapOf("level" to position)
                    },
                ),
            )
        } catch (e: SecurityException) {
            screens.askWriteSettings(this.context)
        }
    }

    private fun fraction(value: Int) = (value - MIN).toDouble() / (MAX - MIN)

    /** The `SCREEN_BRIGHTNESS` value (1–255) for a slider position of [percent]. */
    private fun valueOf(percent: Int) = (MIN + BrightnessCurve.levelOf(percent / 100.0) * (MAX - MIN)).roundToInt()

    private companion object {
        const val MIN = 1
        const val MAX = 255
        const val STEP = 15
    }
}
