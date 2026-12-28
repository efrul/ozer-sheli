package io.github.efrul.ozersheli.platform

import android.app.Notification
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import java.time.Duration

/** A notification another app shows, as the assistant reads it. */
data class ActiveNotification(
    val key: String,
    val packageName: String,
    /** The app's name, as the launcher shows it. */
    val app: String,
    /** Usually who wrote, or the conversation. */
    val title: String?,
    val text: String?,
    val postedAt: Long,
    /** Whether it has an action that takes a written reply ([RemoteInput]). */
    val canReply: Boolean,
)

/** What a player is playing, from its media session. */
data class NowPlaying(
    val packageName: String,
    val app: String,
    val title: String?,
    val artist: String?,
    val playing: Boolean,
)

/**
 * The notifications and the players of the phone, through the assistant's notification listener: the phone's, or a
 * fake in tests. Every call is null or false when the user has not given the assistant notification access.
 */
interface NotificationSource {
    /** Whether the user gave the assistant notification access (a special access, in the system settings). */
    fun allowed(): Boolean

    /** The notifications on the phone now, newest first; null without access or while the listener is not bound. */
    fun active(): List<ActiveNotification>?

    /** Replies [text] through the notification's reply action; false when it has none or is gone. */
    fun reply(key: String, text: String): Boolean

    /** Dismisses what the user could swipe away, and tells how many there were; null without access. */
    fun clear(): Int? = null

    /** The players with a media session, the one playing first; null without access. */
    fun players(): List<NowPlaying>?

    /** Sends [command] (`play`, `pause`, `next`, `previous`, `stop`) to the player of [packageName]. */
    fun control(packageName: String, command: String): Boolean

    /**
     * Moves what the player of [packageName] plays by [by], back when it is negative, or with null to its beginning;
     * false when the player lets nobody do it.
     */
    fun seek(packageName: String, by: Duration?): Boolean = false
}

/**
 * The listener the system binds once the user gives notification access (docs/adr/0016-notification-listener.md).
 * It keeps nothing: the assistant reads the active notifications when a request asks for them, and while an automation
 * waits for a notification ([io.github.efrul.ozersheli.automations.PhoneEventWatcher]) hears of each new one.
 */
class OzerNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        current = this
        hearer?.connected(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn?.let { hearer?.posted(it) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn?.let { hearer?.removed(it) }
    }

    override fun onListenerDisconnected() {
        if (current === this) current = null
    }

    companion object {
        @Volatile
        internal var current: OzerNotificationListener? = null

        /** Who hears of new notifications; null while no automation waits for one. */
        @Volatile
        internal var hearer: Hearer? = null
            set(value) {
                field = value
                value?.let { hearer -> current?.let(hearer::connected) }
            }
    }

    /** Hears of new notifications, on the main thread. */
    internal interface Hearer {
        /** The listener is bound: what is on the phone now was there before. */
        fun connected(listener: NotificationListenerService)

        fun posted(sbn: StatusBarNotification)

        /** It is no longer on the phone. */
        fun removed(sbn: StatusBarNotification)
    }
}

/** [NotificationSource] on the phone, through [OzerNotificationListener]. */
class AndroidNotifications(private val context: Context) : NotificationSource {
    private val component = ComponentName(context, OzerNotificationListener::class.java)

    override fun allowed(): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    override fun active(): List<ActiveNotification>? {
        if (!allowed()) return null
        val listener = OzerNotificationListener.current ?: return rebind()
        val all = try {
            listener.activeNotifications.orEmpty()
        } catch (_: SecurityException) {
            return null
        }
        return all.mapNotNull(::read).sortedByDescending { it.postedAt }
    }

    /** The system binds the listener again after access was given; until then there is nothing to read. */
    private fun rebind(): List<ActiveNotification>? {
        runCatching { NotificationListenerService.requestRebind(component) }
        return null
    }

