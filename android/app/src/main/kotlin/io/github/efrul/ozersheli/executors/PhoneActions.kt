package io.github.efrul.ozersheli.executors

import android.Manifest
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Display
import android.view.Surface
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.automations.AutomationNotifications
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Restore
import io.github.efrul.ozersheli.platform.CapabilityChecker
import io.github.efrul.ozersheli.platform.Screens
import kotlin.math.roundToInt

/*
 * Small things a step of an automation does to the phone (docs/research/macrodroid.md §4): a buzz, a notification with
 * the user's own words, the clipboard, the rotation and how long the screen stays on.
 */

/** `phone.vibrate {}`: three short buzzes, as a notification does, also from the background and in silent mode. */
class PhoneVibrate(private val context: Context) : Builtin {
    override val id = "phone.vibrate"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val vibrator = this.context.getSystemService(Vibrator::class.java)?.takeIf { it.hasVibrator() }
            ?: return BuiltinResult.fail("no vibrator")
        if (context.dryRun) return BuiltinResult()
        val effect = VibrationEffect.createWaveform(BUZZES, -1)
        // From the background Android vibrates only for what alerts the user.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
        return BuiltinResult()
    }

    private companion object {
        /** Milliseconds of rest and of buzz, by turns. */
        val BUZZES = longArrayOf(0, 300, 200, 300, 200, 300)
    }
}

/**
 * `notify.show { text }` → `text`: a notification that says `text`, with a sound, on a channel of its own. Each text has
 * one notification: the same again takes its place. Fails with "permission <name>" when notifications are not allowed.
 */
class NotifyShow(private val context: Context) : Builtin {
    override val id = "notify.show"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = Args.string(args, "text") ?: return BuiltinResult.fail("missing text")
        val data = mapOf("text" to text)
        if (context.dryRun) return BuiltinResult(data = data)
        val app = this.context
        // The permission is only a name before Android 13, where it counts as granted.
        if (!CapabilityChecker(app).hasPermission(PERMISSION)) return BuiltinResult.fail("permission $PERMISSION")
        val open = PendingIntent.getActivity(
            app,
            0,
            Intent(app, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(app, AutomationNotifications.MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_automation)
            .setContentTitle(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        val manager = NotificationManagerCompat.from(app)
        return try {
            manager.notify(TAG, text.hashCode(), notification)
            BuiltinResult(data = data, undo = { manager.cancel(TAG, text.hashCode()) })
        } catch (_: SecurityException) {
            BuiltinResult.fail("permission $PERMISSION")
        }
    }

    private companion object {
        const val TAG = "notify"
        const val PERMISSION = Manifest.permission.POST_NOTIFICATIONS
    }
}

/** `clipboard.copy { text }` → `text`: puts `text` on the clipboard. It may be written from the background too. */
class ClipboardCopy(private val context: Context) : Builtin {
    override val id = "clipboard.copy"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = Args.string(args, "text") ?: return BuiltinResult.fail("missing text")
        if (!context.dryRun) {
            val clipboard = this.context.getSystemService(ClipboardManager::class.java)
                ?: return BuiltinResult.fail("no clipboard")
            clipboard.setPrimaryClip(ClipData.newPlainText(null, text))
        }
        return BuiltinResult(data = mapOf("text" to text))
    }
}

/** Writes one of the system settings with [write], or fails with [NO_ACCESS] and its screen ([askWriteSettings]). */
private suspend fun Context.writeSettings(
    screens: Screens,
    canWrite: (Context) -> Boolean,
    write: () -> Unit,
    done: () -> BuiltinResult,
): BuiltinResult {
    if (!canWrite(this)) return screens.askWriteSettings(this)
    return try {
        write()
        done()
    } catch (_: SecurityException) {
        screens.askWriteSettings(this)
    }
}

/**
 * `rotation.set { state }` → `state`, `text`: whether the screen turns with the phone (`on`, the default) or stays as it
 * is (`off`). Undo and "בסיום" put back what was. Needs "modify system settings" (`WRITE_SETTINGS`), as `brightness.set`.
 */
class RotationSet(
    private val context: Context,
    private val screens: Screens = Screens(context),
    private val canWrite: (Context) -> Boolean = { Settings.System.canWrite(it) },
) : Builtin {
    override val id = "rotation.set"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val state = Args.string(args, "state")?.lowercase() ?: "on"
        if (state != "on" && state != "off") return BuiltinResult.fail("bad state")
        val name = Settings.System.ACCELEROMETER_ROTATION
        val text = if (state == "on") "המסך יסתובב עם הטלפון." else "נעלתי את הסיבוב של המסך."
        val data = mapOf("state" to state, "text" to text)
        if (context.dryRun) return BuiltinResult(data = data)
        val resolver = this.context.contentResolver
        val before = Settings.System.getInt(resolver, name, 1)
        val write: () -> Unit = { Settings.System.putInt(resolver, name, if (state == "on") 1 else 0) }
        return this.context.writeSettings(screens, canWrite, write) {
            BuiltinResult(
                data = data,
                undo = { Settings.System.putInt(resolver, name, before) },
                restore = Restore(id, mapOf("state" to if (before == 1) "on" else "off")),
            )
        }
    }
}

/**
 * `screen.turn { way? }` → `way`, `text`: turns the screen `wide` or `tall`, or without `way` to the other of the two,
 * and holds it so however the phone is held. An app that chose its own way keeps it. Undo puts back what was, and
 * `rotation.set` lets it turn with the phone again. Needs "modify system settings" (`WRITE_SETTINGS`).
 */
