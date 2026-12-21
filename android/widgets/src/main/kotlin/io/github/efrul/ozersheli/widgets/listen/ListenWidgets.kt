package io.github.efrul.ozersheli.widgets.listen

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetContact
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.AccentButton
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.largeText
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * What a widget that listens for one tool listens for (U35, docs/design/widgets.md): the action of the catalog it runs
 * (`ActionDoes.Listen`), so the assistant sends what is said to that tool only, and how it asks.
 */
internal enum class Listening(
    val actionId: String,
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
    @StringRes val prompt: Int,
) {
    DICTATE(ActionCatalog.DICTATE, OzerIcons.Note, R.string.widget_dictate_label, R.string.widget_dictate_prompt),
    DIAL(ActionCatalog.DIAL, OzerIcons.Call, R.string.widget_dial_label, R.string.widget_dial_prompt),
    SONG(ActionCatalog.SONG, OzerIcons.Music, R.string.widget_song_label, R.string.widget_song_prompt),
    ;

    /** Opens the assistant listening for this tool: only the action's id goes in the intent. */
    fun intent(context: Context) = WidgetIntents.runAction(context, actionId)
}

/** The base of the three: the instance's style, and [content] in it. */
abstract class ListenWidget internal constructor(private val listening: Listening) : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val settings = context.widgetDependencies().settings
        val initial = settings.appearance.first()
        val initialDirect = settings.assistant.first().directCalls
        provideContent {
            val appearance by settings.appearance.collectAsState(initial)
            val direct by remember { settings.assistant.map { it.directCalls } }.collectAsState(initialDirect)
            val chosen = WidgetSettings.from(currentState())
            WidgetTheme(chosen, appearance) { ListenContent(listening, chosen, direct && canCall(context)) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val sample = WidgetSettings(contacts = sampleContacts(context))
        provideContent {
            WidgetTheme(WidgetSettings(), AppearanceSettings()) { ListenContent(listening, sample, direct = false) }
        }
    }

    internal companion object {
        val SINGLE = DpSize(40.dp, 40.dp)
        val BAR = DpSize(180.dp, 40.dp)

        /** "חיוג" with its contacts: a bar and a row of contacts under it need a bit more than two rows' minimum. */
        val CARD = DpSize(250.dp, 130.dp)
    }
}

/** "הכתבה" (1×1): listens for a new note right away. */
class DictateWidget : ListenWidget(Listening.DICTATE) {
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SINGLE))
}

/** "חיוג" (1×1, 4×1, 4×2): listens for the name of a contact; at 4×2 the contacts chosen in its configuration too. */
class DialWidget : ListenWidget(Listening.DIAL) {
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SINGLE, BAR, CARD))
}

/** "שיר" (4×1): listens for a song, a singer or an album, to play in the music player. */
class SongWidget : ListenWidget(Listening.SONG) {
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(BAR))
}

class DictateWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DictateWidget()
}

class DialWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DialWidget()
}

class SongWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SongWidget()
}

@Composable
private fun ListenContent(listening: Listening, settings: WidgetSettings, direct: Boolean) {
    val size = LocalSize.current
    val card = size.height >= ListenWidget.CARD.height && size.width >= ListenWidget.CARD.width
    when {
        listening == Listening.DIAL && card -> DialCard(settings.contacts, direct)

        size.width >= ListenWidget.BAR.width ->
            WidgetFrame(GlanceModifier.padding(horizontal = 4.dp), pill = true) { ListenBar(listening) }

        else -> ListenButton(listening, settings)
    }
}

/** Whether a call can go out at once: "חיוג ישיר" also needs `CALL_PHONE`, else the dialer opens with the number. */
private fun canCall(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

/** Calls [contact]: at once with [direct] ("חיוג ישיר"), else in the dialer, as `phone.dial` does. */
internal fun callIntent(contact: WidgetContact, direct: Boolean): Intent =
    Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", contact.number, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/**
 * "חיוג" at 4×2, as in the sketch `widgets-act`: its name, the bar that listens for a contact, and the chosen contacts,
 * each a letter in a shape over the name. Without any, a line says where to choose them.
 */
@Composable
private fun DialCard(contacts: List<WidgetContact>, direct: Boolean) {
    val context = LocalContext.current
    val palette = widgetPalette
    val large = largeText()
    WidgetFrame(GlanceModifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
        Column(GlanceModifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!large) {
                    Image(
                        provider = ImageProvider(OzerIcons.Call),
                        contentDescription = null,
                        modifier = GlanceModifier.size(18.dp),
                        colorFilter = ColorFilter.tint(palette.content),
                    )
                    Spacer(GlanceModifier.width(6.dp))
                }
                Text(
                    text = context.getString(R.string.widget_dial_label),
                    style = WidgetText.title(palette.content, 15.sp),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.height(6.dp))
            ItemSurface(GlanceModifier.fillMaxWidth().height(48.dp), pill = true) {
                ListenBar(Listening.DIAL, mic = 40.dp, onItem = true)
            }
            Spacer(GlanceModifier.height(6.dp))
            if (contacts.isEmpty()) {
                Box(GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                    Text(
                        text = context.getString(R.string.widget_dial_choose),
                        style = WidgetText.label(palette.contentVariant).copy(textAlign = TextAlign.Center),
                        maxLines = 2,
                    )
                }
            } else {
                Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                    contacts.take(WidgetSettings.MAX_CONTACTS).forEachIndexed { index, contact ->
                        ContactButton(contact, index, direct, GlanceModifier.defaultWeight())
                    }
                    repeat(WidgetSettings.MAX_CONTACTS - contacts.size.coerceAtMost(WidgetSettings.MAX_CONTACTS)) {
                        Spacer(GlanceModifier.defaultWeight())
                    }
                }
            }
        }
    }
}

