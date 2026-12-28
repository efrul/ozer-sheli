package io.github.efrul.ozersheli.ui.notes

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.ui.common.DictatedText
import io.github.efrul.ozersheli.ui.common.PlainField
import io.github.efrul.ozersheli.ui.common.TOOLS_ROOM

/** The fields of the note on the screen, for the writing to go from one to another. */
@Stable
internal class NoteFields {
    private val focus = HashMap<NoteField, FocusRequester>()

    fun of(field: NoteField): FocusRequester = focus.getOrPut(field, ::FocusRequester)

    /** Goes to [field] when it is on the screen: before the one that is written in goes, so that the keyboard stays. */
    fun goTo(field: NoteField) {
        // One that was on the screen before is known here, and can't take the writing.
        runCatching { focus[field]?.requestFocus() }
    }
}

internal val noteBodyStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyLarge.copy(
        lineHeight = 25.sp,
        textDirection = TextDirection.Content,
    )

/**
 * The title, and under it the text, or the rows of a list ([checklist]). In the trash they can only be read. While it is dictated into,
 * [heard] is not null, and the words are written where they will stay, at the end of the text or in the row that adds.
 */
@Composable
internal fun NoteText(
    draft: NoteDraft,
    actions: NoteEditorActions,
    ui: RowsState,
    fields: NoteFields,
    heard: String?,
    level: () -> Float,
    goesOn: Boolean = false,
    checklist: @Composable () -> Unit = {},
) {
    if (!draft.trashed || draft.title.isNotBlank()) {
        PlainField(
            value = draft.title,
            onValue = { v -> actions.change { it.copy(title = v) } },
            hint = stringResource(R.string.note_title_hint),
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Medium,
                textDirection = TextDirection.Content,
            ),
            enabled = !draft.trashed,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(
                onNext = {
                    val row = draft.open.firstOrNull().takeIf { ui.writing }
                    fields.goTo(
                        when {
                            !draft.checklist -> NoteField.Body
                            row != null -> NoteField.Row(row.id)
                            else -> NoteField.Add
                        },
                    )
                },
            ),
            cursor = draft.cursorIn(NoteField.Title),
            onCursor = actions::cursorTaken,
            modifier = Modifier
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .focusRequester(fields.of(NoteField.Title)),
        )
    }
    val body = if (draft.checklist || draft.trashed) draft.body.isNotEmpty() else true
    if (heard != null && !draft.checklist) {
        DictatedText(
            written = draft.body,
            heard = heard,
            level = level,
            style = noteBodyStyle,
            minLines = TEXT_LINES,
            room = TOOLS_ROOM,
            goesOn = goesOn,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
        )
    } else if (body) {
        PlainField(
            value = draft.body,
            onValue = { v -> actions.change { it.copy(body = v) } },
            hint = stringResource(R.string.note_body_hint),
            style = noteBodyStyle,
            enabled = !draft.trashed,
            minLines = if (draft.checklist) 1 else TEXT_LINES,
            inSight = true,
            cursor = draft.cursorIn(NoteField.Body),
            onCursor = actions::cursorTaken,
            modifier = Modifier
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .focusRequester(fields.of(NoteField.Body)),
        )
    }
    if (draft.checklist) checklist()
}

/** An empty note has room for these many lines, to be tapped anywhere in them. */
private const val TEXT_LINES = 5

internal fun NoteDraft.cursorIn(field: NoteField): Int? = writeIn?.takeIf { it.field == field }?.at

internal fun NoteEditorActions.cursorTaken() = change { it.copy(writeIn = null) }
