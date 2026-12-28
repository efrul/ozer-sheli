package io.github.efrul.ozersheli.widgets.note

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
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
import androidx.glance.layout.Box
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
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.unit.ColorProvider
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.asShown
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.data.repo.NotesRepository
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
import io.github.efrul.ozersheli.widgets.style.TextRoom
import io.github.efrul.ozersheli.widgets.style.Tone
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetHeader
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.appNoteTints
import io.github.efrul.ozersheli.widgets.style.noteTone
import io.github.efrul.ozersheli.widgets.style.rememberTextRoom
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** The note tints of the app's style, light and dark. */
internal typealias NoteTints = Pair<List<NoteTint>, List<NoteTint>>

/**
 * The note widget (docs/design/widgets.md): one note in its own color, or two where it is wide enough. The note is chosen
 * in the configuration screen; with no choice, the latest pinned note (or the latest note) is shown. The text is as large
 * as lets all of the note be read ([NoteFit]).
 */
class NoteWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialNotes = deps.notes.asRead { notes }.first()
        val initialArchive = deps.notes.asRead { archived }.first()
        val initialLook = deps.settings.appearance.first()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val notes by remember { deps.notes.asRead { notes } }.collectAsState(initialNotes)
            val archive by remember { deps.notes.asRead { archived } }.collectAsState(initialArchive)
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
}

class NoteWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NoteWidget()
}

/**
 * The notes widget (docs/design/widgets.md): a grid of notes, pinned first or by the last edit, each in its color, as many
 * as there is room for, with "+" for a new note. The header opens the notes screen.
 */
class NotesWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialNotes = deps.notes.asRead { notes }.first()
        val initialLook = deps.settings.appearance.first()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val notes by remember { deps.notes.asRead { notes } }.collectAsState(initialNotes)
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
}

class NotesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NotesWidget()
}

/** [notes] with the rows of those that are lists in place of their text, for a widget where nothing is checked. */
internal fun NotesRepository.asRead(notes: NotesRepository.() -> Flow<List<Note>>): Flow<List<Note>> =
    combine(notes(), items) { all, rows -> all.map { it.asRead(rows[it.id].orEmpty()) } }

/** A list with its rows as its text, the checked ones under the others with a check; another note as it is. */
internal fun Note.asRead(rows: List<NoteItem>): Note {
    if (!checklist) return this
    val lines = rows.asShown().map { (if (it.done) "✓ " else "• ") + ItemQuantity.inline(it) }
    return copy(body = (listOf(body) + lines).filter { it.isNotBlank() }.joinToString("\n"))
}

/**
 * The notes the note widget shows, first the one it is about: the [chosen] note or list, else the latest pinned note,
 * else the latest, which is a list only when there is nothing else: a list has a widget of its own. [this] is in the app's
 * order (pinned first, then by last edit). The chosen one is shown from the [archive] too: the user put it on the home
 * screen, and the archive only takes notes out of the way of the others.
 */
internal fun List<Note>.chosen(chosen: Long?, archive: List<Note> = emptyList()): List<Note> {
    val first = firstOrNull { it.id == chosen } ?: archive.firstOrNull { it.id == chosen }
        ?: firstOrNull { !it.checklist } ?: firstOrNull() ?: return emptyList()
    return listOf(first) + filter { it.id != first.id }.sortedBy { it.checklist }
}

/**
 * The notes of the notes widget: pinned ones first and then the latest edited, as in the app (so the grid is never
 * half empty), or only by the last edit. The lists, which have a widget of their own, come after them. [this] is in the
 * app's order.
 */
internal fun List<Note>.from(source: NotesSource): List<Note> = when (source) {
    NotesSource.PINNED -> sortedWith(compareByDescending<Note> { it.pinned }.thenByDescending { it.updatedAt })
    NotesSource.RECENT -> sortedByDescending { it.updatedAt }
}.sortedBy { it.checklist }

