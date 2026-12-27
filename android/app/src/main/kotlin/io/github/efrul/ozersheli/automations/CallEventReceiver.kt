package io.github.efrul.ozersheli.automations

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract.PhoneLookup
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.builtins.PhoneEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The state of the phone changed (`ACTION_PHONE_STATE_CHANGED`): hands the call's event to the automations that wait
 * for it. In the manifest, since Android delivers this broadcast there also while the app is not running, and turned on
 * only while an automation waits for a call ([enable], from [PhoneEventWatcher]). Who calls is known only with the call
 * log's permission, and the name of the caller only with the contacts.
 */
class CallEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return

        @Suppress("DEPRECATION")
        val numbered = intent.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        if (repeats(numbered, granted(context, Manifest.permission.READ_CALL_LOG))) return

        @Suppress("DEPRECATION")
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)?.ifBlank { null }
        val calls = Calls(store(context))
        val (event, about) = calls.change(state, number) ?: return
        val graph = (context.applicationContext as? OzerApp)?.graph ?: return
        val pending = goAsync()
        scope.launch {
            try {
                val from = about?.let { name(context, it) }
                // A hidden number is a stranger's; who calls from one that could not be looked up is not known.
                val hidden = about == null && granted(context, Manifest.permission.READ_CALL_LOG)
                graph.automationEvents.dispatch(
                    mapOf(
                        "watch" to PhoneEvents.CALL,
                        "state" to event,
                        "number" to about,
                        "from" to from?.ifBlank { null },
                        "unsure" to (from == null && !hidden),
                    ),
                )
            } finally {
                pending.finish()
            }
        }
    }

    /**
     * What a change of the phone's state says about a call. The state before it is kept in [store], since the process
     * may end between the ring and the answer.
     */
    internal class Calls(private val store: SharedPreferences) {
        /** The event that a change to [state] is, with the number it is about; null when it is none. */
        fun change(state: String, number: String?): Pair<String, String?>? {
            val before = store.getString(STATE, null) ?: TelephonyManager.EXTRA_STATE_IDLE
            val about = number ?: store.getString(NUMBER, null)
            if (state == before) return null
            val waiting = store.getBoolean(WAITING, false)
            store.edit {
                putString(STATE, state)
                // It rings during another call: when it stops, the phone does not say whether it was answered.
                val another = before == TelephonyManager.EXTRA_STATE_OFFHOOK
                putBoolean(WAITING, state == TelephonyManager.EXTRA_STATE_RINGING && another)
                if (state == TelephonyManager.EXTRA_STATE_IDLE) remove(NUMBER) else putString(NUMBER, about)
            }
            val event = when (state) {
                TelephonyManager.EXTRA_STATE_RINGING -> return PhoneEvents.RINGING to number

                TelephonyManager.EXTRA_STATE_OFFHOOK -> when {
                    before != TelephonyManager.EXTRA_STATE_RINGING -> PhoneEvents.OUTGOING
                    waiting -> return null
                    else -> PhoneEvents.ANSWERED
                }

                TelephonyManager.EXTRA_STATE_IDLE ->
                    if (before == TelephonyManager.EXTRA_STATE_RINGING) PhoneEvents.MISSED else PhoneEvents.ENDED

                else -> return null
            }
            return event to about
        }

        private companion object {
            const val STATE = "state"
            const val NUMBER = "number"
            const val WAITING = "waiting"
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Turns the receiver on while an automation waits for a call, and off when none does. */
        fun enable(context: Context, on: Boolean) {
            // What the phone was doing when listening stopped is not what it does when it starts again.
            if (!on) store(context).edit { clear() }
            ReceiverSwitch.set(context, CallEventReceiver::class.java, on)
        }

        /**
         * Whether a change of the phone's state is only the other copy of one that tells the number. From Android 9 an
         * app that may read the call log gets each change twice, and one of the two tells it ([numbered]), empty for a
         * hidden one. Before that a change comes once, and without a number when it is hidden.
         */
        internal fun repeats(numbered: Boolean, readsLog: Boolean, sdk: Int = Build.VERSION.SDK_INT): Boolean =
            sdk >= Build.VERSION_CODES.P && readsLog && !numbered

        private fun store(context: Context) = context.getSharedPreferences("call_state", Context.MODE_PRIVATE)

        private fun granted(context: Context, permission: String) =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

        /** The name of the contact with [number], "" when there is none, or null when the contacts cannot be read. */
        private fun name(context: Context, number: String): String? {
            if (!granted(context, Manifest.permission.READ_CONTACTS)) return null
            val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            return try {
                context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else ""
                }
            } catch (_: RuntimeException) {
                // A contacts provider that failed: who it is, is not known.
                null
            }
        }
    }
}
