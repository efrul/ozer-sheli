package io.github.efrul.ozersheli.alerts

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

/**
 * An alert's notification is gone without one of its buttons: swiped away, or its ring ran out ([Alerts.RING_FOR_MS]).
 * One whose ring ran out comes back quietly, so that whoever was not near the phone still finds it. A timer that was
 * swiped away is stopped. Not exported.
 */
class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alert = Alert.of(intent.getBundleExtra(EXTRA_ALERT)) ?: return
        val shown = intent.getLongExtra(EXTRA_SHOWN, 0L)
        if (alert.rings && System.currentTimeMillis() - shown >= Alerts.RING_FOR_MS - EARLY_MS) {
            Alerts.hush(context, alert)
        } else {
            Alerts.gone(alert.key)
            if (alert.kind == AlertKind.TIMER) alert.buttons.firstOrNull()?.action?.send()
        }
    }

    companion object {
        private const val EXTRA_ALERT = "io.github.efrul.ozersheli.extra.ALERT"
        private const val EXTRA_SHOWN = "io.github.efrul.ozersheli.extra.SHOWN"

        /** A time-out can come a little early. */
        private const val EARLY_MS = 5_000L

        internal fun gone(context: Context, alert: Alert): PendingIntent = PendingIntent.getBroadcast(
            context,
            alert.key.hashCode(),
            Intent(context, AlertReceiver::class.java)
                .setData("ozer://alert/${alert.key}".toUri())
                .putExtra(EXTRA_ALERT, alert.toBundle())
                .putExtra(EXTRA_SHOWN, System.currentTimeMillis()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
