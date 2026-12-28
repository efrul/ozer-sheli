package io.github.efrul.ozersheli.widgets.style

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.components.CircleIconButton
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.config.WidgetShape

/** The drawable of a 1×1 / 2×2 shape, filled or (outline style) stroked. Shapes keep their aspect ratio. */
@DrawableRes
internal fun WidgetShape.drawable(outline: Boolean): Int = when (this) {
    WidgetShape.ROUNDED -> if (outline) R.drawable.widget_shape_square_outline else R.drawable.widget_shape_square
    WidgetShape.CIRCLE -> if (outline) R.drawable.widget_shape_circle_outline else R.drawable.widget_shape_circle
    WidgetShape.COOKIE -> if (outline) R.drawable.widget_shape_cookie_outline else R.drawable.widget_shape_cookie
    WidgetShape.ARCH -> if (outline) R.drawable.widget_shape_arch_outline else R.drawable.widget_shape_arch
}

/**
 * The widget's background and root: fills the cell with the system corner radius, or, with [shape], draws an M3E
 * shape centered in the cell; [pill] makes a fully rounded bar. The background is a tinted white drawable, so the
 * corners are round on every Android version and the transparent style can set its alpha. [fill] replaces the
 * style's background (a note keeps its own color).
 */
@Composable
internal fun WidgetFrame(
    modifier: GlanceModifier = GlanceModifier,
    shape: WidgetShape? = null,
    pill: Boolean = false,
    fill: Tone? = null,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable () -> Unit,
) {
    val palette = widgetPalette
    val tone = fill ?: palette.background
    val outline = palette.outline && fill == null
    val drawable = when {
        shape != null -> shape.drawable(outline)
        pill -> if (outline) R.drawable.widget_pill_outline else R.drawable.widget_pill
        else -> if (outline) R.drawable.widget_bg_outline else R.drawable.widget_bg_fill
    }
    val root = GlanceModifier.fillMaxSize().appWidgetBackground()
    val rounded = when {
        shape != null -> root
        pill -> root.cornerRadius(PILL_RADIUS)
        else -> root.cornerRadius(R.dimen.widget_radius)
    }
    Box(
        modifier = rounded
            .background(
                imageProvider = ImageProvider(drawable),
                alpha = tone.alpha,
                contentScale = if (shape != null) ContentScale.Fit else ContentScale.FillBounds,
                colorFilter = ColorFilter.tint(tone.color),
            )
            .then(modifier),
        contentAlignment = contentAlignment,
        content = content,
    )
}

/** Where a row sits in a segmented list: large outer corners, small inner ones. */
internal enum class ItemPosition(@DrawableRes val drawable: Int) {
    SINGLE(R.drawable.widget_item_single),
    FIRST(R.drawable.widget_item_first),
    MIDDLE(R.drawable.widget_item_middle),
    LAST(R.drawable.widget_item_last),
    ;

    companion object {
        fun of(index: Int, count: Int): ItemPosition = when {
            count <= 1 -> SINGLE
            index == 0 -> FIRST
            index == count - 1 -> LAST
            else -> MIDDLE
        }
    }
}

/** A row or button surface inside a widget, in the style's item color. [pill] makes it fully rounded. */
@Composable
internal fun ItemSurface(
    modifier: GlanceModifier = GlanceModifier,
    position: ItemPosition = ItemPosition.SINGLE,
    pill: Boolean = false,
    tone: Tone? = null,
    contentAlignment: Alignment = Alignment.CenterStart,
    content: @Composable () -> Unit,
) {
    val item = tone ?: widgetPalette.item
    Box(
        modifier = modifier.background(
            imageProvider = ImageProvider(if (pill) R.drawable.widget_pill else position.drawable),
            alpha = item.alpha,
            colorFilter = ColorFilter.tint(item.color),
        ),
        contentAlignment = contentAlignment,
        content = content,
    )
}

