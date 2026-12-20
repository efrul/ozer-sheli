package io.github.efrul.ozersheli.platform

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi

/** How the app's process ended before this one started. */
class LastExit(private val context: Context) {
    /**
     * Whether it was force-stopped: by the phone's manufacturer, as some do to every app whose window closes, by the
     * user in the system settings, or with adb. A force stop clears the app's alarms, and until the process starts
     * again no reminder rings. Android tells since version 11; before it this is always false.
     */
    fun wasForceStop(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        // Without one this is the first process since the app was installed, which is not a stop either.
        val last = manager.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull() ?: return false
        return isForceStop(last.reason, last.description) || startedAfterForceStop(manager)
    }

    /** Android 15 also remembers a force stop that found no process to end, and so left no exit. */
    private fun startedAfterForceStop(manager: ActivityManager): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
            manager.getHistoricalProcessStartReasons(1).firstOrNull()?.wasForceStopped() == true

    internal companion object {
        /**
         * A force stop is "stop <package> due to from pid 1234" in Android's words, and a manufacturer may give its own
         * reason there. The same words also end the process for an update of the app in Android 11 to 13, which clears
         * no alarm ("… due to installPackageLI", or "pkg removed" for the old version), and when the user clears its
         * data, which leaves nothing to warn about.
         */
        @RequiresApi(Build.VERSION_CODES.R)
        fun isForceStop(reason: Int, description: String?): Boolean =
            reason == ApplicationExitInfo.REASON_USER_REQUESTED &&
                description != null &&
                description.startsWith("stop ") &&
                OTHER_REASONS.none { description.endsWith(it) }

        private val OTHER_REASONS = listOf("installPackageLI", "pkg removed", "clear data")
    }
}
