package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.surfaces.DictationPlace
import io.github.efrul.ozersheli.surfaces.IconGuess
import io.github.efrul.ozersheli.surfaces.PhoneIconChoice
import io.github.efrul.ozersheli.ui.icons.OwnIcon
import io.github.efrul.ozersheli.ui.icons.PhoneIconsActions
import io.github.efrul.ozersheli.ui.icons.PhoneIconsScreen
import io.github.efrul.ozersheli.ui.icons.PhoneIconsUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * "ווידג'טים ואייקונים" in the settings (docs/design/screens.md §12), and "איזה אייקון להוסיף?" over the app whose list of
 * shortcuts led to it (docs/platform/assistant.md §6.2).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class PhoneIconsScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val own: List<OwnIcon> = listOf("לנווט הביתה", "להתקשר לאמא").map {
        val action = Action("my:$it", it, "lightbulb", ActionDoes.Say(it))
        OwnIcon.OfAction(action, IconGuess.of(action))
    } + listOf("לילה טוב", "לפני הדלקת נרות", "כביסה").map {
        val automation = SavedAutomation(id = it, title = it, plan = "{}", createdAt = 0, updatedAt = 0, name = it)
        OwnIcon.OfAutomation(automation, checkNotNull(IconGuess.of(it)))
    }

    private val places = listOf("קניות", "משימות לבית").mapIndexed { i, name ->
        DictationPlace(DictationPlace.Kind.LIST, i + 1L, name)
    } + listOf("קוד לשער", "רעיונות לסוף השבוע", "לבדוק את הביטוח של הרכב").mapIndexed { i, name ->
        DictationPlace(DictationPlace.Kind.NOTE, i + 1L, name)
    }

    @Test
    fun phoneIcons() {
        compose.setThemed {
            PhoneIconsScreen(PhoneIconsUiState(own = own, places = places, loading = false), PhoneIconsActions())
        }
        compose.captureRoot("phone_icons")
        val list = compose.onAllNodes(hasScrollToNodeAction()).onFirst()
        list.performScrollToNode(hasText("הכתבה לרשימה או לפתק"))
        compose.onNodeWithText("הכתבה לרשימה או לפתק").performClick()
        compose.captureScreen("phone_icons_dictate")
        compose.onNodeWithText("משימות לבית").performClick()
        list.performScrollToNode(hasText("פעולה חדשה"))
        compose.captureRoot("phone_icons_own")
        compose.onNodeWithText("לילה טוב").performClick()
        compose.captureScreen("icon_panel")
    }

    @Test
    fun phoneIconChoice() {
        compose.setThemed {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            PhoneIconChoice(own = own, onIcon = {}, onOwn = {}, onDismiss = {}, places = places)
        }
        compose.captureScreen("phone_icon_choice")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneIcons() = phoneIcons()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneIconChoice() = phoneIconChoice()
}
