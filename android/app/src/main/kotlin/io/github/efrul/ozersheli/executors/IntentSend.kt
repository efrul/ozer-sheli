package io.github.efrul.ozersheli.executors

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.ToolInvoker
import io.github.efrul.ozersheli.platform.IntentText
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.Screens

/**
 * `intent.send`: `uri`, an intent as [IntentText] writes it, `how` it goes ([SCREEN], the default, [BROADCAST] or
 * [SERVICE]), and `label`, what it is called → `label`, `text` ("פתחתי: אמא (וואטסאפ)."). It is a shortcut or a screen
 * of another app that the user picked for a step, or an intent they wrote by hand.
 *
 * What it opens is asked for as another app would: a part of the assistant that is not for others stays closed, so an
 * intent that came from another app cannot reach it through here.
 */
class IntentSend(private val context: Context, private val screens: Screens = Screens(context)) : Builtin {
    override val id = "intent.send"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val intent = Args.string(args, "uri")?.let(IntentText::read) ?: return BuiltinResult.fail("bad intent")
        val how = Args.string(args, "how") ?: SCREEN
        val label = Args.string(args, "label") ?: name(intent, how)
        val text = when (how) {
            SCREEN -> "פתחתי: $label."
            BROADCAST -> "שלחתי שידור: $label."
            SERVICE -> "הפעלתי שירות: $label."
            else -> return BuiltinResult.fail("bad how")
        }
        if (isOurs(intent, how)) return BuiltinResult.fail("not for others")
        val data = mapOf("label" to label, "text" to text)
        if (context.dryRun) return BuiltinResult(data = data)
        return try {
            when (how) {
                SCREEN -> screens.open(intent, label, data)

                BROADCAST -> {
                    this.context.sendBroadcast(intent)
                    BuiltinResult(data = data)
                }

                else -> if (start(intent)) BuiltinResult(data = data) else BuiltinResult.fail(ToolInvoker.NO_HANDLER)
            }
        } catch (_: ActivityNotFoundException) {
            BuiltinResult.fail(ToolInvoker.NO_HANDLER)
        } catch (e: SecurityException) {
            val call = intent.action == Intent.ACTION_CALL
            BuiltinResult.fail(
                if (call) MissingAccess.reason(Manifest.permission.CALL_PHONE) else "closed: ${e.message}",
            )
        } catch (e: IllegalArgumentException) {
            // A service has to be named, by its app at least.
            BuiltinResult.fail("bad intent: ${e.message}")
        }
    }

    /** Starts the service; false when there is none. One that may not start in the background may in the foreground. */
    private fun start(intent: Intent): Boolean = try {
        context.startService(intent)
    } catch (_: IllegalStateException) {
        context.startForegroundService(intent)
    } != null

    private fun isOurs(intent: Intent, how: String): Boolean {
        val own = context.packageName
        if (how != SCREEN) return own == (intent.component?.packageName ?: intent.`package`)
        val screen = context.packageManager.resolveActivity(intent, 0)?.activityInfo ?: return false
        return screen.packageName == own && !screen.exported
    }

    /** The name of the screen that [intent] opens, or else its action. */
    private fun name(intent: Intent, how: String): String {
        val packages = context.packageManager
        val screen = if (how == SCREEN) packages.resolveActivity(intent, 0) else null
        return screen?.loadLabel(packages)?.toString()?.ifBlank { null } ?: intent.action ?: "המסך"
    }

    companion object {
        const val SCREEN = "screen"
        const val BROADCAST = "broadcast"
        const val SERVICE = "service"
    }
}
