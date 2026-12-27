package io.github.efrul.ozersheli.widgets

import io.github.efrul.ozersheli.widgets.config.CaptureAction
import io.github.efrul.ozersheli.widgets.config.NotesSource
import io.github.efrul.ozersheli.widgets.config.WidgetContact
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.config.WidgetShape
import io.github.efrul.ozersheli.widgets.config.WidgetStyle
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The configuration screen keeps its choices in a bundle while the phone is turned over. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetSettingsStateTest {
    @Test
    fun everyFieldSurvives() {
        val settings = WidgetSettings(
            style = WidgetStyle.TRANSPARENT,
            opacity = 40,
            shape = WidgetShape.COOKIE,
            listId = 7,
            noteId = 3,
            notesSource = NotesSource.RECENT,
            captureAction = CaptureAction.VOICE,
            actionIds = listOf("torch", "personal.12"),
            contacts = listOf(WidgetContact("סבתא", "0500000000")),
            zmanim = setOf("sunrise", "chatzot_layla"),
        )
        assertEquals(settings, WidgetSettings.fromBundle(settings.toBundle()))
        assertEquals(WidgetSettings(), WidgetSettings.fromBundle(WidgetSettings().toBundle()))
    }
}
