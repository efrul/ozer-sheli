package io.github.efrul.ozersheli.widgets.config

import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.widgets.style.WallpaperTone
import io.github.efrul.ozersheli.widgets.style.stylePreset
import io.github.efrul.ozersheli.widgets.style.transparentFloor
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The one configuration screen of every widget (docs/design/widgets.md, "הגדרת ווידג'ט"). Opened when a widget is
 * added (optional) and from "reconfigure" on the home screen. The window shows the wallpaper, so the live preview
 * sits on the real background; the choices are saved in the instance's Glance state, per `appWidgetId`.
 */
class WidgetConfigActivity : ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    /** The choices not saved yet: the screen edits them, and so does the contact picker. */
    private var draft by mutableStateOf(WidgetSettings())

    /** Whether [draft] is of this widget by now, and not only the first value it has. */
    private var loaded = false

    /**
     * The system's contact picker, for "חיוג": it returns one phone number with its name, which the app may read once
     * without `READ_CONTACTS`. Both are kept in the widget's state.
     */
    private val pickContact = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data ?: return@registerForActivityResult
        lifecycleScope.launch {
            val contact = withContext(Dispatchers.IO) { readContact(uri) } ?: return@launch
            if (contact !in draft.contacts && draft.contacts.size < WidgetSettings.MAX_CONTACTS) {
                draft = draft.copy(contacts = draft.contacts + contact)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val wallpaper = WallpaperTone.read(this)
        enableEdgeToEdge(
            statusBarStyle = if (wallpaper.darkText == true) {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            } else {
                SystemBarStyle.dark(Color.TRANSPARENT)
            },
        )
        super.onCreate(savedInstanceState)
        appWidgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, resultIntent())
        val manager = AppWidgetManager.getInstance(this)
        val kind = WidgetKind.of(runCatching { manager.getAppWidgetInfo(appWidgetId)?.provider }.getOrNull())
        val glanceId = runCatching { GlanceAppWidgetManager(this).getGlanceIdBy(appWidgetId) }.getOrNull()
        if (kind == null || glanceId == null) {
            finish()
            return
        }
        // The phone was turned over, or the app was closed under the contact picker: what was chosen is still here. It is
        // read before the picker's answer comes, which adds to it.
        savedInstanceState?.getBundle(DRAFT)?.let {
            draft = WidgetSettings.fromBundle(it)
            loaded = true
        }
        val deps = widgetDependencies()
        val size = previewSize(manager, kind)
        val floor = transparentFloor(this, wallpaper)
        lifecycleScope.launch {
            val stored = runCatching {
                WidgetSettings.from(
                    getAppWidgetState(this@WidgetConfigActivity, PreferencesGlanceStateDefinition, glanceId),
                )
            }.getOrDefault(WidgetSettings())
            val appearance = deps.settings.appearance.first()
            // As in the widgets: the rows are there when the screen opens, with the chosen one among them.
            val initialLists = deps.lists.summaries.first()
            val initialNotes = deps.notes.notes.first()
            val initialArchive = deps.notes.archived.first()
            val initialActions = deps.actions.first()
            val initialQuick = deps.settings.quickActions.first()
            if (!loaded) draft = stored
            loaded = true
            setContent {
                val look by deps.settings.appearance.collectAsState(appearance)
                val lists by deps.lists.summaries.collectAsState(initialLists)
                val notes by deps.notes.notes.collectAsState(initialNotes)
                val archive by deps.notes.archived.collectAsState(initialArchive)
                val actions by deps.actions.collectAsState(initialActions)
                val quick by deps.settings.quickActions.collectAsState(initialQuick)
                AppStyleTheme(look) {
                    WidgetConfigScreen(
                        kind = kind,
                        settings = draft,
                        choices = ContentChoices(
                            lists = lists,
                            notes = notes + archive.filter { it.id == draft.noteId },
                            actions = actions,
                            quickActions = quick,
                            zmanim = deps.zmanimNames,
                        ),
                        opacityFloor = floor,
                        onChange = { draft = it },
                        onSave = { save(kind, glanceId, draft) },
                        onCancel = ::finish,
                        onAddContact = ::addContact,
                    ) { WidgetLivePreview(kind, draft, size) }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (loaded) outState.putBundle(DRAFT, draft.toBundle())
    }

    private fun addContact() {
        val pick = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
        // A phone without a contacts app has no picker: the button then does nothing.
        try {
            pickContact.launch(pick)
        } catch (_: ActivityNotFoundException) {
        }
    }

    private fun readContact(uri: Uri): WidgetContact? = runCatching {
        val columns = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        contentResolver.query(uri, columns, null, null, null)?.use { row ->
            if (row.moveToFirst()) WidgetContact.of(row.getString(0), row.getString(1)) else null
        }
    }.getOrNull()

    private fun save(kind: WidgetKind, glanceId: GlanceId, settings: WidgetSettings) {
        lifecycleScope.launch {
            updateAppWidgetState(this@WidgetConfigActivity, glanceId) { settings.writeTo(it) }
            kind.widget().update(this@WidgetConfigActivity, glanceId)
            setResult(RESULT_OK, resultIntent())
            finish()
        }
    }

    /** The instance's portrait size when the launcher reported one, else the kind's default. */
    private fun previewSize(manager: AppWidgetManager, kind: WidgetKind): DpSize {
        val options = runCatching { manager.getAppWidgetOptions(appWidgetId) }.getOrNull()
        val width = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 0
        val height = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: 0
        return if (width > 0 && height > 0) DpSize(width.dp, height.dp) else kind.previewSize
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)

    private companion object {
        const val DRAFT = "draft"
    }
}

/** The app's look (preset and what was changed on top of it, light or dark) for screens of this module. */
@Composable
internal fun AppStyleTheme(appearance: AppearanceSettings, content: @Composable () -> Unit) {
    val dark = when (appearance.darkMode) {
        DarkMode.SYSTEM -> isSystemInDarkTheme()
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }
    OzerTheme(preset = appearance.stylePreset(), darkTheme = dark, content = content)
}