    private fun read(sbn: StatusBarNotification): ActiveNotification? {
        val notification = sbn.notification ?: return null
        val isSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        if (sbn.packageName == context.packageName || sbn.isOngoing || isSummary) return null
        val extras = notification.extras ?: Bundle.EMPTY
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
        val text = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            )
            ?.toString()?.trim()
        if (title.isNullOrEmpty() && text.isNullOrEmpty()) return null
        return ActiveNotification(
            key = sbn.key,
            packageName = sbn.packageName,
            app = label(sbn.packageName),
            title = title,
            text = text,
            postedAt = sbn.postTime,
            canReply = replyAction(notification) != null,
        )
    }

    override fun clear(): Int? {
        if (!allowed()) return null
        val listener = OzerNotificationListener.current ?: return null.also { rebind() }
        return try {
            val all = listener.activeNotifications.orEmpty().filter { it.isClearable }
            listener.cancelAllNotifications()
            // The heading of a group is a notification of its own, and not one that the user counts.
            all.count { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        } catch (_: SecurityException) {
            null
        }
    }

    override fun reply(key: String, text: String): Boolean {
        val listener = OzerNotificationListener.current ?: return false
        val sbn = listener.activeNotifications.orEmpty().firstOrNull { it.key == key } ?: return false
        val action = replyAction(sbn.notification) ?: return false
        val input = action.remoteInputs.first { it.allowFreeFormInput }
        val fill = Intent()
        RemoteInput.addResultsToIntent(
            action.remoteInputs,
            fill,
            Bundle().apply {
                putCharSequence(input.resultKey, text)
            },
        )
        return try {
            action.actionIntent.send(context, 0, fill)
            true
        } catch (_: android.app.PendingIntent.CanceledException) {
            false
        }
    }

    private fun replyAction(notification: Notification): Notification.Action? = notification.actions.orEmpty()
        .firstOrNull { action -> action.remoteInputs.orEmpty().any { it.allowFreeFormInput } }

    /** The players with a media session now, for [PhoneMusicPlayers]; none without access. */
    internal fun sessions(): List<MediaController> = controllers().orEmpty()

    private fun controllers(): List<MediaController>? {
        if (!allowed()) return null
        val sessions = context.getSystemService(MediaSessionManager::class.java) ?: return null
        return try {
            sessions.getActiveSessions(component)
        } catch (_: SecurityException) {
            null
        }
    }

    override fun players(): List<NowPlaying>? = controllers()?.map { controller ->
        val metadata = controller.metadata
        NowPlaying(
            packageName = controller.packageName,
            app = label(controller.packageName),
            title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
            artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST),
            playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING,
        )
    }?.sortedByDescending { it.playing }

    override fun control(packageName: String, command: String): Boolean {
        val controls = controllers()?.firstOrNull { it.packageName == packageName }?.transportControls ?: return false
        when (command) {
            "play" -> controls.play()
            "pause" -> controls.pause()
            "next" -> controls.skipToNext()
            "previous" -> controls.skipToPrevious()
            "stop" -> controls.stop()
            else -> return false
        }
        return true
    }

    override fun seek(packageName: String, by: Duration?): Boolean {
        val controller = controllers()?.firstOrNull { it.packageName == packageName } ?: return false
        val now = controller.playbackState ?: return false
        if (now.actions and PlaybackState.ACTION_SEEK_TO == 0L) return false
        val to = by?.let { positionOf(now) + it.toMillis() } ?: 0
        val length = controller.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 }
        controller.transportControls.seekTo(to.coerceIn(0, length ?: Long.MAX_VALUE))
        return true
    }

    /** A player tells where it was when it last changed, and how fast it goes since then. */
    private fun positionOf(state: PlaybackState): Long {
        if (state.state != PlaybackState.STATE_PLAYING) return state.position
        val since = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
        return state.position + (since * state.playbackSpeed).toLong()
    }

    private fun label(packageName: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }

    companion object {
        /**
         * The name a builtin's failure gives for missing notification access ([MissingAccess.reason]): it is a special
         * access, not a runtime permission, so the card's button opens the system settings.
         */
        const val ACCESS = "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"

        /** The system screen where the user gives the assistant notification access: its own row, from Android 11. */
        fun accessIntent(context: Context): Intent {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(context, OzerNotificationListener::class.java).flattenToString(),
                )
                if (detail.resolveActivity(context.packageManager) != null) return detail
            }
            return Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
    }
}
