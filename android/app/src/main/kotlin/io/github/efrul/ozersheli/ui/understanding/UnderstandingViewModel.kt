package io.github.efrul.ozersheli.ui.understanding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.engine.Expected
import io.github.efrul.ozersheli.engine.Expected.Mark
import io.github.efrul.ozersheli.engine.Meaning
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Asks the engine what it would do with requests ([io.github.efrul.ozersheli.engine.AssistantEngine.meaning]): with the
 * one that is typed, and with those of the built-in test. Nothing is done with either.
 */
class UnderstandingViewModel(
    private val meaning: suspend (String) -> Meaning?,
    /** The requests of the test, read when it starts. */
    private val cases: suspend () -> List<Expected>,
    /** The name of a tool in Hebrew. */
    private val toolName: suspend (String) -> String,
    private val nanoTime: () -> Long = System::nanoTime,
) : ViewModel() {
    private val mutableState = MutableStateFlow(UnderstandingUiState())
    val state: StateFlow<UnderstandingUiState> = mutableState

    private var reading: Job? = null
    private var checking: Job? = null

    /** [text] is typed: what it means is shown once the typing stops for a moment. */
    fun setText(text: String) {
        mutableState.update { it.copy(text = text, meaning = if (text.isBlank()) null else it.meaning) }
        reading?.cancel()
        if (text.isBlank()) return
        reading = viewModelScope.launch {
            delay(TYPING_MILLIS)
            val read = meaning(text)
            mutableState.update { it.copy(meaning = read) }
        }
    }

    /** Runs the test from its start. */
    fun check() {
        checking?.cancel()
        mutableState.update { it.copy(check = CheckState.Running(0, 0)) }
        checking = viewModelScope.launch {
            val requests = cases()
            val marks = ArrayList<Mark>()
            val nanos = ArrayList<Long>()
            val misses = ArrayList<CheckMiss>()
            // The first request waits for the engine to be built, and that is not the time a request takes.
            requests.firstOrNull()?.let { meaning(it.text) }
            for (case in requests) {
                val start = nanoTime()
                val got = meaning(case.text)
                nanos += nanoTime() - start
                val mark = case.mark(got)
                marks += mark
                if (mark != Mark.RIGHT) misses += CheckMiss(case.text, mark, nameOf(case), got)
                mutableState.update { it.copy(check = CheckState.Running(marks.size, requests.size)) }
            }
            mutableState.update { it.copy(check = CheckState.Done(CheckResult.of(marks, nanos, misses))) }
        }
    }

    fun stop() {
        checking?.cancel()
        mutableState.update { it.copy(check = CheckState.Ready) }
    }

    private suspend fun nameOf(case: Expected): String? =
        case.tools.map { toolName(it) }.takeIf { it.isNotEmpty() }?.joinToString(" + ")

    private companion object {
        const val TYPING_MILLIS = 250L
    }
}