/** One contact: the first letter of the name in the [index]-th container color, over the name. */
@Composable
private fun ContactButton(contact: WidgetContact, index: Int, direct: Boolean, modifier: GlanceModifier) {
    val context = LocalContext.current
    val palette = widgetPalette
    val (tone, onTone) = palette.container(index)
    Column(
        modifier = modifier.tapTarget(
            actionStartActivity(callIntent(contact, direct)),
            context.getString(R.string.widget_dial_contact, contact.name),
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier
                .size(36.dp)
                .background(
                    imageProvider = ImageProvider(R.drawable.widget_shape_circle),
                    alpha = tone.alpha,
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.tint(tone.color),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = contact.name.take(1), style = WidgetText.title(onTone, 16.sp), maxLines = 1)
        }
        Spacer(GlanceModifier.height(2.dp))
        Text(
            text = contact.name,
            style = WidgetText.label(palette.content, 12.sp).copy(textAlign = TextAlign.Center),
            maxLines = 1,
        )
    }
}

/** The picker preview's contacts (Android 15+), from the sketch. */
private fun sampleContacts(context: Context): List<WidgetContact> =
    context.resources.getStringArray(R.array.widget_sample_contacts).mapIndexed { index, name ->
        WidgetContact(name, "0500000${index}0")
    }

/** 1×1: the tool's icon in an M3E shape, with a mic, so it is clear that it listens. */
@Composable
private fun ListenButton(listening: Listening, settings: WidgetSettings) {
    val context = LocalContext.current
    val palette = widgetPalette
    val kind = if (listening == Listening.DIAL) WidgetKind.DIAL else WidgetKind.DICTATE
    WidgetFrame(
        modifier = GlanceModifier.tapTarget(
            actionStartActivity(listening.intent(context)),
            context.getString(listening.label),
        ),
        shape = settings.shape ?: kind.defaultShape,
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                provider = ImageProvider(listening.icon),
                contentDescription = null,
                modifier = GlanceModifier.size(26.dp),
                colorFilter = ColorFilter.tint(palette.accent),
            )
            Image(
                provider = ImageProvider(OzerIcons.MicFilled),
                contentDescription = null,
                modifier = GlanceModifier.size(16.dp),
                colorFilter = ColorFilter.tint(palette.accent),
            )
        }
    }
}

/**
 * 4×1: a bar that asks ("איזה שיר לנגן?"), with the tool's icon and the mic, as the command bar, on the pill it is put
 * on: the widget's own, or an item's ([onItem]). The whole bar starts listening. With large text the icon makes room
 * for the question.
 */
@Composable
private fun ListenBar(listening: Listening, mic: Dp = 48.dp, onItem: Boolean = false) {
    val context = LocalContext.current
    val palette = widgetPalette
    val listen = actionStartActivity(listening.intent(context))
    val text = if (onItem) palette.onItem else palette.content
    val icon = if (onItem) palette.onItemVariant else palette.contentVariant
    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .padding(horizontal = 4.dp)
            .tapTarget(listen, context.getString(listening.prompt)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!largeText()) {
            Spacer(GlanceModifier.width(8.dp))
            Image(
                provider = ImageProvider(listening.icon),
                contentDescription = null,
                modifier = GlanceModifier.size(22.dp),
                colorFilter = ColorFilter.tint(icon),
            )
        }
        Spacer(GlanceModifier.width(10.dp))
        Box(GlanceModifier.defaultWeight().fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
            Text(
                text = context.getString(listening.prompt),
                style = WidgetText.body(text, 16.sp),
                maxLines = 1,
            )
        }
        AccentButton(
            icon = OzerIcons.MicFilled,
            description = context.getString(listening.label),
            onClick = listen,
            size = mic,
        )
    }
}
