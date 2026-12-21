package io.github.efrul.ozersheli.widgets.config

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.widgets.style.WallpaperTone
import io.github.efrul.ozersheli.widgets.style.stylePreset
import io.github.efrul.ozersheli.widgets.style.transparentFloor
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The one configuration screen of every widget (docs/design/widgets.md, "הגדרת ווידג'ט"). Opened when a widget is
 * added (optional) and from "reconfigure" on the home screen. The window shows the wallpaper, so the live preview
 * sits on the real background; the choices are saved in the instance's Glance state, per `appWidgetId`.
 */
class WidgetConfigActivity : ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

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
            setContent {
                val look by deps.settings.appearance.collectAsState(appearance)
                val lists by deps.lists.summaries.collectAsState(emptyList())
                val notes by deps.notes.notes.collectAsState(emptyList())
                val actions by deps.actions.collectAsState(emptyList())
                val quick by deps.settings.quickActions.collectAsState(ActionCatalog.QUICK_DEFAULT)
                var settings by remember { mutableStateOf(stored) }
                AppStyleTheme(look) {
                    WidgetConfigScreen(
                        kind = kind,
                        settings = settings,
                        choices = ContentChoices(lists = lists, notes = notes, actions = actions, quickActions = quick),
                        opacityFloor = floor,
                        onChange = { settings = it },
                        onSave = { save(kind, glanceId, settings) },
                        onCancel = ::finish,
                    ) { WidgetLivePreview(kind, settings, size) }
                }
            }
        }
    }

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
