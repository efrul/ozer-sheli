package io.github.efrul.ozersheli.platform

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent

/** The button of a headset, by what Android sends for it while the screen is off (docs/platform/assistant.md §3.1). */
enum class HeadsetPress(val action: String) {
    BLUETOOTH(Intent.ACTION_VOICE_COMMAND),
    WIRED(RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE),
}

/** Who a [HeadsetPress] opens. */
sealed interface HeadsetAnswer {
    data object Ours : HeadsetAnswer

    /** Several apps can answer and none is the default: Android asks at every press, unseen while the screen is off. */
    data object Asks : HeadsetAnswer

    data class Other(val packageName: String, val label: String) : HeadsetAnswer
}

/**
 * Who answers the button of headsets, and where that is chosen. An app cannot make itself the default: it is chosen with
 * "always" in Android's own question, which this shows while there is a screen to see it on.
 */
class HeadsetButton(private val context: Context) {
    fun answer(press: HeadsetPress): HeadsetAnswer {
        val packages = context.packageManager
        val intent = Intent(press.action)
        val opened = packages.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
            ?: return HeadsetAnswer.Asks
        if (opened.packageName == context.packageName) return HeadsetAnswer.Ours
        // Without a default this is the activity of the question itself, which is not one of those that take the press.
        val takers = packages.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        if (takers.none { it.activityInfo.packageName == opened.packageName }) return HeadsetAnswer.Asks
        return HeadsetAnswer.Other(opened.packageName, opened.applicationInfo.loadLabel(packages).toString())
    }

    /** Shows Android's question, or the page of the app that answers now, where its default is cleared. */
    fun choose(from: Context, press: HeadsetPress) {
        when (val answer = answer(press)) {
            is HeadsetAnswer.Other -> SystemSettings.openAppDetails(from, answer.packageName)
            else -> from.startActivity(Intent(press.action))
        }
    }
}
