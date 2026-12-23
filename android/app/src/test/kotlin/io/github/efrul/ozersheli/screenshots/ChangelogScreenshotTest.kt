package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.ui.about.Changelog
import io.github.efrul.ozersheli.ui.about.ChangelogScreen
import io.github.efrul.ozersheli.ui.about.ChangelogUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "מה חדש" (docs/design/screens.md §12): what changed in every version, and what came with the last update. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class ChangelogScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val releases = Changelog.parse(
        """
        ## [Unreleased]

        ### נוסף
        - **ארכיון ואשפה בפתקים:** מה שלא צריך עכשיו יוצא מהרשימה, ומה שנמחק נשאר שלושים יום ואפשר להחזיר אותו.
        - "נווט ליבנה מאשקלון" מובן בכל סדר, וגם "אוטובוס הביתה מהעבודה".
        - **אייקונים במסך הבית של הטלפון:** עשרים ושלושה ציורים, אחד לכל פעילות.

        ### תוקן
        - תשובה קצרה בחלון העוזר נשארת את כל זמן הקריאה גם בטלפון איטי.

        ## [0.5.0-beta.1] - 2026-12-21

        גרסת הבטא הראשונה של 0.5, עם הלוח והאוטומציות.

        ### נוסף
        - **לוח שנה:** חודש, שבוע ויום, עברי ולועזי.

        ### שונה
        - ההגדרות מסודרות לפי נושאים.

        ## [0.5.0-alpha.1] - 2026-12-20

        ### תוקן
        - הסרגל לא מסתיר יותר את השורה האחרונה.
        """.trimIndent(),
    )

    private fun state(fresh: Int) = ChangelogUiState(
        version = "0.5.0-beta.1",
        releases = releases,
        fresh = releases.first().changes.takeLast(fresh).map { it.id }.toSet(),
        loading = false,
    )

    private fun show(fresh: Int) = compose.setThemed { ChangelogScreen(state(fresh), onBack = {}) }

    @Test
    fun changelog() {
        show(fresh = 0)
        compose.captureRoot("changelog")
        compose.onNodeWithText("ההגדרות מסודרות לפי נושאים.").assertDoesNotExist()
        compose.onNodeWithText("0.5.0-alpha.1", substring = true).performClick()
        compose.onAllNodes(hasScrollToNodeAction())[1].performScrollToNode(
            hasText("הסרגל לא מסתיר יותר את השורה האחרונה."),
        )
        compose.onNodeWithText("הסרגל לא מסתיר יותר את השורה האחרונה.").assertIsDisplayed()
    }

    /** After an update, only what came with it; the other kinds are a tap away. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneChangelogFresh() {
        show(fresh = 2)
        compose.captureRoot("miniPhoneChangelogFresh")
        compose.onNodeWithText("ארכיון ואשפה בפתקים").assertDoesNotExist()
        compose.onNodeWithText("אייקונים במסך הבית של הטלפון").assertIsDisplayed()
        compose.onNodeWithText("הכול").performClick()
        compose.onNodeWithText("ארכיון ואשפה בפתקים").assertIsDisplayed()
    }
}