/** An icon in a circle, as everywhere in the app; [index] picks the color of the circle. */
@Composable
internal fun RoundIcon(@DrawableRes icon: Int, index: Int, size: Dp, modifier: GlanceModifier = GlanceModifier) {
    val (tone, onTone) = widgetPalette.container(index)
    Box(
        modifier = modifier
            .size(size)
            .background(
                imageProvider = ImageProvider(R.drawable.widget_shape_circle),
                alpha = tone.alpha,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(tone.color),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = null,
            modifier = GlanceModifier.size(size * ICON_RATIO),
            colorFilter = ColorFilter.tint(onTone),
        )
    }
}

/** "+", which writes something new: a rounded square, as the app's floating button. */
@Composable
internal fun AddButton(
    description: String,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
    size: Dp = 44.dp,
) {
    val (tone, onTone) = widgetPalette.highlight
    Box(
        modifier = modifier
            .size(size)
            .background(
                imageProvider = ImageProvider(R.drawable.widget_add),
                alpha = tone.alpha,
                colorFilter = ColorFilter.tint(tone.color),
            )
            .cornerRadius(ADD_RADIUS)
            .tapTarget(onClick, description),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(OzerIcons.Add),
            contentDescription = null,
            modifier = GlanceModifier.size(24.dp),
            colorFilter = ColorFilter.tint(onTone),
        )
    }
}

/** A filled circle button in the style's accent (the mic). */
@Composable
internal fun AccentButton(
    @DrawableRes icon: Int,
    description: String,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
    size: Dp = 48.dp,
) {
    val palette = widgetPalette
    CircleIconButton(
        imageProvider = ImageProvider(icon),
        contentDescription = description,
        onClick = onClick,
        modifier = modifier.size(size),
        backgroundColor = palette.accent,
        contentColor = palette.onAccent,
    )
}

/** A plain icon button in the content color. */
@Composable
internal fun PlainIconButton(
    @DrawableRes icon: Int,
    description: String,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
    color: ColorProvider = widgetPalette.content,
) {
    CircleIconButton(
        imageProvider = ImageProvider(icon),
        contentDescription = description,
        onClick = onClick,
        modifier = modifier,
        backgroundColor = null,
        contentColor = color,
    )
}

/**
 * A widget's title row in [room]: its icon and name, opening [onClick], then [details] (a date, how much is done; the
 * first of them that fits) and [trailing] at the end ("+"), which takes [button]. The icon is the first to make room,
 * then the details, and the name is as large as fits, up to [size].
 */
@Composable
internal fun WidgetHeader(
    @DrawableRes icon: Int,
    title: String,
    onClick: Action,
    room: Dp,
    modifier: GlanceModifier = GlanceModifier,
    size: Int = 17,
    details: List<String> = emptyList(),
    button: Dp = 0.dp,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = widgetPalette
    val text = rememberTextRoom()
    val left = room - button
    val name = largestText(SMALLEST_TITLE, size) { text.width(title, it, FontWeight.Bold) <= left }
    val small = (size - 4).coerceAtLeast(12).sp
    val beside = left - text.width(title, name, FontWeight.Bold)
    val detail = details.firstOrNull { text.width(it, small, FontWeight.Medium) + DETAIL_GAP * 2 <= beside }
    val taken = detail?.let { text.width(it, small, FontWeight.Medium) + DETAIL_GAP * 2 } ?: 0.dp
    val picture = (size + 5).dp
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = GlanceModifier.defaultWeight().tapTarget(onClick, title),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (picture + TITLE_GAP <= beside - taken) {
                Image(
                    provider = ImageProvider(icon),
                    contentDescription = null,
                    modifier = GlanceModifier.size(picture),
                    colorFilter = ColorFilter.tint(palette.content),
                )
                Spacer(GlanceModifier.width(TITLE_GAP))
            }
            Text(text = title, style = WidgetText.title(palette.content, name), maxLines = 1)
        }
        if (detail != null) {
            Text(
                text = detail,
                style = WidgetText.label(palette.contentVariant, small),
                maxLines = 1,
                modifier = GlanceModifier.padding(horizontal = DETAIL_GAP),
            )
        }
        trailing?.invoke()
    }
}

