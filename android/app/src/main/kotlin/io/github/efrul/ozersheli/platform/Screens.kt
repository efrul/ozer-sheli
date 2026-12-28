package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.Activity
import android.app.ActivityOptions
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** What runs now runs with nobody looking at the assistant: an automation, called [title] ("כשמתחברים לרכב"). */
class Unattended(val title: String) : AbstractCoroutineContextElement(Unattended) {
    companion object Key : CoroutineContext.Key<Unattended>
}

/**
 * Opens the screens of other apps and of the phone's settings for the tools. Since Android 10 the system drops, without
 * a word, a screen that an app opens while none of its own is seen, unless the app is the default assistant or may show
 * over other apps ([always]). So what an automation opens ([Unattended]) then waits in a notification, and a tap on it
 * opens the screen (docs/platform/automation.md §9).
 */
class Screens(private val context: Context, private val capabilities: CapabilityChecker = CapabilityChecker(context)) {
    enum class Opened {
        /** The screen was started. */
        NOW,

        /** A notification waits for a tap. */
        BY_TAP,

        /** Neither: the screen may not come up by itself, and notifications are off. */
        NO,
    }

    /** How many of the app's own screens are seen now. */
    @Volatile
    private var seen = 0

    /** Keeps count of the screens of [app] that are seen, from its start on. */
    fun follow(app: Application) = app.registerActivityLifecycleCallbacks(
        object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                seen++
            }

            override fun onActivityStopped(activity: Activity) {
                seen--
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit

            override fun onActivityResumed(activity: Activity) = Unit

            override fun onActivityPaused(activity: Activity) = Unit

            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit

            override fun onActivityDestroyed(activity: Activity) = Unit
        },
    )

    /** Whether a screen of the app itself is seen now, the assistant's window too. */
    fun ownInSight(): Boolean = seen > 0

    /** Whether a screen comes up also while nothing of the assistant is seen. */
    fun always(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        Settings.canDrawOverlays(context) || capabilities.isDefaultAssistant()

    /**
     * Opens the screen of [intent], or leaves it waiting in a notification, as [label] or else by the screen's own name.
     * Throws what [Context.startActivity] does: no app has such a screen, or it is not for others to open.
     */
    suspend fun open(intent: Intent, label: String? = null): Opened {
        val unattended = currentCoroutineContext()[Unattended]
        val screen = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (unattended == null || seen > 0 || always()) {
            withContext(Dispatchers.Main.immediate) { context.startActivity(screen) }
            return Opened.NOW
        }
        if (!capabilities.canPostNotifications()) return Opened.NO
        val found = context.packageManager.resolveActivity(screen, 0)
            ?: throw ActivityNotFoundException("no screen for $intent")
        val name = label?.ifBlank { null } ?: found.loadLabel(context.packageManager).toString()
        leaveWaiting(screen, name, unattended.title)
        return Opened.BY_TAP
    }

    /** Shows a question of Android's own ([sender]), such as whether a photo may go to the trash. */
    suspend fun ask(sender: IntentSender) = withContext(Dispatchers.Main.immediate) {
        // Since Android 14 the one who sends it says that it may come up, as its maker, the system, is not in sight.
        val options = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            null
        } else {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        }
        context.startIntentSender(sender, null, 0, 0, 0, options)
    }

    /** [open] for a builtin, which answers with [data]. */
    suspend fun open(intent: Intent, label: String?, data: Map<String, Any?>): BuiltinResult =
        when (open(intent, label)) {
            Opened.NOW -> BuiltinResult(data = data)
            Opened.BY_TAP -> BuiltinResult(data = data, waiting = true)
            Opened.NO -> BuiltinResult.fail(NO_NOTIFICATIONS)
        }

    private fun leaveWaiting(screen: Intent, name: String, title: String) {
        val id = name.hashCode()
        val tap = PendingIntent.getActivity(
            context,
            id,
            screen,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = listOf(context.getString(R.string.screen_waits_tap), title).filter { it.isNotBlank() }
            .joinToString(" · ")
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_automation)
            .setContentTitle(name)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(WAIT_MS)
            .setContentIntent(tap)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(TAG, id, notification)
        } catch (_: SecurityException) {
            // The permission was taken away since it was checked.
        }
    }

    companion object {
        const val CHANNEL = "screens"
        private const val TAG = "screen"

        /** A screen is of use when its automation runs, and not hours later. */
        private const val WAIT_MS = 30 * 60_000L

        /** The failure of a screen that can neither come up nor wait in a notification. */
        val NO_NOTIFICATIONS = MissingAccess.reason(Manifest.permission.POST_NOTIFICATIONS)

        fun createChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL,
                context.getString(R.string.channel_screens),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.channel_screens_description)
                // It comes over what is on the screen, and that is enough: the phone is in use, or in a holder.
                setSound(null, null)
            }
            manager.createNotificationChannel(channel)
        }
    }
}
