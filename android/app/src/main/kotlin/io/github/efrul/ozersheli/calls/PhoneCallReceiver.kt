package io.github.efrul.ozersheli.calls

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * A call comes in, is answered or ends (`PHONE_STATE`), for [FindPhone]. In the manifest, since Android delivers it there
 * also while the app is not running, and turned on only with "מציאת הטלפון" ([enable]). It comes with
 * `READ_PHONE_STATE`, and says the number only with `READ_CALL_LOG` too; without the number, and for a withheld one,
 * nothing is counted. The broadcast is protected, so no other app can send it.
 */
class PhoneCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val find = FindPhone(context.applicationContext)
        when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                @Suppress("DEPRECATION") // What takes its place is a role of its own, for apps that screen calls.
                val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
                if (!number.isNullOrBlank()) find.ringing(number, System.currentTimeMillis())
            }

            TelephonyManager.EXTRA_STATE_OFFHOOK, TelephonyManager.EXTRA_STATE_IDLE -> find.stop()
        }
    }

    companion object {
        /** What "מציאת הטלפון" needs: to know of a call, who calls, and from Android 13 to show what rings. */
        val PERMISSIONS: List<String> = listOfNotNull(
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU },
        )

        fun allowed(context: Context): Boolean = PERMISSIONS.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

        fun enable(context: Context, on: Boolean) {
            val component = ComponentName(context, PhoneCallReceiver::class.java)
            val state = if (on) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            val packages = context.packageManager
            if (packages.getComponentEnabledSetting(component) == state) return
            packages.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
        }
    }
}

/** The button that quiets the loud ring of [FindPhone]. Not exported. */
class FindPhoneHushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = FindPhone(context.applicationContext).stop()
}
