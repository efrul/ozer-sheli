package io.github.efrul.ozersheli.assist

import android.os.SystemClock

/**
 * The answer that was on screen when the assistant window opened the app: the dashboard goes on showing it, where it used
 * to be lost (docs/design/screens.md §3, the use review, U5). Like [AccessHandoff] it stays in the process and is taken
 * once: the app is exported, and an answer inside an intent would let any app speak for the assistant. On a locked phone
 * it waits while the phone is unlocked.
 */
object AnswerHandoff {
    private const val TTL_MS = 60_000L

    private var answer: ShownAnswer? = null
    private var at = 0L

    @Synchronized
    fun put(answer: ShownAnswer, now: Long = SystemClock.elapsedRealtime()) {
        this.answer = answer
        at = now
    }

    /** The answer handed over in the last minute, once. */
    @Synchronized
    fun take(now: Long = SystemClock.elapsedRealtime()): ShownAnswer? {
        val taken = answer
        answer = null
        return taken?.takeIf { now - at in 0..TTL_MS }
    }
}
