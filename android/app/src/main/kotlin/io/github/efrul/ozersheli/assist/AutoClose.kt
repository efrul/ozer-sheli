package io.github.efrul.ozersheli.assist

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager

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
