package io.github.efrul.ozersheli.surfaces

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.platform.HebrewLocale
import io.github.efrul.ozersheli.ui.OzerAppTheme
import io.github.efrul.ozersheli.widgets.WidgetIntents

/** The ways to open the assistant that a shortcut in another app can have (`WidgetIntents.EXTRA_MODE`). */
enum class AssistantShortcut(
    private val mode: String,
    @DrawableRes val icon: Int,
    @StringRes val title: Int,
    @StringRes val body: Int,
    /** The shortcut where it is put: its name and its icon. */
    @StringRes private val label: Int,
    @DrawableRes private val launcherIcon: Int,
) {
    LISTEN(
        WidgetIntents.MODE_LISTEN,
        OzerIcons.MicFilled,
        R.string.shortcut_listen,
        R.string.shortcut_listen_body,
        R.string.shortcut_listen_label,
        R.mipmap.ic_shortcut_listen,
    ),
    TYPE(
        WidgetIntents.MODE_TYPE,
        OzerIcons.Keyboard,
        R.string.shortcut_type,
        R.string.shortcut_type_body,
        R.string.shortcut_type_label,
        R.mipmap.ic_shortcut_type,
    ),
    CREATE(
        WidgetIntents.MODE_CREATE,
        OzerIcons.Add,
        R.string.shortcut_create,
        R.string.shortcut_create_body,
        R.string.shortcut_create_label,
        R.mipmap.ic_shortcut_create,
    ),
    ;

    /**
     * The answer to `ACTION_CREATE_SHORTCUT`. Launchers pin it; an app that keeps the intent instead (gestures,
     * automation) starts it on its own, which works because the assistant's activity is open to other apps.
     */
    fun result(context: Context): Intent = ShortcutManagerCompat.createShortcutResultIntent(
        context,
        ShortcutInfoCompat.Builder(context, "assistant:$mode")
            .setShortLabel(context.getString(label))
            .setIcon(IconCompat.createWithResource(context, launcherIcon))
            .setIntent(WidgetIntents.openAssistant(context, mode, WidgetIntents.SOURCE_SHORTCUT))
            .build(),
    )
}

/**
 * The assistant in other apps' lists of shortcuts (`ACTION_CREATE_SHORTCUT`, docs/platform/assistant.md §6): asks how
 * the shortcut opens it, over the app that asked, and answers with the shortcut.
 */
class AssistantShortcutActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(HebrewLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val settings = (application as OzerApp).graph.settings
        setContent {
            val appearance by settings.appearance.collectAsStateWithLifecycle(AppearanceSettings())
            OzerAppTheme(appearance) {
                AssistantShortcutDialog(
                    onPick = { shortcut ->
                        setResult(RESULT_OK, shortcut.result(this))
                        finish()
                    },
                    onDismiss = ::finish,
                )
            }
        }
    }
}

/** "מה הקיצור יפתח?": a row for each way to open the assistant. */
@Composable
fun AssistantShortcutDialog(onPick: (AssistantShortcut) -> Unit, onDismiss: () -> Unit) {
    val shortcuts = AssistantShortcut.entries
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shortcut_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                shortcuts.forEachIndexed { index, shortcut ->
                    Surface(
                        onClick = { onPick(shortcut) },
                        shape = segmentShape(index, shortcuts.size),
                        // Brighter than the dialog, in light and dark themes.
                        color = MaterialTheme.colorScheme.surfaceBright,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            IconContainer(icon = shortcut.icon, index = index)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(shortcut.title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(stringResource(shortcut.body), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
