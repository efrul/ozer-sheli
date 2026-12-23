package io.github.efrul.ozersheli.widgets.note

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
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
import androidx.glance.unit.ColorProvider
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.NoteTint
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.NotesSource
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.config.WidgetStyle
import io.github.efrul.ozersheli.widgets.style.AddButton
import io.github.efrul.ozersheli.widgets.style.EmptyState
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.Tone
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetHeader
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.appNoteTints
import io.github.efrul.ozersheli.widgets.style.largeText
import io.github.efrul.ozersheli.widgets.style.noteTone
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.flow.first

/** The note tints of the app's style, light and dark. */
internal typealias NoteTints = Pair<List<NoteTint>, List<NoteTint>>

/**
 * The note widget (2×1, 2×2, 4×2; docs/design/widgets.md): one note in its own color, or two at 4×2. The note is
 * chosen in the configuration screen; with no choice, the latest pinned note (or the latest note) is shown.
 */
class NoteWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(NARROW, SQUARE, WIDE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialNotes = deps.notes.notes.first()
        val initialArchive = deps.notes.archived.first()
        val initialLook = deps.settings.appearance.first()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val notes by deps.notes.notes.collectAsState(initialNotes)
            val archive by deps.notes.archived.collectAsState(initialArchive)
            val tints = remember(appearance) { appNoteTints(context, appearance) }
            WidgetTheme(settings, appearance) { NoteContent(notes.chosen(settings.noteId, archive), tints) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val notes = sampleNotes(context)
        provideContent {
            val tints = appNoteTints(context, AppearanceSettings())
            WidgetTheme(WidgetSettings(), AppearanceSettings()) { NoteContent(notes, tints) }
        }
    }

    internal companion object {
        val NARROW = DpSize(110.dp, 40.dp)
        val SQUARE = DpSize(110.dp, 110.dp)
        val WIDE = DpSize(250.dp, 110.dp)
    }
}

class NoteWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NoteWidget()
}

/**
 * The notes widget (4×2 up to 4×4; docs/design/widgets.md): a grid of notes, pinned first or by the last edit, each
 * in its color, with "+" for a new note. The header opens the notes screen.
 */
class NotesWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(ONE_ROW, TWO_ROWS, THREE_ROWS))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialNotes = deps.notes.notes.first()
        val initialLook = deps.settings.appearance.first()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val notes by deps.notes.notes.collectAsState(initialNotes)
            val tints = remember(appearance) { appNoteTints(context, appearance) }
            WidgetTheme(settings, appearance) { NotesContent(notes.from(settings.notesSource), tints) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val notes = sampleNotes(context)
        provideContent {
            val tints = appNoteTints(context, AppearanceSettings())
            WidgetTheme(WidgetSettings(), AppearanceSettings()) { NotesContent(notes, tints) }
        }
    }

    internal companion object {
        val ONE_ROW = DpSize(250.dp, 110.dp)
        val TWO_ROWS = DpSize(250.dp, 180.dp)
        val THREE_ROWS = DpSize(250.dp, 250.dp)
    }
}

class NotesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NotesWidget()
}

/**
 * The notes the note widget shows, first the one it is about: the [chosen] note, else the latest pinned one, else
 * the latest. [this] is in the app's order (pinned first, then by last edit). The chosen one is shown from the
 * [archive] too: the user put it on the home screen, and the archive only takes notes out of the way of the others.
 */
internal fun List<Note>.chosen(chosen: Long?, archive: List<Note> = emptyList()): List<Note> {
    val first = firstOrNull { it.id == chosen } ?: archive.firstOrNull { it.id == chosen } ?: firstOrNull()
        ?: return emptyList()
    return listOf(first) + filter { it.id != first.id }
}

/**
 * The notes of the notes widget: pinned ones first and then the latest edited, as in the app (so the grid is never
 * half empty), or only by the last edit. [this] is in the app's order.
 */
internal fun List<Note>.from(source: NotesSource): List<Note> = when (source) {
    NotesSource.PINNED -> sortedWith(compareByDescending<Note> { it.pinned }.thenByDescending { it.updatedAt })
    NotesSource.RECENT -> sortedByDescending { it.updatedAt }
}

@Composable
private fun NoteContent(notes: List<Note>, tints: NoteTints) {
    val size = LocalSize.current
    val first = notes.firstOrNull()
    when {
        first == null -> WidgetFrame { EmptyNotes() }

        size.width >= NoteWidget.WIDE.width -> WidgetFrame(GlanceModifier.padding(8.dp)) {
            Row(GlanceModifier.fillMaxSize()) {
                NoteCard(first, tints, maxLines = 5, modifier = GlanceModifier.defaultWeight().fillMaxHeight())
                notes.getOrNull(1)?.let { second ->
                    Spacer(GlanceModifier.width(8.dp))
                    NoteCard(second, tints, maxLines = 5, modifier = GlanceModifier.defaultWeight().fillMaxHeight())
                }
            }
        }

        else -> {
            val square = size.height >= NoteWidget.SQUARE.height
            val tint = noteTint(first, tints)
            WidgetFrame(
                modifier = GlanceModifier
                    .tapTarget(actionStartActivity(WidgetIntents.openNote(LocalContext.current, first.id)), first.label)
                    .padding(horizontal = 14.dp, vertical = if (square) 12.dp else 6.dp),
                fill = tint?.first,
                contentAlignment = if (square) Alignment.TopStart else Alignment.CenterStart,
            ) {
                val lines = if (largeText()) 5 else 6
                NoteText(first, tint?.second ?: widgetPalette.content, maxLines = if (square) lines else 1)
            }
        }
    }
}

