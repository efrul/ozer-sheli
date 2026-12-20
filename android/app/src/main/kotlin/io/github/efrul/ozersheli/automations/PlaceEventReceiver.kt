package io.github.efrul.ozersheli.automations

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import io.github.efrul.ozersheli.OzerApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Android's proximity alert for a saved place ([AndroidGeofences]): the phone entered its circle or left it. Asks
 * [PlaceAlerts] whether that is an event, and hands the event to the automations that wait for it
 * ([AutomationEvents.dispatch]). In the manifest, not exported: only the alert's own intent reaches it, also while
 * the app is not running.
 */
class PlaceEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alert = alert(intent) ?: return
        val graph = (context.applicationContext as? OzerApp)?.graph ?: return
        val pending = goAsync()
        scope.launch {
            try {
                val event = graph.placeAlerts.alert(alert.place, alert.radius, alert.entering) ?: return@launch
                graph.automationEvents.dispatch(event)
            } finally {
                pending.finish()
            }
        }
    }

    /** What an alert says: the circle, by place and radius, and whether the phone entered it or left it. */
    data class Alert(val place: String, val radius: Int, val entering: Boolean)

    companion object {
        private const val ACTION = "io.github.efrul.ozersheli.action.PLACE_ALERT"
        private const val EXTRA_PLACE = "place"
        private const val EXTRA_RADIUS = "radius"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** The alert [intent] carries, or null when it is not one: Android adds whether the phone entered. */
        fun alert(intent: Intent): Alert? {
            if (intent.action != ACTION || !intent.hasExtra(LocationManager.KEY_PROXIMITY_ENTERING)) return null
            val place = intent.getStringExtra(EXTRA_PLACE)?.ifBlank { null } ?: return null
            val radius = intent.getIntExtra(EXTRA_RADIUS, 0).takeIf { it > 0 } ?: return null
            return Alert(place, radius, intent.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, false))
        }

        /**
         * The intent Android sends for the circle of [place] and [radius]: one for each, told apart by its data, and
         * mutable, since Android adds whether the phone entered to it. Explicit, so nothing else can receive it.
         */
        fun pendingIntent(context: Context, place: String, radius: Int): PendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            intent(context, place, radius),
            PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        )

        /**
         * The intent of the circle of [place] and [radius] when it was made and not cancelled since, or null: a reboot
         * and a force stop cancel them all.
         */
        fun existingPendingIntent(context: Context, place: String, radius: Int): PendingIntent? =
            PendingIntent.getBroadcast(
                context,
                0,
                intent(context, place, radius),
                PendingIntent.FLAG_NO_CREATE or mutable,
            )

        // Android adds whether the phone entered to the intent, which from Android 12 it must be allowed to.
        private val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

        private fun intent(context: Context, place: String, radius: Int): Intent =
            Intent(context, PlaceEventReceiver::class.java)
                .setAction(ACTION)
                .setData(Uri.Builder().scheme("ozer-place").authority(place).appendPath(radius.toString()).build())
                .putExtra(EXTRA_PLACE, place)
                .putExtra(EXTRA_RADIUS, radius)
    }
}
