package io.github.efrul.ozersheli.widgets.config

import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import androidx.annotation.StringRes
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.commandbar.CommandBarWidget
import io.github.efrul.ozersheli.widgets.commandbar.CommandBarWidgetReceiver
import io.github.efrul.ozersheli.widgets.list.ListWidget
import io.github.efrul.ozersheli.widgets.list.ListWidgetReceiver
import kotlin.reflect.KClass

/**
 * The widget catalog (docs/design/widgets.md): each widget's receiver, its name, what its configuration offers and
 * the size of its live preview.
 *
 * @property previewSize the preview's size in the configuration screen when the instance has none yet.
 * @property defaultShape the shape of its 1×1 / 2×2 layout, or null when it has no shaped layout.
 * @property categories where it can be placed (home screen, and the lock screen on Android 16 QPR1+).
 */
enum class WidgetKind(
    val receiver: KClass<out GlanceAppWidgetReceiver>,
    @StringRes val label: Int,
    val previewSize: DpSize,
    val defaultShape: WidgetShape? = null,
    val categories: Int = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
    private val create: () -> GlanceAppWidget,
) {
    COMMAND_BAR(
        receiver = CommandBarWidgetReceiver::class,
        label = R.string.widget_command_bar_label,
        previewSize = DpSize(300.dp, 72.dp),
        create = ::CommandBarWidget,
    ),
    LIST(
        receiver = ListWidgetReceiver::class,
        label = R.string.widget_list_label,
        previewSize = DpSize(300.dp, 210.dp),
        create = ::ListWidget,
    ),
    ;

    /** A new instance of the widget, to update or render it. */
    fun widget(): GlanceAppWidget = create()

    companion object {
        fun of(provider: ComponentName?): WidgetKind? =
            entries.firstOrNull { it.receiver.java.name == provider?.className }
    }
}
