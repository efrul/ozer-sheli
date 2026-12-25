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
import androidx.compose.ui.unit.TextUnit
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
import androidx.glance.text.FontWeight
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
import io.github.efrul.ozersheli.widgets.style.CellGrid
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.TextRoom
import io.github.efrul.ozersheli.widgets.style.Tiles
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetHeader
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.largestText
import io.github.efrul.ozersheli.widgets.style.rememberTextRoom
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * What a widget that listens for one tool listens for (U35, docs/design/widgets.md): the action of the catalog it runs
 * (`ActionDoes.Listen`), so the assistant sends what is said to that tool only, and how it asks.
 *
 * @property icon beside its words; [alone], the filled one, is all of a 1×1 widget.
 */
internal enum class Listening(
    val actionId: String,
    @DrawableRes val icon: Int,
    @DrawableRes val alone: Int,
    @StringRes val label: Int,
    @StringRes val prompt: Int,
) {
    DICTATE(
        ActionCatalog.DICTATE,
        OzerIcons.Dictate,
        OzerIcons.Dictate,
        R.string.widget_dictate_label,
        R.string.widget_dictate_prompt,
    ),
    DIAL(
        ActionCatalog.DIAL,
        OzerIcons.Call,
        OzerIcons.CallFilled,
        R.string.widget_dial_label,
        R.string.widget_dial_prompt,
    ),
    SONG(
        ActionCatalog.SONG,
        OzerIcons.Music,
        OzerIcons.Music,
        R.string.widget_song_label,
        R.string.widget_song_prompt,
    ),
    ;

    /** Opens the assistant listening for this tool: only the action's id goes in the intent. */
    fun intent(context: Context) = WidgetIntents.runAction(context, actionId)
}

/** The base of the three: the instance's style, and [content] in it. */
abstract class ListenWidget internal constructor(private val listening: Listening) : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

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
}

/** "הכתבה": listens for a new note right away. An icon in a shape, with its name where it is wider. */
class DictateWidget : ListenWidget(Listening.DICTATE)

/**
 * "חיוג": listens for the name of a contact. An icon in a shape, a bar that asks where there is room for the question,
 * and from two rows of cells the contacts chosen in its configuration too.
 */
class DialWidget : ListenWidget(Listening.DIAL)

