package io.github.efrul.ozersheli.ui.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The search over the settings: by the title, by the words that explain it, and by the topic. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class SettingsSearchTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun found(query: String) = searchSettings(query, context::getString).map { it.title }

    @Test
    fun `sunrise and sunset are found by what they are and by how they are calculated`() {
        assertEquals(listOf(R.string.settings_zmanim_sun), found("שקיעה"))
        assertEquals(listOf(R.string.settings_zmanim_sun, R.string.settings_zmanim_height), found("גובה"))
    }

    @Test
    fun `a topic finds all of its settings`() {
        val calendar = found("לוח שנה וזמנים")
        assertTrue(R.string.settings_zmanim_city in calendar && R.string.settings_calendar_dates in calendar)
        assertEquals(emptyList<Int>(), found(" "))
    }
}
