package io.github.efrul.ozersheli.automations

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Turns a receiver of the manifest on only while an automation waits for its event, so that others do not wake the app. */
internal object ReceiverSwitch {
    fun set(context: Context, receiver: Class<out BroadcastReceiver>, on: Boolean) {
        val component = ComponentName(context, receiver)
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