/** "שיר" (4×1): listens for a song, a singer or an album, to play in the music player. */
class SongWidget : ListenWidget(Listening.SONG)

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
    val wide = size.width >= size.height * WIDE
    when {
        listening == Listening.DIAL && size.width >= CARD.width && size.height >= CARD.height ->
            DialCard(settings.contacts, direct, size)

        // A bar in a square is a small line in the middle of an oval.
        !wide -> ListenButton(listening, settings)

        listening == Listening.DICTATE || size.width < BAR -> ListenPill(listening)

        else -> WidgetFrame(GlanceModifier.padding(horizontal = 4.dp), pill = true) {
            ListenBar(listening, room = size.width - 8.dp)
        }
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
 * "חיוג" from two rows of cells, as in the sketch `widgets-act`: its name where there is room for it, the bar that listens
 * for a contact, and the chosen contacts, each a letter in a circle over the name, as large as fits. Without any, a line
 * says where to choose them.
 */
@Composable
private fun DialCard(contacts: List<WidgetContact>, direct: Boolean, size: DpSize) {
    val context = LocalContext.current
    val palette = widgetPalette
    val room = rememberTextRoom()
    val inner = DpSize(size.width - 20.dp, size.height - 16.dp)
    val names = contacts.take(WidgetSettings.MAX_CONTACTS).map { it.name }
    val header = room.line(15.sp, FontWeight.Bold) + 6.dp
    val under = DpSize(inner.width, inner.height - MIC_BAR - 6.dp)
    val titled = DpSize(under.width, under.height - header)
    val most = ContactFit.of(names, under, room)
    val fit = ContactFit.of(names, titled, room)
    // The title makes room for more contacts, and is not needed where the bar itself says it.
    val title = asks(Listening.DIAL, inner.width, DIAL_MIC) &&
        fit.grid.cells.coerceAtMost(names.size) >= most.grid.cells.coerceAtMost(names.size)
    val shown = if (title) fit else most
    WidgetFrame(GlanceModifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
        Column(GlanceModifier.fillMaxSize()) {
            if (title) {
                WidgetHeader(
                    icon = OzerIcons.Call,
                    title = context.getString(R.string.widget_dial_label),
                    onClick = actionStartActivity(Listening.DIAL.intent(context)),
                    room = inner.width,
                    size = 15,
                )
                Spacer(GlanceModifier.height(6.dp))
            }
            ItemSurface(GlanceModifier.fillMaxWidth().height(MIC_BAR), pill = true) {
                ListenBar(Listening.DIAL, room = inner.width, mic = DIAL_MIC, onItem = true)
            }
            Spacer(GlanceModifier.height(6.dp))
            if (contacts.isEmpty()) {
                val choose = context.getString(R.string.widget_dial_choose)
                val text = largestText(11, 14) {
                    val height = (if (title) titled else under).height
                    room.height(choose, it, FontWeight.Medium, inner.width) <= height &&
                        room.wordWidth(choose, it, FontWeight.Medium) <= inner.width
                }
                Box(GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                    Text(
                        text = choose,
                        style = WidgetText.label(palette.contentVariant, text).copy(textAlign = TextAlign.Center),
                    )
                }
            } else {
                Tiles(contacts.take(WidgetSettings.MAX_CONTACTS), shown.grid, 4.dp, aligned = true) {
                        index,
                        contact,
                        it,
                    ->
                    ContactButton(contact, index, direct, shown, it)
                }
            }
        }
    }
}

/** How the contacts are set out: their [grid], the size of a circle and the size of a name. */
private data class ContactFit(val grid: CellGrid, val circle: Dp, val text: TextUnit) {
    companion object {
        /** The most of [names] in [size], whole when they can be, and then with the largest circles. */
        fun of(names: List<String>, size: DpSize, room: TextRoom): ContactFit {
            fun whole(text: TextUnit, width: Dp) = names.all { room.width(it, text, FontWeight.Medium) <= width }
            fun circle(grid: CellGrid, text: TextUnit) = minOf(
                grid.cell.height - room.line(text, FontWeight.Medium) - UNDER_CIRCLE * 2,
                grid.cell.width,
                LARGEST,
            )

            val count = names.size.coerceAtLeast(1)
            val grids = CellGrid.choices(count, size, 4.dp).filter { circle(it, LEAST_NAME) >= CIRCLE }
            val grid = grids.maxWithOrNull(
                compareBy(
                    { whole(LEAST_NAME, it.cell.width) },
                    { it.cells.coerceAtMost(count) },
                    { circle(it, LEAST_NAME) },
                    { it.columns },
                ),
            ) ?: CellGrid(1, 1, size)
            val text = largestText(12, 16) { circle(grid, it) >= CIRCLE && whole(it, grid.cell.width) }
            return ContactFit(grid, circle(grid, text).coerceAtLeast(0.dp), text)
        }

        private val CIRCLE = 36.dp
        private val LARGEST = 64.dp
        private val LEAST_NAME = 12.sp
    }
}

/** One contact: the first letter of the name in the [index]-th container color, over the name. */
@Composable
private fun ContactButton(
    contact: WidgetContact,
    index: Int,
    direct: Boolean,
    fit: ContactFit,
    modifier: GlanceModifier,
) {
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
                .size(fit.circle)
                .background(
                    imageProvider = ImageProvider(R.drawable.widget_shape_circle),
                    alpha = tone.alpha,
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.tint(tone.color),
                ),
            contentAlignment = Alignment.Center,
        ) {
            val letter = (fit.circle.value * LETTER / LocalContext.current.resources.configuration.fontScale).sp
            Text(text = contact.name.take(1), style = WidgetText.title(onTone, letter), maxLines = 1)
        }
        Spacer(GlanceModifier.height(UNDER_CIRCLE))
        Text(
            text = contact.name,
            style = WidgetText.label(palette.content, fit.text).copy(textAlign = TextAlign.Center),
            maxLines = 1,
        )
    }
}

