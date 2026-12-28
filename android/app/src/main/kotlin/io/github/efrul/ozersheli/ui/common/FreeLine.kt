package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.TitleField
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.Zmanim
import io.github.efrul.ozersheli.nlu.slots.SaidWhen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/**
 * The name of a new event or reminder, in a line that may also say when it is: "פגישה עם דני מחר בשתיים"
 * (docs/design/screens.md §5, §14). It is read as it is typed or dictated ([rememberFreeLine]).
 *
 * @property text what the field shows: what was written, and what is heard so far
 * @property said what the line says, null before it was read and for a name that is only a name
 * @property marked where the words that say when stand in [text]
 * @property onMic the microphone of the field, null where nothing listens
 */
class FreeLine(
    val text: String,
    val said: SaidWhen? = null,
    val marked: List<IntRange> = emptyList(),
    val listening: Boolean = false,
    val onMic: (() -> Unit)? = null,
    private val read: (String) -> SaidWhen? = { null },
) {
    /** The name in [line]: without the words that say when. */
    fun nameIn(line: String): String = read(line)?.title ?: line.trim()
}

/** The zmanim where the user is, for a line that says when by one; none, as outside the app, where nobody knows. */
val LocalZmanim = staticCompositionLocalOf<suspend () -> Zmanim?> { { null } }

/**
 * The line [written] as it is read at [now], with [prefer] for an hour that may be of the morning or of the evening, and
 * by [LocalZmanim] for one of the sun ("עשרים דקות לפני השקיעה"). [onWritten] gets it with what was dictated into it.
 * With [free] false it is only a name.
 */
@Composable
fun rememberFreeLine(
    written: String,
    free: Boolean,
    now: () -> LocalDateTime,
    onWritten: (String) -> Unit,
    prefer: TimePreference = TimePreference.DAYTIME,
): FreeLine {
    val before by rememberUpdatedState(written)
    val dictation = rememberDictation { text -> onWritten(joined(before, text)) }
    val text = if (dictation.state.listening) joined(written, dictation.state.heard) else written
    val here = LocalZmanim.current
    val zmanim by produceState<Zmanim?>(null, free, here) { if (free) value = here() }
    // The last line that was read, with what it said. Until the next one is, the words before the letters just typed
    // keep their marks.
    var last by remember { mutableStateOf<Pair<String, SaidWhen>?>(null) }
    LaunchedEffect(text, free, zmanim) {
        if (free) last = text to withContext(Dispatchers.Default) { SaidWhen.of(text, now(), prefer, zmanim = zmanim) }
    }
    val said = last?.takeIf { free }
    return FreeLine(
        text = text,
        said = said?.second,
        marked = said?.let { (line, read) -> read.words.filter { sameWords(line, text, it) } }.orEmpty(),
        listening = dictation.state.listening,
        onMic = dictation.toggle.takeIf { free && dictation.state.available },
        read = { line -> if (free) SaidWhen.of(line, now(), prefer, zmanim = zmanim) else null },
    )
}

private fun joined(line: String, more: String): String = "$line $more".trim()

private fun sameWords(line: String, other: String, range: IntRange): Boolean =
    range.last < minOf(line.length, other.length) && line.substring(range) == other.substring(range)

/** The field of a [FreeLine]: the words that say when are marked, with a microphone at its end and [hint] under it. */
@Composable
fun FreeTitleField(
    line: FreeLine,
    label: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    hint: String? = null,
) {
    Column(modifier) {
        TitleField(
            value = line.text,
            label = if (line.listening) stringResource(R.string.note_dictating) else label,
            onChange = onChange,
            focus = focus,
            singleLine = false,
            readOnly = line.listening,
            marked = line.marked,
            trailing = line.onMic?.let { { MicButton(line.listening, it) } },
        )
        if (hint != null) {
            Text(
                hint,
                style = rowDetailStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
                    .padding(top = 8.dp),
            )
        }
    }
}

/** The microphone inside a field: it listens, and while it does it stops. On paper of another color it has a [tint]. */
@Composable
fun MicButton(listening: Boolean, onClick: () -> Unit, tint: Color? = null) {
    val colors = MaterialTheme.colorScheme
    IconButton(onClick = onClick) {
        Icon(
            painterResource(if (listening) OzerIcons.Stop else OzerIcons.Mic),
            contentDescription = stringResource(if (listening) R.string.note_dictate_stop else R.string.note_dictate),
            tint = tint ?: if (listening) colors.primary else colors.onSurfaceVariant,
        )
    }
}
