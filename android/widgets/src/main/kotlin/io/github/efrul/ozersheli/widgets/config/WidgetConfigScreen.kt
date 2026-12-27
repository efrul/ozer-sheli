package io.github.efrul.ozersheli.widgets.config

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.util.Log
import android.view.MotionEvent
import android.widget.RemoteViews
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.appwidget.compose
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.actions.MyActionsWidget
import io.github.efrul.ozersheli.widgets.style.drawable
import io.github.efrul.ozersheli.widgets.zmanim.ZmanimWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * What the content section can offer: the user's lists and notes, and the actions of "הפעולות שלי" with those of
 * "גישה מהירה" ([quickActions]), which it shows until others are chosen, and the names of the [zmanim] by their ids.
 */
data class ContentChoices(
    val lists: List<ListSummary> = emptyList(),
    val notes: List<Note> = emptyList(),
    val actions: List<Action> = emptyList(),
    val quickActions: List<String> = ActionCatalog.QUICK_DEFAULT,
    val zmanim: Map<String, String> = emptyMap(),
)

/**
 * The shared widget configuration screen (docs/design/widgets.md, "הגדרת ווידג'ט"): a live preview on top of the
 * wallpaper, then content, style, opacity and shape. Stateless, so tests and screenshots drive it directly.
 *
 * @param opacityFloor the transparent style's contrast floor (0..100); the slider stops there.
 * @param onAddContact opens the system's contact picker, for "חיוג".
 * @param preview the live preview; the activity renders the widget itself into it.
 */
@Composable
fun WidgetConfigScreen(
    kind: WidgetKind,
    settings: WidgetSettings,
    choices: ContentChoices,
    opacityFloor: Int,
    onChange: (WidgetSettings) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    onAddContact: () -> Unit = {},
    preview: @Composable () -> Unit,
) {
    Column(modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(PREVIEW_HEIGHT)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) { preview() }
        Surface(
            modifier = Modifier.fillMaxWidth().weight(1f),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp),
                ) {
                    item(key = "title") {
                        Text(
                            stringResource(R.string.widget_config_title),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            text = stringResource(kind.label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    contentSection(kind, settings, choices, onChange, onAddContact)
                    styleSection(settings, opacityFloor, onChange)
                    if (kind.defaultShape != null) shapeSection(kind, settings, onChange)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.widget_config_cancel)) }
                    Button(onClick = onSave) { Text(stringResource(R.string.widget_config_save)) }
                }
            }
        }
    }
}

private fun LazyListScope.sectionTitle(key: String, @StringRes title: Int) {
    item(key = key) {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
        )
    }
}

/** One radio row of a content choice. */
@Composable
private fun Choice(title: String, selected: Boolean, onClick: () -> Unit, supporting: String? = null) {
    ListItem(
        selected = selected,
        onClick = onClick,
        supportingContent = supporting?.let { { Text(it) } },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) { Text(title) }
}