/** The picker preview's contacts (Android 15+), from the sketch. */
private fun sampleContacts(context: Context): List<WidgetContact> =
    context.resources.getStringArray(R.array.widget_sample_contacts).mapIndexed { index, name ->
        WidgetContact(name, "0500000${index}0")
    }

/** About a square: the tool's icon in an M3E shape, as the icon it can also be on the home screen. */
@Composable
private fun ListenButton(listening: Listening, settings: WidgetSettings) {
    val context = LocalContext.current
    val kind = if (listening == Listening.DIAL) WidgetKind.DIAL else WidgetKind.DICTATE
    WidgetFrame(
        modifier = GlanceModifier.tapTarget(
            actionStartActivity(listening.intent(context)),
            context.getString(listening.label),
        ),
        shape = settings.shape ?: kind.defaultShape,
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(listening.alone),
            contentDescription = null,
            modifier = GlanceModifier.size(LocalSize.current.run { minOf(width, height) } * ICON),
            colorFilter = ColorFilter.tint(widgetPalette.accent),
        )
    }
}

/** Wider than high, with no room for a question: the tool's icon and its name in a pill. */
@Composable
private fun ListenPill(listening: Listening) {
    val context = LocalContext.current
    val palette = widgetPalette
    val size = LocalSize.current
    val room = rememberTextRoom()
    val label = context.getString(listening.label)
    val icon = minOf(size.height * PILL_ICON, 40.dp)
    val text = largestText(12, 24) {
        room.width(label, it, FontWeight.Bold) <= size.width - icon - 36.dp &&
            room.line(it) <= size.height * PILL_ICON * 1.5f
    }
    WidgetFrame(
        modifier = GlanceModifier.tapTarget(actionStartActivity(listening.intent(context)), label),
        pill = true,
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                provider = ImageProvider(listening.alone),
                contentDescription = null,
                modifier = GlanceModifier.size(icon),
                colorFilter = ColorFilter.tint(palette.accent),
            )
            Spacer(GlanceModifier.width(8.dp))
            Text(text = label, style = WidgetText.title(palette.content, text), maxLines = 1)
        }
    }
}

/**
 * A bar that asks ("איזה שיר לנגן?"), with the tool's icon and the mic, as the command bar, on the pill it is put on: the
 * widget's own, or an item's ([onItem]). The whole bar starts listening. In its [room] the icon makes way for the
 * question, and the question for the tool's name.
 */
@Composable
private fun ListenBar(listening: Listening, room: Dp, mic: Dp = 48.dp, onItem: Boolean = false) {
    val context = LocalContext.current
    val palette = widgetPalette
    val texts = rememberTextRoom()
    val width = room - mic - BAR_SIDES
    val words = context.getString(if (asks(listening, room, mic)) listening.prompt else listening.label)
    val size = largestText(13, 16) { texts.width(words, it) <= width }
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
        if (texts.width(words, size) + 30.dp <= width) {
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
            Text(text = words, style = WidgetText.body(text, size), maxLines = 1)
        }
        AccentButton(
            icon = OzerIcons.MicFilled,
            description = context.getString(listening.label),
            onClick = listen,
            size = mic,
        )
    }
}

/** Whether a bar of [room] with a [mic] has room for the question. */
@Composable
private fun asks(listening: Listening, room: Dp, mic: Dp): Boolean =
    rememberTextRoom().width(LocalContext.current.getString(listening.prompt), 13.sp) <= room - mic - BAR_SIDES

/** From this width a bar asks its question, and from this size "חיוג" shows contacts. */
private val BAR = 180.dp
private val CARD = DpSize(110.dp, 130.dp)
private val MIC_BAR = 48.dp
private val DIAL_MIC = 40.dp
private val UNDER_CIRCLE = 2.dp
private val BAR_SIDES = 18.dp

/** So much wider than high, an icon in a shape would leave most of the widget empty. */
private const val WIDE = 1.3f

/** The icon in a shape, of the shape's side; in a pill, of its height; and the letter in a contact's circle. */
private const val ICON = 0.46f
private const val PILL_ICON = 0.36f
private const val LETTER = 0.44f
