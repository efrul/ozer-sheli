package io.github.efrul.ozersheli.ui.understanding

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowButton
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.SearchPill
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.Meaning
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import kotlinx.coroutines.launch

/** What [UnderstandingScreen] shows. */
@Immutable
data class UnderstandingUiState(
    /** The request that is typed, and what the assistant would do with it. */
    val text: String = "",
    val meaning: Meaning? = null,
    val check: CheckState = CheckState.Ready,
)

/** Where the built-in test is. */
@Immutable
sealed interface CheckState {
    data object Ready : CheckState

    /** [done] requests of [total], which is 0 until they are read. */
    data class Running(val done: Int, val total: Int) : CheckState

    data class Done(val result: CheckResult) : CheckState
}

/**
 * "בדיקת ההבנה" (docs/design/screens.md §9): what the assistant would do with a request that is typed, and a test of
 * many requests that shows how well it understands on this phone, and how fast. Nothing is done with any of them.
 */
@Composable
fun UnderstandingScreen(
    state: UnderstandingUiState,
    onText: (String) -> Unit,
    onCheck: () -> Unit,
    onStop: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.understanding_title), onBack = onBack) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            SearchPill(
                query = state.text,
                onQuery = onText,
                placeholder = stringResource(R.string.understanding_try),
                clearLabel = stringResource(R.string.understanding_clear),
                modifier = Modifier
                    .padding(horizontal = OzerTheme.spacing.screen)
                    .padding(bottom = 6.dp),
            )
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 28.dp)) {
                if (state.text.isBlank()) {
                    item("what") {
                        Text(
                            stringResource(R.string.understanding_what),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
                        )
                    }
                } else {
                    state.meaning?.let { item("meaning") { MeaningRows(it) } }
                }
                test(state.check, onCheck, onStop) { miss ->
                    onText(miss.text)
                    scope.launch { list.scrollToItem(0) }
                }
            }
        }
    }
}

/** What would be done with the request that was typed. */
@Composable
private fun MeaningRows(meaning: Meaning) {
    GroupTitle(
        stringResource(
            when {
                meaning.readings.isEmpty() -> R.string.understanding_nothing
                meaning.does == Meaning.Does.RUN -> R.string.understanding_run
                meaning.does == Meaning.Does.SEVERAL -> R.string.understanding_several
                else -> R.string.understanding_ask
            },
        ),
    )
    if (meaning.readings.isEmpty()) return
    RowGroup {
        meaning.readings.forEach { reading ->
            GroupRow(
                title = reading.summary,
                plainIcon = if (meaning.does == Meaning.Does.ASK) OzerIcons.Help else OzerIcons.Check,
            )
        }
    }
}

private fun LazyListScope.test(
    check: CheckState,
    onCheck: () -> Unit,
    onStop: () -> Unit,
    onMiss: (CheckMiss) -> Unit,
) {
    item("test") {
        GroupTitle(stringResource(R.string.understanding_test))
        RowGroup {
            when (check) {
                CheckState.Ready -> GroupRow(
                    title = stringResource(R.string.understanding_start),
                    detail = stringResource(R.string.understanding_start_body),
                    trailing = { RowButton(stringResource(R.string.understanding_start_button), RowTone.ACTION) },
                    onClick = onCheck,
                )

                is CheckState.Running -> Running(check, onStop)

                is CheckState.Done -> ResultRows(check.result, onCheck)
            }
        }
    }
    val misses = (check as? CheckState.Done)?.result?.misses.orEmpty()
    if (misses.isEmpty()) return
    item("misses") {
        GroupTitle(stringResource(R.string.understanding_misses))
        RowGroup { misses.forEach { miss -> MissRow(miss) { onMiss(miss) } } }
    }
}

@Composable
private fun Running(check: CheckState.Running, onStop: () -> Unit) {
    GroupRow(
        title = stringResource(R.string.understanding_running),
        detail = if (check.total == 0) {
            null
        } else {
            stringResource(R.string.understanding_progress, check.done, check.total)
        },
        trailing = { RowButton(stringResource(R.string.understanding_stop), RowTone.ACTION) },
        onClick = onStop,
    )
    LinearProgressIndicator(
        progress = { if (check.total == 0) 0f else check.done.toFloat() / check.total },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ResultRows(result: CheckResult, onCheck: () -> Unit) {
    CheckMark.entries.forEach { mark ->
        GroupRow(
            title = stringResource(mark.title),
            detail = stringResource(mark.body),
            value = stringResource(R.string.understanding_percent, result.percent(mark)),
            strong = mark == CheckMark.RIGHT,
            tone = if (mark == CheckMark.RIGHT) RowTone.HIGHLIGHT else RowTone.PLAIN,
        )
    }
    GroupRow(
        title = stringResource(R.string.understanding_time),
        detail = stringResource(R.string.understanding_time_body, result.usualMillis, result.longMillis),
    )
    GroupRow(
        title = stringResource(R.string.understanding_again),
        detail = pluralStringResource(R.plurals.understanding_requests, result.total, result.total),
        tone = RowTone.ACTION,
        onClick = onCheck,
    )
}

/** A request that was not understood as it was meant; a tap shows what would be done with it, as if it were typed. */
@Composable
private fun MissRow(miss: CheckMiss, onClick: () -> Unit) {
    val got = miss.got?.readings.orEmpty()
    val meant = miss.meant
    GroupRow(
        title = miss.text,
        detail = when {
            meant == null -> stringResource(R.string.understanding_miss_none, got.first().summary)

            miss.mark == CheckMark.WRONG -> stringResource(
                R.string.understanding_miss_wrong,
                meant,
                got.first().summary,
            )

            miss.mark == CheckMark.ASKED -> stringResource(R.string.understanding_miss_asked, meant)

            else -> stringResource(R.string.understanding_miss_missed, meant)
        },
        trailingIcon = OzerIcons.ChevronStart,
        onClick = onClick,
    )
}

private val CheckMark.title: Int
    get() = when (this) {
        CheckMark.RIGHT -> R.string.understanding_right
        CheckMark.ASKED -> R.string.understanding_asked
        CheckMark.MISSED -> R.string.understanding_missed
        CheckMark.WRONG -> R.string.understanding_wrong
    }

private val CheckMark.body: Int
    get() = when (this) {
        CheckMark.RIGHT -> R.string.understanding_right_body
        CheckMark.ASKED -> R.string.understanding_asked_body
        CheckMark.MISSED -> R.string.understanding_missed_body
        CheckMark.WRONG -> R.string.understanding_wrong_body
    }
