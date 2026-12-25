package io.github.efrul.ozersheli.ui.common

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.nlu.Zmanim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** The name of a new reminder or event, which may say when by the zmanim where the user is. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class FreeLineTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = LocalDateTime.of(2026, 12, 16, 8, 30)
    private val written = "להתפלל מחר עשרים דקות לפני השקיעה"

    private fun read(free: Boolean, zmanim: Zmanim?): FreeLine {
        lateinit var line: FreeLine
        compose.setContent {
            CompositionLocalProvider(LocalZmanim provides { zmanim }) {
                line = rememberFreeLine(written, free, now = { now }, onWritten = {})
            }
        }
        compose.waitUntil { !free || line.said != null }
        compose.waitForIdle()
        return line
    }

    private val sunset = Zmanim { id, date, _ -> date.atTime(16, 38).takeIf { id == "sunset" } }

    @Test
    fun theHourIsByTheZmanimOfThePlace() {
        val line = read(free = true, sunset)
        assertEquals(LocalDate.of(2026, 12, 17), line.said?.date)
        assertEquals(LocalTime.of(16, 18), line.said?.time)
        assertEquals("להתפלל", line.nameIn(written))
        assertEquals("מחר עשרים דקות לפני השקיעה", line.marked.joinToString(" ") { written.substring(it) })
    }

    @Test
    fun withoutThePlaceOnlyTheDayIsRead() {
        val line = read(free = true, null)
        assertEquals(LocalDate.of(2026, 12, 17), line.said?.date)
        assertNull(line.said?.time)
        assertEquals("להתפלל עשרים דקות לפני השקיעה", line.nameIn(written))
    }

    @Test
    fun aNameThatIsThereAlreadySaysNothing() {
        val line = read(free = false, sunset)
        assertNull(line.said)
        assertEquals(written, line.nameIn(written))
    }
}
