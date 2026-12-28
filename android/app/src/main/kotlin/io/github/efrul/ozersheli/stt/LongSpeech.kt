package io.github.efrul.ozersheli.stt

/**
 * A microphone that stays open over pauses, for a long dictation (docs/platform/speech.md §4.2). A speech engine ends at
 * the first pause; here the words so far are a [SpeechEvent.Piece], and it listens again, until it is told to stop, no
 * words come for about a minute, or the engine keeps failing. What was heard before a failure is kept as a piece too.
 */
class LongSpeech(private val speech: SpeechPort) : SpeechPort {
    private var biasing: List<String> = emptyList()
    private var onEvent: (SpeechEvent) -> Unit = {}

    /** It goes on after the next pause. */
    private var going = false
    private var said = false
    private var silences = 0
    private var failures = 0
    private var heard = ""

    override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) {
        this.biasing = biasing
        this.onEvent = onEvent
        going = true
        said = false
        silences = 0
        failures = 0
        listen()
    }

    private fun listen() {
        heard = ""
        speech.start(biasing) { event ->
            when (event) {
                is SpeechEvent.Partial -> {
                    heard = event.text
                    onEvent(event)
                }

                is SpeechEvent.Final -> if (going) goOnAfter(event.hypotheses) else onEvent(event)

                is SpeechEvent.Error -> failed(event)

                SpeechEvent.Ended -> if (!going) onEvent(event)

                else -> onEvent(event)
            }
        }
    }

    private fun goOnAfter(hypotheses: List<String>) {
        said = true
        silences = 0
        failures = 0
        onEvent(SpeechEvent.Piece(hypotheses))
        // Its words may have been "סוף הכתבה".
        if (going) listen()
    }

    private fun failed(event: SpeechEvent.Error) {
        val words = heard.trim()
        when {
            !going -> onEvent(if (words.isEmpty()) event else SpeechEvent.Final(listOf(words), emptyList()))

            words.isNotEmpty() && goesOn(event.error) -> goOnAfter(listOf(words))

            goesOn(event.error) -> listen()

            else -> {
                going = false
                if (words.isNotEmpty()) onEvent(SpeechEvent.Piece(listOf(words)))
                onEvent(event)
            }
        }
    }

    /** Whether to listen again after [error]: a silence, or a failure that may pass. */
    private fun goesOn(error: SpeechError): Boolean = when (error) {
        SpeechError.NO_MATCH -> ++silences <= if (said) SILENCES else SILENCES_AT_FIRST
        SpeechError.BUSY, SpeechError.DISCONNECTED, SpeechError.OTHER -> ++failures <= FAILURES
        else -> false
    }

    override fun stop() {
        going = false
        speech.stop()
    }

    override fun cancel() {
        going = false
        speech.cancel()
    }

    override fun release() {
        going = false
        speech.release()
    }

    private companion object {
        /** An engine reports a silence after about five seconds, so this is about a minute. */
        const val SILENCES = 12

        /** Before anything was said: then it was opened by mistake, or does not hear. */
        const val SILENCES_AT_FIRST = 2
        const val FAILURES = 3
    }
}
