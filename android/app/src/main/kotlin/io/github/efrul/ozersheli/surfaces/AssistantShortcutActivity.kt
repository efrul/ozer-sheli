package io.github.efrul.ozersheli.surfaces

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.platform.HebrewLocale
import io.github.efrul.ozersheli.ui.OzerAppTheme
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.icons.DictationPlaces
import io.github.efrul.ozersheli.ui.icons.DictationRow
import io.github.efrul.ozersheli.ui.icons.IconGrid
import io.github.efrul.ozersheli.ui.icons.NamedIcon
import io.github.efrul.ozersheli.ui.icons.OwnIcon
import io.github.efrul.ozersheli.ui.icons.ownIcons
import io.github.efrul.ozersheli.ui.icons.shortcut

/**
 * The app in other apps' lists of shortcuts (`ACTION_CREATE_SHORTCUT`, docs/platform/assistant.md §6.2). An item of the
 * list that is one of [PhoneIcon], by the name of its `activity-alias`, is answered at once with that icon. "עוזר שלי"
 * itself asks which, over the app that asked, and offers the user's own actions and automations too.
 *
 * Launchers pin the answer; an app that keeps the intent instead (gestures, automation) starts it on its own, which
 * works for what opens the assistant or a screen, whose activities are open to other apps.
 */
class AssistantShortcutActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(HebrewLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val asked = PhoneIcon.ofAlias(componentName.className)
        if (asked != null) {
            answer(asked.shortcut(this))
            return
        }
        val graph = (application as OzerApp).graph
        setContent {
            val appearance by graph.appearance.collectAsStateWithLifecycle()
            val own by remember { graph.ownIcons() }.collectAsStateWithLifecycle(emptyList())
            val places by remember { graph.dictationPlaces() }.collectAsStateWithLifecycle(emptyList())
            OzerAppTheme(appearance) {
                PhoneIconChoice(
                    own = own,
                    onIcon = { answer(it.shortcut(this)) },
                    onOwn = { answer(it.shortcut(this)) },
                    onDismiss = ::finish,
                    places = places,
                    onDictate = { answer(DictationShortcuts.shortcut(this, it)) },
                )
            }
        }
    }

    private fun answer(shortcut: ShortcutInfoCompat) {
        setResult(RESULT_OK, ShortcutManagerCompat.createShortcutResultIntent(this, shortcut))
        finish()
    }
}

/**
 * "איזה אייקון להוסיף?": every icon of the app, those of what the user made, and one that dictates into a list or a note
 * of [places], which is chosen in the same panel.
 */
@Composable
fun PhoneIconChoice(
    own: List<OwnIcon>,
    onIcon: (PhoneIcon) -> Unit,
    onOwn: (OwnIcon) -> Unit,
    onDismiss: () -> Unit,
    places: List<DictationPlace> = emptyList(),
    onDictate: (DictationPlace) -> Unit = {},
) {
    var dictating by rememberSaveable { mutableStateOf(false) }
    if (dictating) {
        Panel(
            onDismiss = onDismiss,
            title = stringResource(R.string.dictation_choose),
            onBack = { dictating = false },
            full = true,
            scrolls = true,
        ) { DictationPlaces(places, onDictate) }
        return
    }
    Panel(onDismiss = onDismiss, title = stringResource(R.string.phone_icons_choose), full = true) {
        IconGrid(PhoneIcon.entries.map { NamedIcon(it.icon, stringResource(it.label)) { onIcon(it) } })
        if (places.isNotEmpty()) {
            RowGroup(Modifier.padding(top = 6.dp)) { DictationRow(onClick = { dictating = true }) }
        }
        if (own.isNotEmpty()) {
            GroupTitle(stringResource(R.string.phone_icons_own), Modifier.padding(top = 6.dp))
            IconGrid(own.map { NamedIcon(it.icon, it.label) { onOwn(it) } })
        }
    }
}