class ScreenTurn(
    private val context: Context,
    private val screens: Screens = Screens(context),
    private val canWrite: (Context) -> Boolean = { Settings.System.canWrite(it) },
    private val rotation: (Context) -> Int = {
        it.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: 0
    },
) : Builtin {
    override val id = "screen.turn"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val now = rotation(this.context)
        val wideNow = this.context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val way = Args.string(args, "way") ?: if (wideNow) "tall" else "wide"
        if (way != "wide" && way != "tall") return BuiltinResult.fail("screen.turn: unknown way '$way'")
        val text = if (way == "wide") "סובבתי את המסך לרוחב." else "סובבתי את המסך לאורך."
        val data = mapOf("way" to way, "text" to "$text הוא יישאר כך עד \"תפעילו סיבוב אוטומטי\".")
        if (context.dryRun) return BuiltinResult(data = data)
        // A tablet may be wide as it was made, so the turn is counted from how the screen is now.
        val turned = if ((way == "wide") ==
            wideNow
        ) {
            now
        } else if (now % 2 == 0) {
            Surface.ROTATION_90
        } else {
            Surface.ROTATION_0
        }
        val resolver = this.context.contentResolver
        val auto = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1)
        val before = Settings.System.getInt(resolver, Settings.System.USER_ROTATION, Surface.ROTATION_0)
        fun put(auto: Int, rotation: Int) {
            Settings.System.putInt(resolver, Settings.System.USER_ROTATION, rotation)
            Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, auto)
        }
        return this.context.writeSettings(screens, canWrite, { put(0, turned) }) {
            BuiltinResult(data = data, undo = { put(auto, before) })
        }
    }
}

/**
 * `screen.timeout { duration }` → `seconds`, `text`: how long the screen stays on when nobody touches it, from 15
 * seconds to half an hour. Undo and "בסיום" put back what was. Needs "modify system settings" (`WRITE_SETTINGS`).
 */
class ScreenTimeout(
    private val context: Context,
    private val screens: Screens = Screens(context),
    private val canWrite: (Context) -> Boolean = { Settings.System.canWrite(it) },
) : Builtin {
    override val id = "screen.timeout"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val asked = Args.double(args, "duration") ?: return BuiltinResult.fail("missing duration")
        val seconds = asked.toLong().coerceIn(SHORTEST, LONGEST)
        val name = Settings.System.SCREEN_OFF_TIMEOUT
        val text = "המסך ייכבה אחרי ${HebrewText.duration(seconds)} בלי נגיעה."
        val data = mapOf("seconds" to seconds, "text" to text)
        if (context.dryRun) return BuiltinResult(data = data)
        val resolver = this.context.contentResolver
        val before = Settings.System.getInt(resolver, name, DEFAULT_MS)
        val write: () -> Unit = { Settings.System.putInt(resolver, name, (seconds * 1000).toInt()) }
        return this.context.writeSettings(screens, canWrite, write) {
            BuiltinResult(
                data = data,
                undo = { Settings.System.putInt(resolver, name, before) },
                restore = Restore(id, mapOf("duration" to before / 1000L)),
            )
        }
    }

    private companion object {
        const val SHORTEST = 15L
        const val LONGEST = 1800L
        const val DEFAULT_MS = 30_000
    }
}

/**
 * `text.size { change }` → `percent`, `text`: the size of the text everywhere on the phone, one step `bigger` or
 * `smaller`, or `normal`. At the biggest and the smallest it says so. Undo puts back what was. Needs "modify system
 * settings" (`WRITE_SETTINGS`).
 */
class TextSize(
    private val context: Context,
    private val screens: Screens = Screens(context),
    private val canWrite: (Context) -> Boolean = { Settings.System.canWrite(it) },
) : Builtin {
    override val id = "text.size"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val resolver = this.context.contentResolver
        val before = Settings.System.getFloat(resolver, Settings.System.FONT_SCALE, 1f)
        val change = Args.string(args, "change")
        val scale = when (change) {
            "bigger" -> SIZES.firstOrNull { it > before + CLOSE }
            "smaller" -> SIZES.lastOrNull { it < before - CLOSE }
            "normal" -> 1f
            else -> return BuiltinResult.fail("text.size: unknown change '$change'")
        }
        val percent = ((scale ?: before) * 100).roundToInt()
        val text = when {
            scale == null && change == "bigger" -> "הטקסט כבר בגודל הכי גדול."
            scale == null -> "הטקסט כבר בגודל הכי קטן."
            change == "bigger" -> "הגדלתי את הטקסט בטלפון ל-$percent%."
            change == "smaller" -> "הקטנתי את הטקסט בטלפון ל-$percent%."
            else -> "החזרתי את הטקסט לגודל הרגיל."
        }
        val data = mapOf("percent" to percent, "text" to text)
        if (context.dryRun || scale == null) return BuiltinResult(data = data)
        fun put(size: Float) = Settings.System.putFloat(resolver, Settings.System.FONT_SCALE, size)
        return this.context.writeSettings(screens, canWrite, { put(scale) }) {
            BuiltinResult(data = data, undo = { put(before) })
        }
    }

    private companion object {
        /** The steps of Android's own slider since 14; the biggest ones of older phones are among them. */
        val SIZES = listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f)
        const val CLOSE = 0.01f
    }
}