private fun LazyListScope.contentSection(
    kind: WidgetKind,
    settings: WidgetSettings,
    choices: ContentChoices,
    onChange: (WidgetSettings) -> Unit,
    onAddContact: () -> Unit,
) {
    when (kind) {
        WidgetKind.LIST -> {
            sectionTitle("content", R.string.widget_config_list)
            item(key = "list-auto") {
                Choice(
                    title = stringResource(R.string.widget_config_auto),
                    supporting = stringResource(R.string.widget_config_auto_body),
                    selected = settings.listId == null,
                    onClick = { onChange(settings.copy(listId = null)) },
                )
            }
            items(choices.lists, key = { "list-${it.id}" }) { list ->
                Choice(
                    title = list.name,
                    supporting = stringResource(R.string.widget_config_items, list.total),
                    selected = settings.listId == list.id,
                    onClick = { onChange(settings.copy(listId = list.id)) },
                )
            }
        }

        WidgetKind.NOTE -> {
            sectionTitle("content", R.string.widget_config_note)
            item(key = "note-auto") {
                Choice(
                    title = stringResource(R.string.widget_config_auto),
                    supporting = stringResource(R.string.widget_config_note_auto_body),
                    selected = settings.noteId == null,
                    onClick = { onChange(settings.copy(noteId = null)) },
                )
            }
            items(choices.notes, key = { "note-${it.id}" }) { note ->
                Choice(
                    title = note.title.ifBlank { note.body.lineSequence().firstOrNull().orEmpty() },
                    supporting = note.body.takeIf { note.title.isNotBlank() }?.lineSequence()?.firstOrNull(),
                    selected = settings.noteId == note.id,
                    onClick = { onChange(settings.copy(noteId = note.id)) },
                )
            }
        }

        WidgetKind.NOTES -> {
            sectionTitle("content", R.string.widget_config_notes)
            items(NotesSource.entries, key = { "notes-${it.name}" }) { source ->
                Choice(
                    title = stringResource(source.label),
                    supporting = stringResource(source.hint),
                    selected = settings.notesSource == source,
                    onClick = { onChange(settings.copy(notesSource = source)) },
                )
            }
        }

        WidgetKind.QUICK_CAPTURE -> {
            sectionTitle("content", R.string.widget_config_capture)
            items(CaptureAction.entries, key = { "capture-${it.name}" }) { action ->
                Choice(
                    title = stringResource(action.label),
                    supporting = stringResource(action.hint),
                    selected = settings.captureAction == action,
                    onClick = { onChange(settings.copy(captureAction = action)) },
                )
            }
        }

        WidgetKind.MY_ACTIONS -> actionsSection(settings, choices.actions, choices.quickActions, onChange)

        WidgetKind.DIAL -> contactsSection(settings, onChange, onAddContact)

        WidgetKind.ZMANIM -> zmanimSection(settings, choices.zmanim, onChange)

        WidgetKind.COMMAND_BAR, WidgetKind.NEXT_UP, WidgetKind.HEBREW_DATE, WidgetKind.SUGGESTIONS,
        WidgetKind.DICTATE, WidgetKind.SONG, WidgetKind.MINYANIM, WidgetKind.MONTH,
        -> Unit
    }
}

