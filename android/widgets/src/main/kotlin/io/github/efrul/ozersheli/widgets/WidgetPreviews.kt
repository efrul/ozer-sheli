package io.github.efrul.ozersheli.widgets

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.collection.intSetOf
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import androidx.glance.appwidget.GlanceAppWidgetManager
import io.github.efrul.ozersheli.widgets.config.WidgetKind

/**
 * Generated previews for the widget picker (Android 15+, `setWidgetPreviews`): each widget's `providePreview`
 * with sample content, in the system style. Older versions show the static `previewLayout` / `previewImage`.
 * The system rate-limits the call, so it runs once per app version, and again on the next start if it was refused.
 */
object WidgetPreviews {
    suspend fun publishOnce(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val version = runCatching {
            PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
        }.getOrDefault(0L)
        if (prefs.getLong(KEY_VERSION, -1L) == version) return
        val manager = GlanceAppWidgetManager(context)
        val results = WidgetKind.entries.map { kind ->
            runCatching { manager.setWidgetPreviews(kind.receiver, intSetOf(kind.categories)) }
                .onFailure { Log.w(TAG, "Preview of ${kind.name} failed", it) }
                .getOrNull() == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
        }
        if (results.all { it }) prefs.edit { putLong(KEY_VERSION, version) }
    }

    private const val PREFS = "widgets"
    private const val KEY_VERSION = "previews.version"
    private const val TAG = "WidgetPreviews"
}
