package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.ListeningIndicator

/**
 * A text while it is dictated into: what was [written], and on the next line the words [heard] so far, marked, with bars
 * that follow the voice ([level]) where the next ones come. That place stays in sight, with [room] under it for what
 * floats there. When it [goesOn], after words of the same dictation, they are on the same line. It stands in place of the field, so that the words are already where they stay when the dictation ends.
 */
@Composable
internal fun DictatedText(
    written: String,
    heard: String,
    level: () -> Float,
    style: TextStyle,
    modifier: Modifier = Modifier,
    minLines: Int = 1,
    room: Dp = 0.dp,
    goesOn: Boolean = false,
) {
    val color = LocalContentColor.current
    val waiting = stringResource(R.string.note_dictating)
    val text = remember(written, heard, color, waiting, goesOn) {
        buildAnnotatedString {
            when {
                written.isBlank() -> Unit
                goesOn -> append(DictatedWords.upTo(written, heard))
                else -> append(written.trimEnd() + "\n")
            }
            withStyle(SpanStyle(background = color.copy(alpha = 0.12f))) { append(heard) }
            if (heard.isNotEmpty()) append(" ")
            appendInlineContent(VOICE, " ")
            if (heard.isEmpty()) withStyle(SpanStyle(color = color.copy(alpha = 0.6f))) { append(" $waiting") }
        }
    }
    val sight = remember { BringIntoViewRequester() }
    var lines by remember { mutableStateOf<TextLayoutResult?>(null) }
    val under = with(LocalDensity.current) { room.toPx() }
    LaunchedEffect(lines, under) {
        val end = lines?.run { getCursorRect(layoutInput.text.length) } ?: return@LaunchedEffect
        sight.bringIntoView(Rect(end.left, end.top, end.right, end.bottom + under))
    }
    val voice = InlineTextContent(Placeholder(26.sp, 16.sp, PlaceholderVerticalAlign.TextCenter)) {
        ListeningIndicator(level, Modifier.fillMaxSize(), color)
    }
    Text(
        text = text,
        color = color,
        style = style,
        minLines = minLines,
        inlineContent = mapOf(VOICE to voice),
        onTextLayout = { lines = it },
        modifier = modifier
            .fillMaxWidth()
            .bringIntoViewRequester(sight)
            // Read as it is heard, and not with all that was written before it.
            .clearAndSetSemantics {
                this.text = AnnotatedString(heard.ifEmpty { waiting })
                liveRegion = LiveRegionMode.Polite
            },
    )
}

private const val VOICE = "voice"

/** Keeps a row that is dictated into in sight, with [room] under it, from when it listens ([heard] is not null). */
@Composable
internal fun Modifier.inSightWhile(heard: String?, room: Dp): Modifier {
    val sight = remember { BringIntoViewRequester() }
    var height by remember { mutableIntStateOf(0) }
    val under = with(LocalDensity.current) { room.toPx() }
    LaunchedEffect(heard != null, height, under) {
        if (heard != null) sight.bringIntoView(Rect(0f, 0f, 1f, height + under))
    }
    return bringIntoViewRequester(sight).onSizeChanged { height = it.height }
}
