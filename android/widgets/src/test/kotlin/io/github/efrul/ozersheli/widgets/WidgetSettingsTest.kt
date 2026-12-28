package io.github.efrul.ozersheli.widgets

import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.efrul.ozersheli.data.model.FormerLists
import io.github.efrul.ozersheli.widgets.config.CaptureAction
import io.github.efrul.ozersheli.widgets.config.NotesSource
import io.github.efrul.ozersheli.widgets.config.WidgetContact
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.config.WidgetShape
import io.github.efrul.ozersheli.widgets.config.WidgetStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Per-instance settings live in the widget's Glance state; they must survive a round trip and old versions. */
class WidgetSettingsTest {
    @Test
    fun nothingStoredMeansTheDefaults() {
        assertEquals(WidgetSettings(), WidgetSettings.from(emptyPreferences()))
        assertEquals(WidgetStyle.SYSTEM, WidgetSettings().style)
    }

    @Test
    fun everyFieldSurvivesARoundTrip() {
        val settings = WidgetSettings(
            style = WidgetStyle.TRANSPARENT,
            opacity = 40,
            shape = WidgetShape.COOKIE,
            listId = 7,
            noteId = 3,
            notesSource = NotesSource.RECENT,
            captureAction = CaptureAction.VOICE,
            actionIds = listOf("torch", "personal.12", "note"),
            contacts = listOf(WidgetContact("אמא", "0501234567"), WidgetContact("דנה כהן", "+972521112233")),
            zmanim = setOf("sunrise", "chatzot_layla"),
        )
        assertEquals(settings, WidgetSettings.from(settings.toPreferences()))
    }

    @Test
    fun aListChosenBeforeTheListsWereNotesIsKept() {
        val prefs = mutablePreferencesOf(longPreferencesKey("list_id") to 5L)
        val settings = WidgetSettings.from(prefs)
        assertEquals("the note that it is now", FormerLists.noteId(5), settings.listId)
        assertEquals(WidgetStyle.SYSTEM, settings.style)
        // Once another is chosen, the old id says nothing any more.
        settings.copy(listId = 8).writeTo(prefs)
        assertEquals(8L, WidgetSettings.from(prefs).listId)
        WidgetSettings().writeTo(prefs)
        assertNull(WidgetSettings.from(prefs).listId)
    }

    @Test
    fun unknownOrOutOfRangeValuesFallBack() {
        val prefs = mutablePreferencesOf(
            stringPreferencesKey("look.style") to "NEON",
            intPreferencesKey("look.opacity") to 150,
            stringPreferencesKey("look.shape") to "STAR",
        )
        val settings = WidgetSettings.from(prefs)
        assertEquals(WidgetStyle.SYSTEM, settings.style)
        assertEquals(100, settings.opacity)
        assertNull(settings.shape)
    }

    @Test
    fun goingBackToAutomaticRemovesTheChoice() {
        val prefs = WidgetSettings(
            listId = 5,
            noteId = 9,
            shape = WidgetShape.ARCH,
        ).toPreferences().toMutablePreferences()
        WidgetSettings().writeTo(prefs)
        val settings = WidgetSettings.from(prefs)
        assertNull(settings.listId)
        assertNull(settings.noteId)
        assertNull(settings.shape)
    }

    @Test
    fun aContactFromThePickerIsCleanedAndOneThatCannotBeDialedIsDropped() {
        assertEquals(
            WidgetContact("נועה", "050-1234567".filter(Char::isDigit)),
            WidgetContact.of(" נועה\n", "050-1234567"),
        )
        assertEquals("+97250123", WidgetContact.of("סבא", "+972 (50) 123")?.number)
        assertNull(WidgetContact.of("", "0501234567"))
        assertNull(WidgetContact.of("רוני", "אין"))
    }
}
