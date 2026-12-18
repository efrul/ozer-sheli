package io.github.efrul.ozersheli.ui.home

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A list card (the design review, D18): how much is checked, the first open items, and "+" to add. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class ListCardTest {
    @get:Rule
    val compose = createComposeRule()

    private val shopping = ListSummary(id = 7, name = "קניות", icon = "cart", pinned = false, total = 12, doneCount = 3)

    private fun show(openItems: List<String>, list: ListSummary = shopping, onAdd: () -> Unit = {}) =
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                ListSummaryCard(list, onClick = {}, openItems = openItems, onAdd = onAdd)
            }
        }

    @Test
    fun showsTheFirstOpenItemsAndHowManyMore() {
        show(listOf("חלב", "לחם", "עגבניות", "קפה", "ביצים", "גבינה", "תפוחים", "שמן", "אורז"))
        compose.onNodeWithText("3 מתוך 12 סומנו").assertExists()
        compose.onNodeWithText("חלב, לחם, עגבניות ועוד 6").assertExists()
    }

    @Test
    fun fewOpenItemsAreAllShown() {
        show(listOf("חלב", "לחם"), list = shopping.copy(total = 5, doneCount = 3))
        compose.onNodeWithText("חלב, לחם").assertExists()
    }

    @Test
    fun plusAddsToTheList() {
        var added = 0
        show(emptyList(), onAdd = { added++ })
        compose.onNodeWithContentDescription("הוספה לקניות").performClick()
        assertEquals(1, added)
    }
}