@Composable
private fun NoteContent(notes: List<Note>, tints: NoteTints) {
    val size = LocalSize.current
    val first = notes.firstOrNull()
    when {
        first == null -> WidgetFrame { EmptyNotes(size) }

        size.width >= TWO_NOTES -> WidgetFrame(GlanceModifier.padding(FRAME)) {
            val shown = notes.take(2)
            val card = DpSize((size.width - FRAME * 2 - 8.dp * (shown.size - 1)) / shown.size, size.height - FRAME * 2)
            Row(GlanceModifier.fillMaxSize()) {
                shown.forEachIndexed { index, note ->
                    if (index > 0) Spacer(GlanceModifier.width(8.dp))
                    NoteCard(note, tints, card, GlanceModifier.defaultWeight().fillMaxHeight())
                }
            }
        }

        else -> {
            val low = size.height < LOW
            val down = if (low) 6.dp else 12.dp
            val tint = noteTint(first, tints)
            WidgetFrame(
                modifier = GlanceModifier
                    .tapTarget(actionStartActivity(WidgetIntents.openNote(LocalContext.current, first.id)), first.label)
                    .padding(horizontal = 14.dp, vertical = down),
                fill = tint?.first,
                contentAlignment = if (low) Alignment.CenterStart else Alignment.TopStart,
            ) {
                NoteText(
                    note = first,
                    color = tint?.second ?: widgetPalette.content,
                    room = DpSize(size.width - 28.dp, size.height - down * 2),
                )
            }
        }
    }
}

