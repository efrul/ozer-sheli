package io.github.efrul.ozersheli.widgets.config

import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.actions.MyActionsWidget
import io.github.efrul.ozersheli.widgets.actions.MyActionsWidgetReceiver
import io.github.efrul.ozersheli.widgets.capture.QuickCaptureWidget
import io.github.efrul.ozersheli.widgets.capture.QuickCaptureWidgetReceiver
import io.github.efrul.ozersheli.widgets.commandbar.CommandBarWidget
import io.github.efrul.ozersheli.widgets.commandbar.CommandBarWidgetReceiver
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDateWidget
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDateWidgetReceiver
import io.github.efrul.ozersheli.widgets.list.ListWidget
import io.github.efrul.ozersheli.widgets.list.ListWidgetReceiver
import io.github.efrul.ozersheli.widgets.listen.DialWidget
import io.github.efrul.ozersheli.widgets.listen.DialWidgetReceiver
import io.github.efrul.ozersheli.widgets.listen.DictateWidget
import io.github.efrul.ozersheli.widgets.listen.DictateWidgetReceiver
import io.github.efrul.ozersheli.widgets.listen.SongWidget
import io.github.efrul.ozersheli.widgets.listen.SongWidgetReceiver
import io.github.efrul.ozersheli.widgets.minyan.MinyanimWidget
import io.github.efrul.ozersheli.widgets.minyan.MinyanimWidgetReceiver
import io.github.efrul.ozersheli.widgets.month.MonthWidget
import io.github.efrul.ozersheli.widgets.month.MonthWidgetReceiver
import io.github.efrul.ozersheli.widgets.nextup.NextUpWidget
import io.github.efrul.ozersheli.widgets.nextup.NextUpWidgetReceiver
import io.github.efrul.ozersheli.widgets.note.NoteWidget
import io.github.efrul.ozersheli.widgets.note.NoteWidgetReceiver
import io.github.efrul.ozersheli.widgets.note.NotesWidget
import io.github.efrul.ozersheli.widgets.note.NotesWidgetReceiver
import io.github.efrul.ozersheli.widgets.suggest.SuggestionsWidget
import io.github.efrul.ozersheli.widgets.suggest.SuggestionsWidgetReceiver
import io.github.efrul.ozersheli.widgets.zmanim.ZmanimWidget
import io.github.efrul.ozersheli.widgets.zmanim.ZmanimWidgetReceiver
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
    /** What it is for, as the launcher's own list says it. */
    @StringRes val description: Int,
    val previewSize: DpSize,
    val defaultShape: WidgetShape? = null,
    val categories: Int = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
    private val create: () -> GlanceAppWidget,
) {
    COMMAND_BAR(
        receiver = CommandBarWidgetReceiver::class,
        label = R.string.widget_command_bar_label,
        description = R.string.widget_command_bar_description,
        previewSize = DpSize(300.dp, 72.dp),
        create = ::CommandBarWidget,
    ),
    QUICK_CAPTURE(
        receiver = QuickCaptureWidgetReceiver::class,
        label = R.string.widget_capture_label,
        description = R.string.widget_capture_description,
        previewSize = DpSize(170.dp, 170.dp),
        defaultShape = WidgetShape.COOKIE,
        create = ::QuickCaptureWidget,
    ),
    LIST(
        receiver = ListWidgetReceiver::class,
        label = R.string.widget_list_label,
        description = R.string.widget_list_description,
        previewSize = DpSize(300.dp, 210.dp),
        create = ::ListWidget,
    ),
    NOTE(
        receiver = NoteWidgetReceiver::class,
        label = R.string.widget_note_label,
        description = R.string.widget_note_description,
        previewSize = DpSize(170.dp, 170.dp),
        create = ::NoteWidget,
    ),
    NOTES(
        receiver = NotesWidgetReceiver::class,
        label = R.string.widget_notes_label,
        description = R.string.widget_notes_description,
        previewSize = DpSize(300.dp, 210.dp),
        create = ::NotesWidget,
    ),
    NEXT_UP(
        receiver = NextUpWidgetReceiver::class,
        label = R.string.widget_next_up_label,
        description = R.string.widget_next_up_description,
        previewSize = DpSize(300.dp, 210.dp),
        categories = HOME_AND_LOCK_SCREEN,
        create = ::NextUpWidget,
    ),
    HEBREW_DATE(
        receiver = HebrewDateWidgetReceiver::class,
        label = R.string.widget_hebrew_date_label,
        description = R.string.widget_hebrew_date_description,
        previewSize = DpSize(300.dp, 80.dp),
        defaultShape = WidgetShape.CIRCLE,
        categories = HOME_AND_LOCK_SCREEN,
        create = ::HebrewDateWidget,
    ),

    // Home screen only: its actions run requests, which should not start from the lock screen.
    SUGGESTIONS(
        receiver = SuggestionsWidgetReceiver::class,
        label = R.string.widget_suggestions_label,
        description = R.string.widget_suggestions_description,
        previewSize = DpSize(300.dp, 96.dp),
        create = ::SuggestionsWidget,
    ),

    // Home screen only, as the suggested actions: a tap runs an action.
    MY_ACTIONS(
        receiver = MyActionsWidgetReceiver::class,
        label = R.string.widget_actions_label,
        description = R.string.widget_actions_description,
        previewSize = DpSize(170.dp, 170.dp),
        defaultShape = WidgetShape.COOKIE,
        create = ::MyActionsWidget,
    ),

    // The three that listen for one tool (U35): home screen only, since what is said runs.
    DICTATE(
        receiver = DictateWidgetReceiver::class,
        label = R.string.widget_dictate_label,
        description = R.string.widget_dictate_description,
        previewSize = DpSize(110.dp, 110.dp),
        defaultShape = WidgetShape.CIRCLE,
        create = ::DictateWidget,
    ),
    DIAL(
        receiver = DialWidgetReceiver::class,
        label = R.string.widget_dial_label,
        description = R.string.widget_dial_description,
        previewSize = DpSize(300.dp, 72.dp),
        defaultShape = WidgetShape.CIRCLE,
        create = ::DialWidget,
    ),
    SONG(
        receiver = SongWidgetReceiver::class,
        label = R.string.widget_song_label,
        description = R.string.widget_song_description,
        previewSize = DpSize(300.dp, 72.dp),
        create = ::SongWidget,
    ),
    ZMANIM(
        receiver = ZmanimWidgetReceiver::class,
        label = R.string.widget_zmanim_label,
        description = R.string.widget_zmanim_description,
        previewSize = DpSize(300.dp, 190.dp),
        categories = HOME_AND_LOCK_SCREEN,
        create = ::ZmanimWidget,
    ),
    MINYANIM(
        receiver = MinyanimWidgetReceiver::class,
        label = R.string.widget_minyanim_label,
        description = R.string.widget_minyanim_description,
        previewSize = DpSize(300.dp, 170.dp),
        categories = HOME_AND_LOCK_SCREEN,
        create = ::MinyanimWidget,
    ),

    // Home screen only: it names the user's events by their dots.
    MONTH(
        receiver = MonthWidgetReceiver::class,
        label = R.string.widget_month_label,
        description = R.string.widget_month_description,
        previewSize = DpSize(300.dp, 270.dp),
        create = ::MonthWidget,
    ),
    ;

    /** A new instance of the widget, to update or render it. */
    fun widget(): GlanceAppWidget = create()

    /** Its receiver as Android names it, to ask the launcher to add the widget. */
    fun component(context: Context): ComponentName = ComponentName(context, receiver.java)

    companion object {
        fun of(provider: ComponentName?): WidgetKind? =
            entries.firstOrNull { it.receiver.java.name == provider?.className }
    }
}

private const val HOME_AND_LOCK_SCREEN =
    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
