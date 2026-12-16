package io.github.efrul.ozersheli.widgets.commandbar

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.components.CircleIconButton
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import io.github.efrul.ozersheli.widgets.OzerGlanceTheme
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.designsystem.R as DsR

/**
 * The command bar widget (4x1): "+" quick create, "מה לעשות?" opens the assistant with the keyboard, and the mic
 * opens it listening (docs/design/widgets.md). It shows no data, so it never needs refreshing.
 */
class CommandBarWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { OzerGlanceTheme { CommandBarContent() } }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent { OzerGlanceTheme { CommandBarContent() } }
    }
}

class CommandBarWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CommandBarWidget()
}

@Composable
private fun CommandBarContent() {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val showPlus = LocalSize.current.width >= 220.dp
    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(colors.widgetBackground)
            .cornerRadius(R.dimen.widget_radius)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showPlus) {
            CircleIconButton(
                imageProvider = ImageProvider(DsR.drawable.ic_add),
                contentDescription = context.getString(R.string.widget_plus),
                onClick = actionStartActivity(WidgetIntents.openAssistant(context, WidgetIntents.MODE_CREATE)),
                backgroundColor = null,
                contentColor = colors.onSurfaceVariant,
            )
        } else {
            Spacer(GlanceModifier.width(10.dp))
        }
        Box(
            modifier = GlanceModifier
                .defaultWeight()
                .fillMaxHeight()
                .clickable(actionStartActivity(WidgetIntents.openAssistant(context, WidgetIntents.MODE_TYPE)))
                .semantics { contentDescription = context.getString(R.string.widget_type) },
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = context.getString(R.string.widget_command_placeholder),
                style = TextStyle(color = colors.onSurfaceVariant, fontSize = 16.sp),
                maxLines = 1,
            )
        }
        CircleIconButton(
            imageProvider = ImageProvider(DsR.drawable.ic_mic_fill),
            contentDescription = context.getString(R.string.widget_mic),
            onClick = actionStartActivity(WidgetIntents.openAssistant(context, WidgetIntents.MODE_LISTEN)),
            backgroundColor = colors.primary,
            contentColor = colors.onPrimary,
        )
    }
}