/**
 * What a widget shows when it has nothing to show, in [room]: an icon and a hint, which make room in a small one, and a
 * line; the whole area opens [onClick].
 */
@Composable
internal fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    hint: String,
    onClick: Action,
    room: DpSize,
    modifier: GlanceModifier = GlanceModifier,
) {
    val palette = widgetPalette
    val text = rememberTextRoom()
    val width = room.width - EMPTY_SIDES * 2
    val left = room.height - EMPTY_SIDES * 2 - text.height(title, EMPTY_TITLE, width = width)
    val hinted = left - text.height(hint, EMPTY_HINT, FontWeight.Medium, width)
    Column(
        modifier = modifier.fillMaxSize().padding(EMPTY_SIDES).tapTarget(onClick, hint),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hinted >= EMPTY_ICON + TITLE_GAP) {
            Image(
                provider = ImageProvider(icon),
                contentDescription = null,
                modifier = GlanceModifier.size(EMPTY_ICON),
                colorFilter = ColorFilter.tint(palette.content),
            )
            Spacer(GlanceModifier.height(TITLE_GAP))
        }
        Text(text = title, style = WidgetText.body(palette.content, EMPTY_TITLE).copy(textAlign = TextAlign.Center))
        if (hinted >= 0.dp) {
            Text(
                text = hint,
                style = WidgetText.label(palette.contentVariant, EMPTY_HINT).copy(textAlign = TextAlign.Center),
            )
        }
    }
}

/**
 * Whether the system font is so large that the text is tight in a widget, whose cells do not grow with it. What is
 * secondary then makes room, a header's icon or a line of detail, so that no text is cut (docs/design/widgets.md).
 */
@Composable
internal fun largeText(): Boolean = LocalContext.current.resources.configuration.fontScale >= LARGE_TEXT

/** Makes [this] a tap target described by [description] (TalkBack). */
internal fun GlanceModifier.tapTarget(onClick: Action, description: String): GlanceModifier =
    clickable(onClick).semantics { contentDescription = description }

/**
 * Text styles of the widgets. Sizes follow the M3 type scale; widgets cannot bundle fonts. A row of a list has the same
 * sizes as in the app ([ROW], [ROW_TIME], and [label] under them), however large the widget is.
 */
internal object WidgetText {
    /** A row of a list, in sp: `bodyLarge`, as an item of a list and what is next in the app. */
    const val ROW = 16

    /** The time of a row, in sp: `titleLarge`, as on the app's home. */
    const val ROW_TIME = 22

    fun title(color: ColorProvider, size: TextUnit = 16.sp) =
        TextStyle(color = color, fontSize = size, fontWeight = FontWeight.Bold)

    fun body(color: ColorProvider, size: TextUnit = 14.sp, done: Boolean = false) = TextStyle(
        color = color,
        fontSize = size,
        textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
    )

    fun label(color: ColorProvider, size: TextUnit = 12.sp) =
        TextStyle(color = color, fontSize = size, fontWeight = FontWeight.Medium)

    fun display(color: ColorProvider, size: TextUnit, align: TextAlign = TextAlign.Start) =
        TextStyle(color = color, fontSize = size, fontWeight = FontWeight.Bold, textAlign = align)
}

private val PILL_RADIUS = 100.dp

private val TITLE_GAP = 6.dp
private val DETAIL_GAP = 6.dp
private const val SMALLEST_TITLE = 13
private val EMPTY_SIDES = 8.dp
private val EMPTY_ICON = 28.dp
private val EMPTY_TITLE = 14.sp
private val EMPTY_HINT = 12.sp

/** As `drawable/widget_add`: from Android 12 the touch's ripple is round too. */
private val ADD_RADIUS = 14.dp
private const val ICON_RATIO = 0.5f
private const val LARGE_TEXT = 1.2f