/** The contacts of "חיוג", in their order, each with a way to remove it, and the picker for one more. */
private fun LazyListScope.contactsSection(
    settings: WidgetSettings,
    onChange: (WidgetSettings) -> Unit,
    onAddContact: () -> Unit,
) {
    sectionTitle("content", R.string.widget_config_contacts)
    item(key = "contacts-hint") {
        Text(
            text = stringResource(R.string.widget_config_contacts_hint, WidgetSettings.MAX_CONTACTS),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
    }
    items(settings.contacts, key = { "contact-${it.name}-${it.number}" }) { contact ->
        ListItem(
            headlineContent = { Text(contact.name) },
            supportingContent = { Text(contact.number) },
            trailingContent = {
                IconButton(onClick = { onChange(settings.copy(contacts = settings.contacts - contact)) }) {
                    Icon(
                        painterResource(OzerIcons.Close),
                        contentDescription = stringResource(R.string.widget_config_contacts_remove, contact.name),
                    )
                }
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        )
    }
    item(key = "contacts-add") {
        OutlinedButton(
            onClick = onAddContact,
            enabled = settings.contacts.size < WidgetSettings.MAX_CONTACTS,
            modifier = Modifier.padding(top = 4.dp),
        ) {
            Icon(painterResource(OzerIcons.Add), contentDescription = null, Modifier.size(18.dp))
            Text(stringResource(R.string.widget_config_contacts_add), Modifier.padding(start = 8.dp))
        }
    }
}

/**
 * The actions of "הפעולות שלי", the app's and the user's own: a check for each, in the order they were chosen, up to
 * [MyActionsWidget.MAX_ACTIONS]. Until one is changed, those of "גישה מהירה" ([defaults]) are the ones checked.
 */
private fun LazyListScope.actionsSection(
    settings: WidgetSettings,
    actions: List<Action>,
    defaults: List<String>,
    onChange: (WidgetSettings) -> Unit,
) {
    val known = actions.map { it.id }.toSet()
    val chosen = settings.actionIds.filter { it in known }.ifEmpty { defaults.filter { it in known } }
    sectionTitle("content", R.string.widget_config_actions)
    item(key = "actions-hint") {
        Text(
            text = stringResource(R.string.widget_config_actions_hint, chosen.size, MyActionsWidget.MAX_ACTIONS),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
    }
    items(actions, key = { "action-${it.id}" }) { action ->
        val checked = action.id in chosen
        val full = !checked && chosen.size >= MyActionsWidget.MAX_ACTIONS
        ListItem(
            selected = checked,
            enabled = !full,
            onClick = {
                val next = if (checked) chosen - action.id else chosen + action.id
                onChange(settings.copy(actionIds = next))
            },
            leadingContent = { Checkbox(checked = checked, onCheckedChange = null, enabled = !full) },
            trailingContent = {
                Icon(painterResource(OzerIcons.byName(action.icon)), contentDescription = null, Modifier.size(20.dp))
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) { Text(action.label) }
    }
}

/**
 * The zmanim of "זמני היום": a check for each one of the zmanim screen's, in the day's order. One always stays checked,
 * so the widget is never empty.
 */
private fun LazyListScope.zmanimSection(
    settings: WidgetSettings,
    names: Map<String, String>,
    onChange: (WidgetSettings) -> Unit,
) {
    val chosen = (settings.zmanim ?: ZmanimWidget.SHOWN).filter { it in names }.toSet()
    sectionTitle("content", R.string.widget_config_zmanim)
    item(key = "zmanim-hint") {
        Text(
            text = stringResource(R.string.widget_config_zmanim_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
    }
    items(names.toList(), key = { (id, _) -> "zman-$id" }) { (id, name) ->
        val checked = id in chosen
        val only = checked && chosen.size == 1
        ListItem(
            selected = checked,
            enabled = !only,
            onClick = { onChange(settings.copy(zmanim = if (checked) chosen - id else chosen + id)) },
            leadingContent = { Checkbox(checked = checked, onCheckedChange = null, enabled = !only) },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) { Text(name) }
    }
}

private fun LazyListScope.styleSection(settings: WidgetSettings, floor: Int, onChange: (WidgetSettings) -> Unit) {
    sectionTitle("style-title", R.string.widget_config_style)
    item(key = "styles") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WidgetStyle.entries.forEach { style ->
                FilterChip(
                    selected = settings.style == style,
                    onClick = { onChange(settings.copy(style = style)) },
                    label = { Text(stringResource(style.label)) },
                    leadingIcon = if (settings.style == style) {
                        { Icon(painterResource(OzerIcons.Check), contentDescription = null, Modifier.size(18.dp)) }
                    } else {
                        null
                    },
                )
            }
        }
        Text(
            text = stringResource(settings.style.hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    if (settings.style == WidgetStyle.TRANSPARENT) {
        sectionTitle("opacity-title", R.string.widget_config_opacity)
        item(key = "opacity") {
            val shown = maxOf(settings.opacity, floor)
            val slider = remember { SliderState(shown.toFloat(), 0, 0f..100f) }
            // The settings are the source of truth: the slider shows them, raised to the floor.
            SideEffect { slider.value = shown.toFloat() }
            Slider(
                state = slider,
                onValueChange = { onChange(settings.copy(opacity = maxOf(it.roundToInt(), floor))) },
            )
            Text(
                text = stringResource(R.string.widget_config_opacity_value, shown, floor),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun LazyListScope.shapeSection(kind: WidgetKind, settings: WidgetSettings, onChange: (WidgetSettings) -> Unit) {
    sectionTitle("shape-title", R.string.widget_config_shape)
    item(key = "shapes") {
        val current = settings.shape ?: kind.defaultShape
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WidgetShape.entries.forEach { shape ->
                FilterChip(
                    selected = current == shape,
                    onClick = { onChange(settings.copy(shape = shape)) },
                    label = { Text(stringResource(shape.label)) },
                    leadingIcon = {
                        Icon(
                            painterResource(shape.drawable(outline = false)),
                            contentDescription = null,
                            Modifier.size(18.dp),
                        )
                    },
                )
            }
        }
    }
}

@get:StringRes
internal val WidgetStyle.label: Int
    get() = when (this) {
        WidgetStyle.SYSTEM -> R.string.widget_style_system
        WidgetStyle.TONAL -> R.string.widget_style_tonal
        WidgetStyle.VIVID -> R.string.widget_style_vivid
        WidgetStyle.TRANSPARENT -> R.string.widget_style_transparent
        WidgetStyle.OUTLINE -> R.string.widget_style_outline
        WidgetStyle.APP -> R.string.widget_style_app
    }

@get:StringRes
private val WidgetStyle.hint: Int
    get() = when (this) {
        WidgetStyle.SYSTEM -> R.string.widget_style_system_hint
        WidgetStyle.TONAL -> R.string.widget_style_tonal_hint
        WidgetStyle.VIVID -> R.string.widget_style_vivid_hint
        WidgetStyle.TRANSPARENT -> R.string.widget_style_transparent_hint
        WidgetStyle.OUTLINE -> R.string.widget_style_outline_hint
        WidgetStyle.APP -> R.string.widget_style_app_hint
    }

@get:StringRes
private val NotesSource.label: Int
    get() = when (this) {
        NotesSource.PINNED -> R.string.widget_notes_pinned
        NotesSource.RECENT -> R.string.widget_notes_recent
    }

@get:StringRes
private val NotesSource.hint: Int
    get() = when (this) {
        NotesSource.PINNED -> R.string.widget_notes_pinned_hint
        NotesSource.RECENT -> R.string.widget_notes_recent_hint
    }

@get:StringRes
private val CaptureAction.label: Int
    get() = when (this) {
        CaptureAction.CREATE -> R.string.widget_plus
        CaptureAction.NOTE -> R.string.widget_capture_note
        CaptureAction.REMINDER -> R.string.widget_capture_reminder
        CaptureAction.VOICE -> R.string.widget_capture_voice
    }

@get:StringRes
private val CaptureAction.hint: Int
    get() = when (this) {
        CaptureAction.CREATE -> R.string.widget_capture_create_hint
        CaptureAction.NOTE -> R.string.widget_capture_note_hint
        CaptureAction.REMINDER -> R.string.widget_capture_reminder_hint
        CaptureAction.VOICE -> R.string.widget_capture_voice_hint
    }

@get:StringRes
private val WidgetShape.label: Int
    get() = when (this) {
        WidgetShape.ROUNDED -> R.string.widget_shape_rounded
        WidgetShape.CIRCLE -> R.string.widget_shape_circle
        WidgetShape.COOKIE -> R.string.widget_shape_cookie
        WidgetShape.ARCH -> R.string.widget_shape_arch
    }

/**
 * The live preview: the widget itself, composed with the draft [settings] (Glance `compose`) and applied as
 * [RemoteViews], scaled down when it does not fit. Taps do nothing here.
 */
@Composable
fun WidgetLivePreview(kind: WidgetKind, settings: WidgetSettings, size: DpSize, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var views by remember { mutableStateOf<RemoteViews?>(null) }
    LaunchedEffect(kind, settings, size) {
        views = withContext(Dispatchers.Default) {
            try {
                kind.widget().compose(context, size = size, state = settings.toPreferences())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("WidgetConfig", "Preview failed", e)
                null
            }
        }
    }
    val description = stringResource(R.string.widget_config_preview)
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val scale = min(1f, min(maxWidth / size.width, maxHeight / size.height))
        AndroidView(
            factory = ::PreviewFrame,
            update = { it.show(views) },
            modifier = Modifier
                .requiredSize(size)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .semantics { contentDescription = description },
        )
    }
}

/**
 * Hosts the applied [RemoteViews] and swallows touches, so the preview does not open the app. It is an
 * [AppWidgetHostView] because lists (collections) only apply inside one.
 */
private class PreviewFrame(context: Context) : AppWidgetHostView(context) {
    private var shown: RemoteViews? = null

    fun show(views: RemoteViews?) {
        if (views == null || views === shown) return
        shown = views
        removeAllViews()
        addView(views.apply(context, this), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true
}

private val PREVIEW_HEIGHT = 260.dp
