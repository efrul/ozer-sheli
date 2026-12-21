package io.github.efrul.ozersheli.platform

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistActivity
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Who answers the button of headsets (docs/platform/assistant.md §3.1). With no default Android asks at every press, and
 * with the screen off nobody sees it: for the user, the press does nothing (the use review, U6).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class HeadsetButtonTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val packages = shadowOf(app.packageManager)
    private val button = HeadsetButton(app)
    private val ours = ComponentName(app, AssistActivity::class.java)
    private val other = ComponentName(OTHER, "$OTHER.Listen")

    @Before
    fun setUp() = packages.setShouldShowActivityChooser(true)

    /** Another app that takes both kinds of press. */
    private fun installOther() {
        packages.installPackage(
            PackageInfo().apply {
                packageName = OTHER
                applicationInfo = ApplicationInfo().apply {
                    packageName = OTHER
                    nonLocalizedLabel = "חיפוש קולי"
                }
            },
        )
        packages.addActivityIfNotPresent(other)
        for (press in HeadsetPress.entries) packages.addIntentFilterForActivity(other, filter(press))
    }

    private fun filter(press: HeadsetPress) = IntentFilter(press.action).apply { addCategory(Intent.CATEGORY_DEFAULT) }

    /** The user chose [activity] and "always" in Android's question. */
    @Suppress("DEPRECATION")
    private fun chooseAlways(activity: ComponentName) = HeadsetPress.entries.forEach { press ->
        app.packageManager.addPreferredActivity(
            filter(press),
            IntentFilter.MATCH_CATEGORY_EMPTY,
            arrayOf(ours, other),
            activity,
        )
    }

    private fun answers() = HeadsetPress.entries.map(button::answer).distinct()

    /** What a tap on the button of [press] in the settings opens. */
    private fun opened(press: HeadsetPress): Intent {
        val settings = Robolectric.buildActivity(Activity::class.java).create().get()
        button.choose(settings, press)
        return shadowOf(settings).nextStartedActivity
    }

    @Test
    fun `alone on the phone it answers without being chosen`() {
        assertEquals(listOf(HeadsetAnswer.Ours), answers())
    }

    @Test
    fun `with another app and no default Android asks, and settings show its question`() {
        installOther()
        assertEquals(listOf(HeadsetAnswer.Asks), answers())
        for (press in HeadsetPress.entries) {
            val question = opened(press)
            assertEquals(press.action, question.action)
            assertEquals("the question, and not one of the apps", null, question.component ?: question.`package`)
        }
    }

    @Test
    fun `chosen with always it answers`() {
        installOther()
        chooseAlways(ours)
        assertEquals(listOf(HeadsetAnswer.Ours), answers())
    }

    @Test
    fun `another app that was chosen is named, and settings open its page`() {
        installOther()
        chooseAlways(other)
        assertEquals(listOf(HeadsetAnswer.Other(OTHER, "חיפוש קולי")), answers())
        for (press in HeadsetPress.entries) {
            val page = opened(press)
            assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, page.action)
            assertEquals(Uri.fromParts("package", OTHER, null), page.data)
        }
    }

    private companion object {
        const val OTHER = "com.example.voice"
    }
}
