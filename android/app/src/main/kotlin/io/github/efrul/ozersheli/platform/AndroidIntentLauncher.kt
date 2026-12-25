package io.github.efrul.ozersheli.platform

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import io.github.efrul.ozersheli.engine.ExtraValue
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.IntentTarget
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Runs `run.intent` tools (docs/skills-system/android-intents.md): builds an [Intent] with typed extras and named
 * flags, checks that something handles it, and starts it, a screen through [screens]. No handler →
 * [LaunchResult.NoHandler], so the engine can try the tool's `fallback`.
 */
class AndroidIntentLauncher(private val context: Context, private val screens: Screens = Screens(context)) :
    IntentLauncher {
    override suspend fun launch(intent: ResolvedIntent): LaunchResult = withContext(Dispatchers.Main.immediate) {
        val android = runCatching { toAndroidIntent(intent, context.packageName) }.getOrElse {
            return@withContext LaunchResult.Failed("bad intent: ${it.message}")
        }
        try {
            when (intent.target) {
                IntentTarget.ACTIVITY -> {
                    nameHomeScreen(android)
                    if (!canHandle(android)) return@withContext LaunchResult.NoHandler
                    when (screens.open(android)) {
                        Screens.Opened.NOW -> Unit
                        Screens.Opened.BY_TAP -> return@withContext LaunchResult.Waiting
                        Screens.Opened.NO -> return@withContext LaunchResult.Failed(Screens.NO_NOTIFICATIONS)
                    }
                }

                IntentTarget.BROADCAST -> context.sendBroadcast(android)

                IntentTarget.SERVICE -> {
                    if (context.packageManager.resolveService(android, 0) == null) {
                        return@withContext LaunchResult.NoHandler
                    }
                    context.startService(android)
                }
            }
            LaunchResult.Launched
        } catch (e: ActivityNotFoundException) {
            LaunchResult.NoHandler
        } catch (e: SecurityException) {
            LaunchResult.Failed("permission: ${e.message}")
        } catch (e: IllegalStateException) {
            LaunchResult.Failed(e.message ?: "illegal state")
        }
    }

    /** The check that [launch] does before it starts one: what it would not find is not offered. */
    override fun handles(intent: ResolvedIntent): Boolean {
        val android = runCatching { toAndroidIntent(intent, context.packageName) }.getOrNull() ?: return false
        return when (intent.target) {
            IntentTarget.ACTIVITY -> {
                nameHomeScreen(android)
                canHandle(android)
            }

            // Android does not say who listens to a broadcast, so only an app that is named can be missing.
            IntentTarget.BROADCAST -> android.`package`?.let(::isInstalled) ?: true

            IntentTarget.SERVICE -> context.packageManager.resolveService(android, 0) != null
        }
    }

    private fun isInstalled(packageName: String): Boolean =
        runCatching { context.packageManager.getPackageInfo(packageName, 0) }.isSuccess

    /**
     * Names the screen in an intent that asks for the home screen of an app (MAIN and LAUNCHER, with its package).
     * Android starts only screens that declare DEFAULT when the intent does not name one, and home screens do not.
     */
    private fun nameHomeScreen(intent: Intent) {
        val app = intent.`package` ?: return
        val home = intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        if (!home || intent.component != null) return
        intent.component = context.packageManager.getLaunchIntentForPackage(app)?.component
    }

    private fun canHandle(intent: Intent): Boolean =
        context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null ||
            intent.resolveActivity(context.packageManager) != null

    companion object {
        /** Flag names that packs may use, short ("NEW_TASK") or full ("FLAG_ACTIVITY_NEW_TASK"). */
        private val FLAGS: Map<String, Int> = mapOf(
            "NEW_TASK" to Intent.FLAG_ACTIVITY_NEW_TASK,
            "CLEAR_TOP" to Intent.FLAG_ACTIVITY_CLEAR_TOP,
            "SINGLE_TOP" to Intent.FLAG_ACTIVITY_SINGLE_TOP,
            "NO_HISTORY" to Intent.FLAG_ACTIVITY_NO_HISTORY,
            "CLEAR_TASK" to Intent.FLAG_ACTIVITY_CLEAR_TASK,
            "EXCLUDE_FROM_RECENTS" to Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
            "MULTIPLE_TASK" to Intent.FLAG_ACTIVITY_MULTIPLE_TASK,
            "NEW_DOCUMENT" to Intent.FLAG_ACTIVITY_NEW_DOCUMENT,
            "REORDER_TO_FRONT" to Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
            "NO_ANIMATION" to Intent.FLAG_ACTIVITY_NO_ANIMATION,
            "GRANT_READ_URI_PERMISSION" to Intent.FLAG_GRANT_READ_URI_PERMISSION,
            "GRANT_WRITE_URI_PERMISSION" to Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            "INCLUDE_STOPPED_PACKAGES" to Intent.FLAG_INCLUDE_STOPPED_PACKAGES,
            "RECEIVER_FOREGROUND" to Intent.FLAG_RECEIVER_FOREGROUND,
        )

        fun flagValue(name: String): Int? {
            val key = name.trim().uppercase()
            return FLAGS[key]
                ?: FLAGS[key.removePrefix("FLAG_ACTIVITY_")]
                ?: FLAGS[key.removePrefix("FLAG_")]
        }

        /** How the packs name this app, to open its screens. */
        private const val APP = "io.github.efrul.ozersheli"

        /**
         * Converts a rendered pack intent into an Android [Intent]. Unknown flag names are an error. [self] is the id
         * of the app that runs, which an APK that installs beside the app in use has of its own (docs/dev/release.md
         * §7): what the packs open in the assistant opens there, and not in the app beside it.
         */
        fun toAndroidIntent(spec: ResolvedIntent, self: String = APP): Intent {
            val intent = Intent(spec.action)
            val data = spec.data?.takeIf { it.isNotBlank() }?.let(Uri::parse)
            val type = spec.type?.takeIf { it.isNotBlank() }
            when {
                data != null && type != null -> intent.setDataAndType(data, type)
                data != null -> intent.data = data
                type != null -> intent.type = type
            }
            spec.packageName?.takeIf { it.isNotBlank() }?.let { intent.setPackage(if (it == APP) self else it) }
            if (intent.`package` == self) intent.putExtra(WidgetIntents.EXTRA_ASKED, true)
            // An explicit component reaches a screen whose filter does not declare the action (pack-format.md §5.3).
            spec.component?.let(ComponentName::unflattenFromString)?.let { intent.component = it }
            spec.categories.forEach { intent.addCategory(it) }
            spec.extras.forEach { (key, value) ->
                when (value) {
                    is ExtraValue.Str -> intent.putExtra(key, value.value)
                    is ExtraValue.IntV -> intent.putExtra(key, value.value)
                    is ExtraValue.LongV -> intent.putExtra(key, value.value)
                    is ExtraValue.Bool -> intent.putExtra(key, value.value)
                    is ExtraValue.DoubleV -> intent.putExtra(key, value.value)
                    is ExtraValue.StrList -> intent.putStringArrayListExtra(key, ArrayList(value.value))
                    is ExtraValue.IntList -> intent.putIntegerArrayListExtra(key, ArrayList(value.value))
                }
            }
            var flags = 0
            spec.flags.forEach { name ->
                flags = flags or (flagValue(name) ?: throw IllegalArgumentException("unknown flag $name"))
            }
            if (spec.target == IntentTarget.ACTIVITY) {
                // Started from the assistant window or a service: always a new task.
                flags = flags or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            intent.addFlags(flags)
            return intent
        }
    }
}
