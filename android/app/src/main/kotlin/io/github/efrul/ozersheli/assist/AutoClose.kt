package io.github.efrul.ozersheli.assist

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.delay

/**
 * Returns once [result] could have been read ([autoCloseMillis]), counted from when it is on the screen: a slow phone
 * needs a moment to draw an answer, the first one after an install most of all, and that is not time to read it.
 */
suspend fun awaitRead(context: Context, result: ResultUi) {
    repeat(FRAMES_TO_DRAW) { withFrameMillis { } }
    delay(autoCloseMillis(context, result))
}

/** The next frame starts only after the one that lays the answer out and draws it. */
private const val FRAMES_TO_DRAW = 2

/**
 * How long [result] stays before it closes by itself: its [readingMillis], or longer when the user asked Android for
 * more time to read and act (Settings › Accessibility › Time to take action, Android 10 and up).
 */
fun autoCloseMillis(context: Context, result: ResultUi): Long {
    val millis = result.readingMillis()
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return millis
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return millis
    var content = AccessibilityManager.FLAG_CONTENT_TEXT
    if (result.actions.isNotEmpty() || result.chips.isNotEmpty()) {
        content = content or AccessibilityManager.FLAG_CONTENT_CONTROLS
    }
    return manager.getRecommendedTimeoutMillis(millis.toInt(), content).toLong()
}
