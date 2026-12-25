package io.github.efrul.ozersheli.ui.places

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.setThemed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A place of the user's, added or changed (docs/design/screens.md §10). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.SMALL_PHONE, application = Application::class)
class PlacePanelTest {
    @get:Rule
    val compose = createComposeRule()

    private val here = SavedPosition(31.78, 35.21)
    private val home = SavedPlace(SavedPlace.HOME, address = "הרצל 10, ירושלים")
    private val gym = SavedPlace("1", "חדר כושר", position = SavedPosition(31.79, 35.2))

    private var located: Located = Located.Here(here)
    private var saved: SavedPlace? = null
    private var deleted: SavedPlace? = null
    private var shown: SavedPlace? = null

    /** A text field keeps a cursor ticking: the clock moves by hand. */
    @Before
    fun stopTheClock() {
        compose.mainClock.autoAdvance = false
    }

    private fun open(place: SavedPlace?, waiting: Int = 0) {
        compose.setThemed {
            PlacePanel(
                place = place,
                places = listOf(home, SavedPlace(SavedPlace.WORK), gym),
                actions = PlaceActions(
                    locate = { located },
                    onSave = { saved = it },
                    onDelete = { deleted = it },
                    onMap = {
                        shown = it
                        false
                    },
                ),
                onDismiss = {},
                waiting = waiting,
            )
        }
        settle()
    }

    private fun settle() = compose.mainClock.advanceTimeBy(1_000)

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
        settle()
    }

    private fun write(field: String, text: String) {
        compose.onNodeWithContentDescription(field).performTextReplacement(text)
        settle()
    }

    private fun save() = compose.onNodeWithText("שמירה")

    @Test
    fun aNewPlaceNeedsANameOfItsOwn() {
        open(place = null)
        compose.onNodeWithText("לבקשות כמו \"לנווט לסבתא\", ולאוטומציות. נשמר רק בטלפון").assertIsDisplayed()
        save().assertIsNotEnabled()
        write("שם המקום", "כושר")
        save().assertIsEnabled()
        write("שם המקום", "החדר כושר")
        compose.onNodeWithText("כבר יש מקום בשם הזה").assertIsDisplayed()
        save().assertIsNotEnabled()
        write("שם המקום", "הבית")
        save().assertIsNotEnabled()
        write("שם המקום", " הסטודיו ")
        compose.onNodeWithText("לבקשות כמו \"לנווט אל הסטודיו\", ולאוטומציות. נשמר רק בטלפון").assertIsDisplayed()
        write("כתובת: רחוב, מספר ועיר", "הנביאים 5, חיפה")
        save().performClick()
        assertEquals(SavedPlace("", "הסטודיו", address = "הנביאים 5, חיפה"), saved)
    }

    @Test
    fun whereTheUserIsNowIsSaved() {
        open(place = home)
        val uses = "לבקשות כמו \"לנווט הביתה\", ולאוטומציות. ב-Waze הניווט הוא לכתובת ששמורה שם. נשמר רק בטלפון"
        compose.onNodeWithText(uses).assertIsDisplayed()
        compose.onNodeWithText("שם המקום").assertDoesNotExist()
        compose.onNodeWithText("מחיקת המקום").assertDoesNotExist()
        located = Located.Unknown(R.string.place_not_precise, 800)
        tap("המיקום שלי עכשיו")
        compose.onNodeWithText("המיקום מדויק רק עד 800 מטר, וזה מעט מדי").assertIsDisplayed()
        located = Located.Here(here)
        tap("המיקום שלי עכשיו")
        compose.onNodeWithText("המיקום שמור").assertIsDisplayed()
        save().performClick()
        assertEquals(home.copy(position = here), saved)
        compose.onNodeWithContentDescription("הסרת המיקום").performClick()
        settle()
        save().performClick()
        assertEquals(home, saved)
    }

    @Test
    fun coordinatesInTheAddressAreWhereItIs() {
        open(place = gym)
        write("כתובת: רחוב, מספר ועיר", "32.0853, 34.7818")
        save().performClick()
        assertEquals(gym.copy(address = null, position = SavedPosition(32.0853, 34.7818)), saved)
        // Standing there now says more than what was written.
        tap("המיקום שמור")
        save().performClick()
        assertEquals(gym.copy(address = null, position = here), saved)
    }

    @Test
    fun itOpensInTheMapAndSaysWhenThereIsNone() {
        open(place = gym)
        tap("הצגה במפה")
        assertEquals(gym, shown)
        compose.onNodeWithText("אין בטלפון אפליקציית מפות").assertIsDisplayed()
    }

    @Test
    fun deletingSaysWhatWaitsForThePlace() {
        open(place = gym, waiting = 1)
        compose.onNodeWithText("מחיקת המקום").performScrollTo()
        tap("מחיקת המקום")
        compose.onNodeWithText("למחוק את חדר כושר?").assertIsDisplayed()
        compose.onNodeWithText("אוטומציה אחת מחכה להגעה לשם או ליציאה משם, ולא תפעל בלי המקום.").assertIsDisplayed()
        assertNull(deleted)
        tap("מחיקה")
        assertEquals(gym, deleted)
    }
}