@Composable
private fun NotesContent(notes: List<Note>, tints: NoteTints) {
    val context = LocalContext.current
    val size = LocalSize.current
    val room = rememberTextRoom()
    val inner = DpSize(size.width - 20.dp, size.height - 16.dp)
    WidgetFrame(GlanceModifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
        Column(GlanceModifier.fillMaxSize()) {
            WidgetHeader(
                icon = OzerIcons.Note,
                title = context.getString(R.string.widget_notes_label),
                onClick = actionStartActivity(WidgetIntents.openNotes(context)),
                room = inner.width,
                button = ADD,
            ) {
                AddButton(
                    description = context.getString(R.string.widget_note_new),
                    onClick = actionStartActivity(WidgetIntents.openNote(context, noteId = null)),
                    size = ADD,
                )
            }
            Spacer(GlanceModifier.height(8.dp))
            val area = DpSize(inner.width - 4.dp, inner.height - ADD - 8.dp)
            if (notes.isEmpty()) {
                EmptyNotes(area)
            } else {
                val columns = when {
                    area.width < TWO_COLUMNS -> 1
                    area.width < THREE_COLUMNS -> 2
                    else -> 3
                }
                // A card has its title and at least a line or two of its text; the cards share the height that is left.
                val least = room.line(TITLE.sp, FontWeight.Bold) + room.line(BODY.sp) * (if (columns == 1) 1 else 2) +
                    CARD_DOWN * 2
                val rows = ((area.height + GAP) / (least + GAP)).toInt()
                    .coerceIn(1, minOf(MOST_ROWS, (notes.size + columns - 1) / columns))
                val lines = notes.take(rows * columns).chunked(columns)
                Column(GlanceModifier.fillMaxSize().padding(end = 4.dp)) {
                    lines.forEachIndexed { row, line ->
                        if (row > 0) Spacer(GlanceModifier.height(GAP))
                        Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                            val card = DpSize(
                                width = (area.width - GAP * (line.size - 1)) / line.size,
                                height = (area.height - GAP * (rows - 1)) / rows,
                            )
                            line.forEachIndexed { column, note ->
                                if (column > 0) Spacer(GlanceModifier.width(GAP))
                                NoteCard(
                                    note,
                                    tints,
                                    card,
                                    GlanceModifier.defaultWeight().fillMaxHeight(),
                                    most =
                                    BODY + 2,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A note inside a widget, in its color and in a card of [size]; a tap opens it. */
@Composable
private fun NoteCard(note: Note, tints: NoteTints, size: DpSize, modifier: GlanceModifier, most: Int = LARGEST) {
    val palette = widgetPalette
    val (tone, color) = noteTint(note, tints) ?: (palette.item to palette.onItem)
    ItemSurface(
        modifier = modifier
            .tapTarget(actionStartActivity(WidgetIntents.openNote(LocalContext.current, note.id)), note.label)
            .padding(horizontal = CARD_SIDES, vertical = CARD_DOWN),
        tone = tone,
        contentAlignment = Alignment.TopStart,
    ) { NoteText(note, color, DpSize(size.width - CARD_SIDES * 2, size.height - CARD_DOWN * 2), most) }
}

/** How a note is written: the size of its text, and how many lines its title and its body take. */
internal data class NoteFit(val text: TextUnit, val titleLines: Int, val bodyLines: Int) {
    val title: TextUnit get() = (text.value + 1).sp
}

/**
 * The largest text, up to [most] sp, at which all of a note is read in [size]; when it is longer than that even in the
 * smallest, as many lines as there are, and the title on two of them only where the body still has three.
 */
internal fun TextRoom.note(title: String, body: String, size: DpSize, most: Int = LARGEST): NoteFit {
    fun title(text: Int) = if (title.isEmpty()) 0 else lines(title, (text + 1).sp, FontWeight.Bold, size.width)
    fun height(text: Int): Dp = line((text + 1).sp, FontWeight.Bold) * title(text) +
        if (body.isEmpty()) 0.dp else height(body, text.sp, width = size.width)

    if (title.length + body.length <= LONG) {
        for (text in most downTo BODY) {
            val whole = wordWidth(title, (text + 1).sp, FontWeight.Bold) <= size.width &&
                wordWidth(body, text.sp) <= size.width
            if ((whole || text == BODY) && height(text) <= size.height) return NoteFit(text.sp, title(text), MANY)
        }
    }
    val line = line(BODY.sp)
    fun left(titleLines: Int) = ((size.height - line(TITLE.sp, FontWeight.Bold) * titleLines) / line).toInt()
    val titleLines = when (val lines = title(BODY)) {
        0, 1 -> lines
        else -> if (body.isEmpty() || left(2) >= 3) 2 else 1
    }
    return NoteFit(BODY.sp, titleLines, left(titleLines).coerceAtLeast(if (titleLines == 0) 1 else 0))
}

/** The title (with a pin when pinned) and the body, as large as fits in [room]. */
@Composable
private fun NoteText(note: Note, color: ColorProvider, room: DpSize, most: Int = LARGEST) {
    // The rest of a very long note has no room in any widget, and would only make its update heavy.
    val body = note.body.take(LONGEST)
    val pin = if (note.pinned) PIN else 0.dp
    val fit = rememberTextRoom().note(note.title.trim(), body.trimEnd(), DpSize(room.width - pin, room.height), most)
    Column(GlanceModifier.fillMaxWidth()) {
        if (note.title.isNotBlank() || note.pinned) {
            Row(GlanceModifier.fillMaxWidth()) {
                Text(
                    text = note.title,
                    style = WidgetText.title(color, fit.title),
                    maxLines = fit.titleLines.coerceAtLeast(1),
                    modifier = GlanceModifier.defaultWeight(),
                )
                if (note.pinned) {
                    Box(GlanceModifier.padding(top = 3.dp)) {
                        Image(
                            provider = ImageProvider(OzerIcons.PinFilled),
                            contentDescription = LocalContext.current.getString(R.string.widget_note_pinned),
                            modifier = GlanceModifier.size(PIN),
                            colorFilter = ColorFilter.tint(color),
                        )
                    }
                }
            }
        }
        if (body.isNotBlank() && fit.bodyLines > 0) {
            Text(text = body, style = WidgetText.body(color, fit.text), maxLines = fit.bodyLines)
        }
    }
}

@Composable
private fun EmptyNotes(room: DpSize) {
    val context = LocalContext.current
    EmptyState(
        icon = OzerIcons.Note,
        title = context.getString(R.string.widget_note_none),
        hint = context.getString(R.string.widget_note_create),
        onClick = actionStartActivity(WidgetIntents.openNote(context, noteId = null)),
        room = room,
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

/** From this width there are two notes, and up to this height the one note is in the middle. */
private val TWO_NOTES = 230.dp
private val LOW = 110.dp

/** The widths of the grid of notes from which it has two columns, and three. */
private val TWO_COLUMNS = 220.dp
private val THREE_COLUMNS = 440.dp
private const val MOST_ROWS = 5
private val FRAME = 8.dp
private val GAP = 6.dp
private val ADD = 40.dp
private val CARD_SIDES = 12.dp
private val CARD_DOWN = 10.dp
private val PIN = 14.dp

/** The sizes of a note's text, in sp. */
private const val BODY = 14
private const val TITLE = 15
private const val LARGEST = 22

/** A note longer than this is not measured in larger text, and only this much of it is sent to the launcher. */
private const val LONG = 500
private const val LONGEST = 1_500
private const val MANY = 60
