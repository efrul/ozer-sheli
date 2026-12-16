package io.github.efrul.ozersheli.updates

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import io.github.efrul.ozersheli.OzerApp
import kotlinx.coroutines.launch

/**
 * The result of an install session ([PackageInstallerBackend]). When the system wants the user's confirmation, it
 * opens at once if the user started the install, and otherwise waits in a "הקישו להתקנה" notification. On success
 * this process is replaced by the new version, so usually nothing arrives here.
 */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != InstallIntents.ACTION_STATUS) return
        val version = intent.getStringExtra(InstallIntents.EXTRA_VERSION) ?: return
        val interactive = intent.getBooleanExtra(InstallIntents.EXTRA_INTERACTIVE, false)
        val graph = (context.applicationContext as? OzerApp)?.graph ?: return
        val outcome = when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> InstallOutcome.SUCCESS

            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                confirmIntent(intent)?.let { confirm ->
                    val opened = interactive && openConfirmation(context, confirm)
                    if (!opened) graph.updateNotifier.confirmInstall(version, confirm)
                }
                InstallOutcome.PENDING_USER_ACTION
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> InstallOutcome.ABORTED

            else -> InstallOutcome.FAILED
        }
        val pending = goAsync()
        graph.appScope.launch {
            try {
                graph.updates.onInstallResult(version, outcome)
            } finally {
                pending.finish()
            }
        }
    }

    /** Works while the app is on screen (the user tapped "install"); otherwise the notification takes over. */
    private fun openConfirmation(context: Context, confirm: Intent): Boolean = try {
        context.startActivity(Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun confirmIntent(intent: Intent): Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
    } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra(Intent.EXTRA_INTENT)
    }

    companion object {
        /** The broadcast a session reports its status with. One per session id, so two installs never mix. */
        fun pendingIntent(context: Context, sessionId: Int, version: String, interactive: Boolean): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                sessionId,
                InstallIntents.status(context, version, interactive),
                PendingIntent.FLAG_UPDATE_CURRENT or InstallIntents.mutableFlag,
            )
    }
}
