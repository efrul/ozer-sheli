package io.github.efrul.ozersheli.automations

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import io.github.efrul.ozersheli.builtins.PhoneEvents

/**
 * Which app is in front, for the automations that wait for one (`trigger.app`), told by the usage events that
 * [PhoneEventWatcher] asks for every moment while the screen is on: Android tells nobody when an app opens.
 */
internal class AppInFront(private val own: String) {
    private var app: String? = null

    /**
     * [packageName] came to the front: the events of the app that was there and of the one that is. What comes over an
     * app for a moment (the assistant, a permission dialog) does not close it, and the first app seen is where the
     * changes start from.
     */
    fun changed(packageName: String): List<Map<String, Any?>> {
        if (packageName == own || packageName in OVER) return emptyList()
        val before = app
        if (packageName == before) return emptyList()
        app = packageName
        if (before == null) return emptyList()
        return listOf(event(before, PhoneEvents.CLOSED), event(packageName, PhoneEvents.OPENED))
    }

    private fun event(packageName: String, state: String) =
        mapOf("watch" to PhoneEvents.APP, "app" to packageName, "state" to state)

    companion object {
        /** How often to ask, while the screen is on. */
        const val EVERY_MS = 2_000L

        private val OVER = setOf(
            "android",
            "com.android.systemui",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
        )

        /** How far back [now] looks: an app may stay in front for a whole film. */
        private const val LONG_MS = 4 * 60 * 60_000L

        /** The app that is in front at [at], or that is under the assistant then; null when none came to the front lately. */
        fun now(context: Context, at: Long): String? =
            opened(context, at - LONG_MS, at).lastOrNull { it != context.packageName && it !in OVER }

        /** The apps that came to the front between [from] and [to], in order; none without usage access. */
        fun opened(context: Context, from: Long, to: Long): List<String> {
            val usage = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
            val events = try {
                usage.queryEvents(from, to) ?: return emptyList()
            } catch (_: SecurityException) {
                return emptyList()
            }
            val event = UsageEvents.Event()
            return buildList {
                while (events.getNextEvent(event)) {
                    // ACTIVITY_RESUMED of Android 10 has the same value.
                    @Suppress("DEPRECATION")
                    if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) event.packageName?.let(::add)
                }
            }
        }
    }
}
