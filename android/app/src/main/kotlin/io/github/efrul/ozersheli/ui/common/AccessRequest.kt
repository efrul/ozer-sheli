package io.github.efrul.ozersheli.ui.common

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.AccessPrompt
import io.github.efrul.ozersheli.assist.ResultAction
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowButton
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.platform.SystemSettings

/**
 * What an "אישור" button does, for every [Access]: the system's dialog; the app's page in the system's settings, once
 * the dialog no longer opens; or the screen of a special access. [onAnswer] runs after a dialog closed. A screen of the
 * system gives no answer: its caller looks again when it resumes.
 */
@Composable
fun rememberAccessRequest(onAnswer: () -> Unit): (Access) -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val prompt = remember { AccessPrompt() }
    val answered by rememberUpdatedState(onAnswer)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        val next = prompt.onResult(answers.values.any { it }) { permission ->
            activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
        }
        if (next == AccessPrompt.Next.SETTINGS) SystemSettings.openAppDetails(context)
        answered()
    }
    return remember(context, prompt, launcher) {
        { access ->
            val screen = access.screen(context)
            when {
                screen != null ->
                    if (runCatching { context.startActivity(screen) }.isFailure) SystemSettings.openAppDetails(context)

                // Turned off for the whole app, or before Android 13: there is nothing to ask, only a switch to turn on.
                access == Access.NOTIFICATIONS && !asksForNotifications(
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED,
                ) -> SystemSettings.openAppNotifications(context)

                else -> prompt.ask(access.permission) { launcher.launch(ResultAction.request(it)) }
            }
        }
    }
}

private fun asksForNotifications(granted: Boolean): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !granted

/** An access and "אושרה"; one that is missing is a button that asks for it. */
@Composable
fun AccessRow(access: Access, granted: Boolean, onGrant: (Access) -> Unit) {
    val name = stringResource(access.label)
    if (granted) {
        GroupRow(title = name, icon = access.icon, value = stringResource(R.string.settings_access_given))
    } else {
        GroupRow(
            title = stringResource(R.string.access_missing, name),
            plainIcon = access.icon,
            tone = RowTone.ERROR,
            trailing = { RowButton(stringResource(R.string.access_grant), RowTone.ERROR) },
            onClick = { onGrant(access) },
        )
    }
}
