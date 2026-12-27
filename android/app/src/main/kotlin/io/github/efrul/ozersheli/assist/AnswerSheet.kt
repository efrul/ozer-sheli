package io.github.efrul.ozersheli.assist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.ResultTone
import io.github.efrul.ozersheli.designsystem.component.RisingSheet
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.SuggestionChipsRow
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.ResultRow
import io.github.efrul.ozersheli.engine.Suggestion
import io.github.efrul.ozersheli.ui.addressedString
import io.github.efrul.ozersheli.ui.common.ActionIcon
import java.time.LocalDate
import java.time.LocalTime

/**
 * The sheet an answer comes in (docs/design/screens.md §3): it rises from the bottom of the window, as wide as it is, and
 * goes up to the whole of it or down to close. The command bar stays in its place over it, and [barHeight] is the height
 * of the bar itself, without what is under it. With [dim] the screen behind it is darker. Over another app, [onOpenApp]
 * opens this one with the same answer: a pull up, or a tap on the handle.
 */
@Composable
fun AnswerSheet(
    state: AssistantUiState,
    onEvent: (AssistantEvent) -> Unit,
    barHeight: () -> Int,
    modifier: Modifier = Modifier,
    dim: Boolean = true,
    onOpenApp: (() -> Unit)? = null,
    onBounds: (Rect?) -> Unit = {},
) {
    // A request made from the sheet leaves it up until its own answer is there, and does nothing twice.
    val waits = state.waits
    val last = remember { LastShown() }
    if (state.showsResult) last.state = state
    val shown = last.state
    val result = shown?.result
    val underBar = rememberUnderBar(typing = state.phase == AssistantPhase.TYPING)
    RisingSheet(
        open = state.showsResult || (waits && result != null),
        onDismiss = { onEvent(AssistantEvent.Dismiss) },
        modifier = modifier,
        below = { barHeight() + underBar() },
        dim = dim,
        title = stringResource(R.string.answer_sheet),
        contentKey = result?.copy(autoClose = false),
        onExpand = onOpenApp,
        onTouch = { onEvent(AssistantEvent.Reading) },
        onBounds = onBounds,
    ) {
        if (result != null) {
            AnswerContent(
                result = result,
                heard = shown.heard,
                onEvent = if (state.showsResult) onEvent else ({}),
                modifier = Modifier.alpha(if (waits) WAITING_ALPHA else 1f),
            )
        }
    }
}

/**
 * What is under the bar once the keyboard is where it goes to, in pixels. Sending a request closes the keyboard, and the
 * answer is often there before it is gone: a sheet that counts it while it goes rises too high, and then comes down.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun rememberUnderBar(typing: Boolean): () -> Int {
    val density = LocalDensity.current
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val under = if (typing) bars.union(WindowInsets.imeAnimationTarget) else bars
    return { under.getBottom(density) }
}

/** What the sheet shows, which it still does while it goes down. */
private class LastShown(var state: AssistantUiState? = null)

private const val WAITING_ALPHA = 0.5f

/**
 * An answer, from the top: the request as it was heard, with a pencil that opens it to be fixed; the answer itself, in
 * large letters when it is short; its rows, the ways of a trip, the lines at a stop or what there is on a day; buttons;
 * and what is often asked next. Something that was done is marked with a small check, and an answer to a question is not.
 */
