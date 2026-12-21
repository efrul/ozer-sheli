package io.github.efrul.ozersheli.assist

import android.os.SystemClock
import io.github.efrul.ozersheli.engine.Request

/**
 * Asks for the permission that a result card's button names ([ResultAction.permission]), and says what to do with the
 * system's answer: run the request again once the permission is granted, or open the app's settings when the system
 * answered by itself, without its dialog, because the permission was refused for good ("don't ask again"). Then the
 * only place to allow it is the app's settings. A refusal in the dialog leaves the card as it is.
 */
class AccessPrompt(private val clock: () -> Long = SystemClock::elapsedRealtime) {
    enum class Next { RERUN, SETTINGS, NOTHING }

    private var asked: String? = null
    private var askedAt = 0L

    /** Asks for [permission] through [launch], the host's permission launcher. */
    fun ask(permission: String, launch: (String) -> Unit) {
        asked = permission
        askedAt = clock()
        launch(permission)
    }

    /**
     * What follows the system's answer to the last [ask]. [showRationale] is the activity's
     * `shouldShowRequestPermissionRationale`, which is false both before the first refusal and after the last one; an
     * answer faster than anyone could tap tells the two apart.
     */
    fun onResult(granted: Boolean, showRationale: (String) -> Boolean): Next {
        val permission = asked ?: return Next.NOTHING
        asked = null
        return when {
            granted -> Next.RERUN
            clock() - askedAt < NO_DIALOG_MS && !showRationale(permission) -> Next.SETTINGS
            else -> Next.NOTHING
        }
    }

    companion object {
        /** No one taps "Don't allow" this fast after the dialog opens: the system answered without showing it. */
        const val NO_DIALOG_MS = 600L
    }
}

/**
 * A permission to ask for, and the request that needs it, which the assistant window (`AssistantSession`) hands to
 * [AssistActivity]: the window cannot ask for a permission, the activity can. Without a permission, the request waits
 * for the phone to be unlocked ([ResultAction.UNLOCK]), which also takes an activity. Both stay in the process, and the
 * intent carries only the mode ([AssistActivity.MODE_GRANT]): the activity is exported, and request text in an intent
 * would let any app run a request, as the suggestion widget sends only an id (`WidgetIntents.MODE_RUN`).
 */
object AccessHandoff {
    private const val TTL_MS = 60_000L

    class Pending(val permission: String?, val request: Request, internal val at: Long)

    private var pending: Pending? = null

    @Synchronized
    fun put(permission: String?, request: Request, now: Long = SystemClock.elapsedRealtime()) {
        pending = Pending(permission, request, now)
    }

    /** What was handed over in the last minute, once. */
    @Synchronized
    fun take(now: Long = SystemClock.elapsedRealtime()): Pending? {
        val p = pending ?: return null
        pending = null
        return p.takeIf { now - it.at in 0..TTL_MS }
    }
}
