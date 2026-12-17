package io.github.efrul.ozersheli.widgets

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The intents that widgets put behind their buttons. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetIntentsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun aSuggestedActionIsSentByItsIdOnly() {
        val intent = WidgetIntents.runSuggestion(context, "agenda")

        assertEquals(WidgetIntents.ACTION_OPEN_ASSISTANT, intent.action)
        assertEquals(context.packageName, intent.`package`)
        assertEquals(WidgetIntents.MODE_RUN, intent.getStringExtra(WidgetIntents.EXTRA_MODE))
        assertEquals("agenda", intent.getStringExtra(WidgetIntents.EXTRA_SUGGESTION_ID))
        // No request text: the app runs what its own ranking holds for the id.
        assertEquals(
            setOf(WidgetIntents.EXTRA_MODE, WidgetIntents.EXTRA_SUGGESTION_ID, WidgetIntents.EXTRA_SOURCE),
            intent.extras?.keySet(),
        )
    }
}