@Composable
internal fun AnswerContent(
    result: ResultUi,
    heard: String?,
    onEvent: (AssistantEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        if (heard != null) {
            RequestLine(
                heard,
                onEdit = {
                    onEvent(AssistantEvent.Action(ResultAction.EDIT))
                }.takeIf { result.editable },
            )
        }
        val trips = result.trips
        val stop = result.stop
        val agenda = result.agenda
        when {
            trips != null -> TripsView(trips, onRemind = { trip, at ->
                onEvent(AssistantEvent.Option(remind(trip, at)))
            })

            stop != null -> StopView(
                stop,
                onRequest = { label, request ->
                    onEvent(AssistantEvent.Chip(ChipItem(label, key = ChipKeys.row(request))))
                },
            )

            agenda != null -> {
                // That there is nothing is said in words, and so is what is told beside it ("בוקר טוב!").
                val told = !result.title.isNullOrEmpty()
                if (told) AnswerWords(result, heard, onEvent)
                AgendaView(
                    answer = agenda,
                    onOpen = { key, label -> onEvent(AssistantEvent.Chip(ChipItem(label, key = key))) },
                    modifier = if (told && !agenda.isEmpty) Modifier.padding(top = 12.dp) else Modifier,
                )
            }

            else -> AnswerWords(result, heard, onEvent)
        }
        if (result.actions.isNotEmpty()) {
            AnswerActions(result.actions, onAction = { onEvent(AssistantEvent.Action(it)) })
        }
        if (result.chips.isNotEmpty()) {
            SuggestionChipsRow(
                items = result.chips,
                onClick = { onEvent(AssistantEvent.Chip(it)) },
                contentPadding = PaddingValues(horizontal = 16.dp),
                tonal = true,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        Spacer(Modifier.size(6.dp))
    }
}

@Composable
private fun RequestLine(heard: String, onEdit: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .padding(start = 22.dp, end = if (onEdit == null) 22.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = heard,
            style = MaterialTheme.typography.bodyMedium.copy(textDirection = answerDirection(heard)),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onEdit != null) ActionIcon(OzerIcons.Edit, stringResource(R.string.answer_edit), onEdit)
    }
}

/** The words of an answer to the request [heard], and its rows. */
@Composable
private fun AnswerWords(result: ResultUi, heard: String?, onEvent: (AssistantEvent) -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val inset = Modifier.padding(horizontal = 22.dp)
    val title = result.title ?: result.titleRes?.let { addressedString(it) }.orEmpty()
    val outgoing = result.outgoing
    val recipient = outgoing?.let { stringResource(R.string.answer_message_to, it.to) }
    val headline = remember(result, title, recipient) {
        // The words of a question or of what went wrong are read as they are.
        when {
            outgoing != null -> Headline(outgoing.text, recipient)
            result.tone == ResultTone.SUCCESS -> Headline.of(title, result.done)
            result.token != null -> Headline.of(title, done = true)
            else -> Headline(title)
        }
    }
    if (result.done) {
        DoneLine(headline.label, inset)
    } else if (headline.label != null && !headline.isFigure) {
        Text(headline.label, style = rowTitleStyle, color = quiet, modifier = inset)
    }
    // "בוצע." alone is what the line with the check says.
    if (headline.value.isNotEmpty() && !(result.done && headline == Headline(stringResource(R.string.answer_done)))) {
        Text(
            text = headline.value,
            style = headlineStyle(headline).copy(textDirection = answerDirection(headline.value)),
            modifier = inset.fillMaxWidth(),
        )
    }
    // "17 כפול 23" is not said again under 391 when the request, right above it, said it.
    if (!result.done && headline.label != null && headline.isFigure && heard?.contains(headline.label) != true) {
        Text(headline.label, style = rowTitleStyle, color = quiet, modifier = inset)
    }
    (listOfNotNull(result.body) + result.lines).forEach { line ->
        Text(
            text = line,
            style = rowTitleStyle.copy(textDirection = answerDirection(line)),
            modifier = inset.padding(top = 6.dp),
        )
    }
    val rows = result.rows
    when {
        result.options.isNotEmpty() -> RowGroup(Modifier.padding(top = 10.dp)) {
            result.options.forEach { option ->
                GroupRow(
                    title = option.label,
                    trailingIcon = OzerIcons.Forward,
                    onClick = { onEvent(AssistantEvent.Option(option)) },
                )
            }
        }

        rows.isNotEmpty() -> {
            val next = remember(rows, title) { nextTime(title, rows) }
            RowGroup(Modifier.padding(top = 10.dp)) {
                rows.forEachIndexed { i, row -> AnswerRow(row, next = i == next, onEvent) }
            }
        }
    }
    if (result.question != null) {
        Text(
            text = result.question,
            style = rowTitleStyle.copy(
                fontWeight = FontWeight.SemiBold,
                textDirection = answerDirection(result.question),
            ),
            modifier = inset.padding(top = 14.dp),
        )
    }
}

/**
 * The direction of [text]. An answer is in Hebrew also when it begins with a name in English ("Samsung Music לא התחיל
 * לנגן…"), and only what has no Hebrew in it goes by its own letters.
 */
internal fun answerDirection(text: String): TextDirection =
    if (text.any { it in 'א'..'ת' }) TextDirection.Rtl else TextDirection.Content

/** What was done, with a small check: "✓ כיוונתי תזכורת מחר ב-08:00". Without words, the check stands over the title. */
@Composable
private fun DoneLine(text: String?, modifier: Modifier) {
    Row(
        modifier.padding(bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(
            painter = painterResource(OzerIcons.CheckCircle),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = text ?: stringResource(R.string.answer_done),
            style = rowTitleStyle.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun headlineStyle(headline: Headline): TextStyle {
    val base = MaterialTheme.typography.titleLarge
    return when {
        headline.isFigure -> base.copy(fontSize = 38.sp, lineHeight = 44.sp, fontWeight = FontWeight.Medium)

        headline.value.length <= SHORT -> base.copy(
            fontSize = 21.sp,
            lineHeight = 27.sp,
            fontWeight = FontWeight.SemiBold,
        )

        headline.value.length <= SENTENCE -> base.copy(
            fontSize = 18.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Medium,
        )

        else -> MaterialTheme.typography.bodyLarge
    }
}

private const val SHORT = 28
private const val SENTENCE = 90

/**
 * A tap sends the row's request, and its answer comes in the same sheet, with a button back to this one (§18). A row with
 * a call has a button for it.
 */
@Composable
private fun AnswerRow(row: ResultRow, next: Boolean, onEvent: (AssistantEvent) -> Unit) {
    val badge = row.badge
    fun send(request: String) = onEvent(AssistantEvent.Chip(ChipItem(label = row.title, key = ChipKeys.row(request))))
    GroupRow(
        title = row.title,
        detail = row.detail,
        leading = if (badge != null) ({ LineBadge(badge, 0, large = true) }) else null,
        icon = row.icon?.let { OzerIcons.byName(it) },
        tone = if (next) RowTone.HIGHLIGHT else RowTone.PLAIN,
        trailing = {
            row.value?.let { value ->
                Text(
                    value,
                    style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold, textDirection = TextDirection.Content),
                )
            }
            row.call?.let { call ->
                CallButton(stringResource(R.string.row_call, row.title), onClick = { send(call) })
            }
        },
        onClick = row.request?.let { request -> { send(request) } },
    )
}

/** The buttons: undo and cancel outlined, as a way back, and the others tonal or filled (D7). */
@Composable
private fun AnswerActions(actions: List<ResultAction>, onAction: (ResultAction) -> Unit) {
    val place = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp)
        .padding(top = 14.dp)
    val buttons = @Composable { actions.forEach { action -> AnswerButton(action, onClick = { onAction(action) }) } }
    if (actions.size <= 2) {
        ButtonPair(place, buttons)
    } else {
        // More than two wrap, each at its own size.
        FlowRow(
            modifier = place,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { buttons() }
    }
}

@Composable
private fun AnswerButton(action: ResultAction, onClick: () -> Unit) {
    val label: @Composable RowScope.() -> Unit = {
        Icon(painterResource(action.icon), contentDescription = null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(action.label), maxLines = 1)
    }
    when {
        action.primary -> Button(onClick = onClick, content = label)
        action.back -> OutlinedButton(onClick = onClick, content = label)
        else -> FilledTonalButton(onClick = onClick, content = label)
    }
}

/**
 * One or two buttons over the whole width: side by side, in equal parts when both labels fit in them, or one over the
 * other when they can't be read in one line ("הרשאת מיקרופון" with "הקלדה במקום" on a small phone).
 */
@Composable
private fun ButtonPair(modifier: Modifier, buttons: @Composable () -> Unit) {
    Layout(buttons, modifier) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val room = constraints.maxWidth - gap * (measurables.size - 1)
        val needed = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val spare = room - needed.sum()
        val part = room / measurables.size
        val oneLine = spare >= 0
        val placeables = measurables.mapIndexed { i, button ->
            val width = when {
                !oneLine -> constraints.maxWidth
                needed.all { it <= part } -> part
                else -> needed[i] + spare / measurables.size
            }
            button.measure(Constraints.fixedWidth(width))
        }
        // One over the other they are apart by the space that a touch target has around the button itself.
        val height = if (oneLine) placeables.maxOf { it.height } else placeables.sumOf { it.height }
        layout(constraints.maxWidth, height) {
            var at = 0
            placeables.forEach { button ->
                if (oneLine) button.placeRelative(at, 0) else button.placeRelative(0, at)
                at += if (oneLine) button.width + gap else button.height
            }
        }
    }
}

/**
 * The first of [rows] whose time is still to come, when they are today's times: their [title] has today's Hebrew date
 * ("זמני היום בירושלים, י״ב בטבת"). -1 when none is.
 */
internal fun nextTime(
    title: String,
    rows: List<ResultRow>,
    today: LocalDate = LocalDate.now(),
    now: LocalTime = LocalTime.now(),
): Int {
    if (!title.endsWith(HebrewDates().format(today, withYear = false))) return -1
    return rows.indexOfFirst { row ->
        row.value?.let { runCatching { LocalTime.parse(it.padStart(HM_LENGTH, '0')) }.getOrNull() }?.isAfter(now) ==
            true
    }
}

private const val HM_LENGTH = 5

/** The request for a reminder to leave for [trip] at [at], understood as a reminder and nothing else. */
private fun remind(trip: Trip, at: String): Suggestion {
    val line = trip.rides.first().line
    val text = "תזכירו לי ${trip.day ?: "היום"} ב-$at לצאת לקו $line"
    return Suggestion(label = text, toolId = "reminders.create", text = text)
}