@Composable
private fun NotesContent(notes: List<Note>, tints: NoteTints) {
    val context = LocalContext.current
    val size = LocalSize.current
    val fitting = when {
        size.height >= NotesWidget.THREE_ROWS.height -> 3
        size.height >= NotesWidget.TWO_ROWS.height -> 2
        else -> 1
    }
    // Large text needs the height of a row, so that a note is not cut in the middle of a line.
    val rows = if (largeText()) (fitting - 1).coerceAtLeast(1) else fitting
    val lines = if (largeText() && rows > 1) 2 else 3
    WidgetFrame(GlanceModifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
        Column(GlanceModifier.fillMaxSize()) {
            WidgetHeader(
                icon = OzerIcons.Note,
                title = context.getString(R.string.widget_notes_label),
                onClick = actionStartActivity(WidgetIntents.openNotes(context)),
            ) {
                AddButton(
                    description = context.getString(R.string.widget_note_new),
                    onClick = actionStartActivity(WidgetIntents.openNote(context, noteId = null)),
                    size = 40.dp,
                )
            }
            Spacer(GlanceModifier.height(8.dp))
            if (notes.isEmpty()) {
                EmptyNotes()
            } else {
                notes.take(rows * 2).chunked(2).forEachIndexed { row, pair ->
                    if (row > 0) Spacer(GlanceModifier.height(6.dp))
                    Row(GlanceModifier.fillMaxWidth().defaultWeight().padding(end = 4.dp)) {
                        NoteCard(
                            pair[0],
                            tints,
                            maxLines = lines,
                            modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                        )
                        Spacer(GlanceModifier.width(6.dp))
                        if (pair.size > 1) {
                            NoteCard(
                                pair[1],
                                tints,
                                maxLines = lines,
                                modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                            )
                        } else {
                            Spacer(GlanceModifier.defaultWeight())
                        }
                    }
                }
            }
        }
    }
}

/** A note inside a widget, in its color; a tap opens it. */
@Composable
private fun NoteCard(note: Note, tints: NoteTints, maxLines: Int, modifier: GlanceModifier = GlanceModifier) {
    val palette = widgetPalette
    val (tone, color) = noteTint(note, tints) ?: (palette.item to palette.onItem)
    ItemSurface(
        modifier = modifier
            .tapTarget(actionStartActivity(WidgetIntents.openNote(LocalContext.current, note.id)), note.label)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        tone = tone,
        contentAlignment = Alignment.TopStart,
    ) { NoteText(note, color, maxLines) }
}

/** The title (with a pin when pinned), on two lines where a note has room, and the body, cut to [maxLines] lines. */
@Composable
private fun NoteText(note: Note, color: ColorProvider, maxLines: Int) {
    Column(GlanceModifier.fillMaxWidth()) {
        if (note.title.isNotBlank() || note.pinned) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = note.title,
                    style = WidgetText.title(color, 15.sp),
                    maxLines = if (maxLines >= 5) 2 else 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                if (note.pinned) {
                    Image(
                        provider = ImageProvider(OzerIcons.PinFilled),
                        contentDescription = LocalContext.current.getString(R.string.widget_note_pinned),
                        modifier = GlanceModifier.size(14.dp),
                        colorFilter = ColorFilter.tint(color),
                    )
                }
            }
        }
        if (note.body.isNotBlank()) {
            Text(text = note.body, style = WidgetText.body(color, 14.sp), maxLines = maxLines)
        }
    }
}

@Composable
private fun EmptyNotes() {
    val context = LocalContext.current
    EmptyState(
        icon = OzerIcons.Note,
        title = context.getString(R.string.widget_note_none),
        hint = context.getString(R.string.widget_note_create),
        onClick = actionStartActivity(WidgetIntents.openNote(context, noteId = null)),
    )
}

/**
 * A note's own tint (container, text) in the system and app styles, so it looks as it does in the app. The other
 * styles return null and draw notes in their own colors.
 */
@Composable
private fun noteTint(note: Note, tints: NoteTints): Pair<Tone, ColorProvider>? = when (widgetPalette.style) {
    WidgetStyle.SYSTEM, WidgetStyle.APP -> noteTone(tints, note.color).let { (container, content) ->
        Tone(container) to content
    }

    else -> null
}

/** What TalkBack reads for a note: its title, or the start of its body. */
private val Note.label: String get() = title.ifBlank { body.lineSequence().firstOrNull().orEmpty() }

/** The picker preview's notes (Android 15+), from the sketches. */
private fun sampleNotes(context: Context): List<Note> {
    val texts = context.resources.getStringArray(R.array.widget_sample_notes)
    val colors = listOf("yellow", "blue", "teal", "pink")
    return texts.toList().chunked(2).mapIndexed { index, (title, body) ->
        Note(
            id = index + 1L,
            title = title,
            body = body,
            color = colors[index % colors.size],
            pinned = index == 0,
            createdAt = 0,
            updatedAt = 0,
        )
    }
}
