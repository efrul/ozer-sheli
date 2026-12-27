package io.github.efrul.ozersheli.calls

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.CallLog
import androidx.core.content.edit
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.alerts.Alert
import io.github.efrul.ozersheli.alerts.AlertButton
import io.github.efrul.ozersheli.alerts.AlertKind
import io.github.efrul.ozersheli.alerts.Alerts
import io.github.efrul.ozersheli.data.model.AlertStyle

/**
 * "מציאת הטלפון" (docs/platform/assistant.md §4.2): the third call from one number in five minutes rings as an alarm
 * does, also on a phone that is on silent or low, until it is answered or the caller hangs up. Whoever lost the phone
 * at home calls it from another one, and so does someone who really has to reach them.
 *
 * It rings as an insistent notification on the alarm stream ([Alerts]), so nothing of the app has to stay running, and
 * the ringer mode is not touched. The alarm's volume is put up for it, and back when it stops. What is kept is the last
 * number that called and when, for these five minutes.
 */
class FindPhone(private val context: Context) {
    private val prefs = context.getSharedPreferences("find_phone", Context.MODE_PRIVATE)
    private val audio = context.getSystemService(AudioManager::class.java)

    /** [number] is calling, at [now]; true when it is the call that rings loud. */
    fun ringing(number: String, now: Long): Boolean {
        val calls = calls(number, now)
        // The phone may tell of one call twice.
        if (calls.lastOrNull()?.let { now - it < SAME_CALL_MS } == true) return false
        val all = calls + now
        prefs.edit {
            putString(NUMBER, number)
            putString(CALLS, all.joinToString(","))
        }
        if (all.size < ENOUGH || !quiet()) return false
        raise()
        if (Alerts.show(context, alert())) return true
        restore()
        return false
    }

    /** The call was answered or ended. */
    fun stop() {
        Alerts.close(context, KEY)
        restore()
    }

    private fun calls(number: String, now: Long): List<Long> {
        if (prefs.getString(NUMBER, null) != number) return emptyList()
        return prefs.getString(CALLS, null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }
            .filter { it in now - WITHIN_MS..now }
    }

    /** On silent, on vibrate, not to be disturbed, or with the ring turned low: a phone that rings anyway is left to. */
    private fun quiet(): Boolean {
        // Somebody talks on it now, and a call that waits is not of someone who looks for it.
        if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) return false
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return true
        val filter = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter
        if (filter > NotificationManager.INTERRUPTION_FILTER_ALL) return true
        return audio.getStreamVolume(AudioManager.STREAM_RING) * 2 < audio.getStreamMaxVolume(AudioManager.STREAM_RING)
    }

    private fun raise() {
        // Not over the volume that is kept already, of a ring that did not stop in order.
        if (!prefs.contains(VOLUME)) prefs.edit { putInt(VOLUME, audio.getStreamVolume(AudioManager.STREAM_ALARM)) }
        setVolume(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM))
    }

    private fun restore() {
        val before = prefs.getInt(VOLUME, -1)
        if (before < 0) return
        setVolume(before)
        prefs.edit { remove(VOLUME) }
    }

    /** Without the access to "do not disturb" some phones refuse it, and then it rings at the volume of the alarm. */
    private fun setVolume(level: Int) {
        runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, level, 0) }
    }

    private fun alert() = Alert(
        key = KEY,
        kind = AlertKind.CALL,
        title = context.getString(R.string.find_phone_title),
        text = context.getString(R.string.find_phone_text),
        style = AlertStyle.RING,
        open = PendingIntent.getActivity(
            context,
            0,
            Intent(Intent.ACTION_VIEW).setType(CallLog.Calls.CONTENT_TYPE),
            PendingIntent.FLAG_IMMUTABLE,
        ),
        buttons = listOf(
            AlertButton(
                context.getString(R.string.find_phone_hush),
                PendingIntent.getBroadcast(
                    context,
                    0,
                    Intent(context, FindPhoneHushReceiver::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            ),
        ),
    )

    companion object {
        internal const val KEY = "find-phone"

        /** So many calls from one number, within so long, are of someone who looks for the phone. */
        internal const val ENOUGH = 3
        internal const val WITHIN_MS = 5 * 60_000L
        private const val SAME_CALL_MS = 5_000L

        private const val NUMBER = "number"
        private const val CALLS = "calls"
        private const val VOLUME = "alarm_volume"
    }
}
