package io.github.efrul.ozersheli.alerts

import android.app.PendingIntent
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.os.BundleCompat
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.stopwatch.TimerNotifier

/**
 * What an alert is about: its icon, the one it has on every screen, its name on the full screen, the channel of its usual notification, and the channel
 * it rings in.
 */
enum class AlertKind(
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
    val channel: String,
    val ringing: String = Alerts.CHANNEL_RING,
) {
    REMINDER(OzerIcons.Reminder, R.string.alert_kind_reminder, Alerts.CHANNEL_REMINDERS),
    EVENT(OzerIcons.Event, R.string.alert_kind_event, Alerts.CHANNEL_EVENTS),

    /** Before a prayer in one of the user's synagogues (ADR-0024). It comes in the reminders' channel. */
    MINYAN(OzerIcons.Synagogue, R.string.alert_kind_minyan, Alerts.CHANNEL_REMINDERS),

    /** Someone who calls again and again, on a phone that is on silent ([io.github.efrul.ozersheli.calls.FindPhone]). */
    CALL(OzerIcons.Call, R.string.settings_find_phone, Alerts.CHANNEL_RING),

    /** A timer that ended. It always rings, in a channel of its own. */
    TIMER(OzerIcons.Timer, R.string.timer_title, TimerNotifier.CHANNEL_RINGING, TimerNotifier.CHANNEL_RINGING),
}

/** A button of an alert: what it says, and what it does. */
data class AlertButton(val label: String, val action: PendingIntent)

/**
 * Something whose time came: a reminder, an event of the calendar (docs/design/screens.md §5), or the end of a timer
 * (§16). [key] is its own: a second alert with it takes the place of the first. [style] is how it comes, [open] what a tap on it opens, and the
 * first of [buttons] is the main one.
 */
data class Alert(
    val key: String,
    val kind: AlertKind,
    val title: String,
    val text: String,
    val style: AlertStyle,
    val open: PendingIntent,
    val buttons: List<AlertButton>,
) {
    /** It rings until it is stopped. */
    val rings: Boolean get() = style == AlertStyle.RING || style == AlertStyle.FULL

    fun toBundle(): Bundle = Bundle().apply {
        putString(KEY, key)
        putString(KIND, kind.name)
        putString(TITLE, title)
        putString(TEXT, text)
        putString(STYLE, style.name)
        putParcelable(OPEN, open)
        putStringArrayList(LABELS, ArrayList(buttons.map { it.label }))
        putParcelableArrayList(ACTIONS, ArrayList(buttons.map { it.action }))
    }

    companion object {
        private const val KEY = "key"
        private const val KIND = "kind"
        private const val TITLE = "title"
        private const val TEXT = "text"
        private const val STYLE = "style"
        private const val OPEN = "open"
        private const val LABELS = "labels"
        private const val ACTIONS = "actions"

        /** The alert that [toBundle] wrote, or null when [bundle] holds none. */
        fun of(bundle: Bundle?): Alert? {
            val key = bundle?.getString(KEY) ?: return null
            val labels = bundle.getStringArrayList(LABELS).orEmpty()
            val actions = BundleCompat.getParcelableArrayList(bundle, ACTIONS, PendingIntent::class.java).orEmpty()
            return Alert(
                key = key,
                kind = AlertKind.entries.firstOrNull { it.name == bundle.getString(KIND) } ?: AlertKind.REMINDER,
                title = bundle.getString(TITLE).orEmpty(),
                text = bundle.getString(TEXT).orEmpty(),
                style = AlertStyle.entries.firstOrNull { it.name == bundle.getString(STYLE) } ?: AlertStyle.SOUND,
                open = BundleCompat.getParcelable(bundle, OPEN, PendingIntent::class.java) ?: return null,
                buttons = labels.zip(actions, ::AlertButton),
            )
        }
    }
}
